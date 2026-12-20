package com.recursivemarmot.margin

import java.net.URLEncoder
import org.jsoup.Jsoup
import kotlinx.coroutines.*

internal const val wu="https://www.51shucheng.net/sidamingzhu/"
internal const val fl="https://b2.faloo.com/"
private val editions=mapOf("24264" to "hongloumeng","23950" to "sanguoyanyi","23863" to "shuihuzhuan","23962" to "xiyouji")
internal fun classicId(book:Hit)=book.url.substringAfterLast('/').substringBefore('.')
internal fun sharedEdition(book:Hit)=classicId(book) in listOf("23950","23962","24264")
internal val water120=Hit("水浒传（120回）","无忧书城 · 施耐庵",wu+"shuihuzhuan",availability="全本可读")
internal fun falooUrl(q:String)=fl+"l/0/1.html?t=1&k="+URLEncoder.encode(q,"GBK")
internal fun falooBooks(html:String,q:String):List<Hit> {
    val doc=Jsoup.parse(html,fl)
    require(doc.selectFirst("#BookContent")!=null)
    return doc.select("#BookContent h1 a[href]").mapNotNull {a->
        val link=a.absUrl("href")
        val title=a.text().trim()
        if(!link.matches(Regex("""https://b2\.faloo\.com/\d+\.html""")) || title.isBlank() ||
            canonical(q) !in canonical(title)) null
        else Hit(title,"飞卢小说 · 公开目录",link,availability="免费章节 · 部分需授权")
    }.distinctBy {it.url}
}

internal fun platformIndex(url:String,html:String):List<Episode> {
    val doc=Jsoup.parse(html,url)
    if(url.startsWith(wu)) {
        val entries=doc.select("a[href]").mapNotNull { a ->
            val href=a.absUrl("href")
            val title=a.text().trim()
            val n=Regex("^第(\\d+)回").find(title)?.groupValues?.get(1)?.toIntOrNull()
            if(n==null || !href.matches(Regex(Regex.escape(url)+"/[0-9]+[.]html"))) null
            else n to Episode(title,href)
        }.distinctBy {it.first}.sortedBy {it.first}
        val total=if(url.endsWith("/xiyouji")) 100 else 120
        require(entries.map {it.first}==(1..total).toList())
        return entries.map {it.second}
    }
    require(url.startsWith(fl))
    val id=url.removePrefix(fl).substringBefore('.')
    var locked=false
    val rows=linkedMapOf<Int,Episode>()
    for(a in doc.select("h2,a[href]")) {
        if(a.tagName()=="h2" && "VIP章节" in a.text()) locked=true
        val path=a.absUrl("href")
        if(!path.startsWith(fl+id+"_") || !path.endsWith(".html")) continue
        val n=path.substringAfterLast('_').substringBefore('.').toIntOrNull() ?: continue
        val title=a.text().trim()
        if(title.isNotBlank() && a.attr("target")=="_self") rows[n]=Episode(title,path,locked=locked)
    }
    return rows.toSortedMap().values.toList()
}

internal fun classicIndex(book:Hit,preferWu:Boolean,load:(String)->String):Pair<String,List<Episode>> {
    val id=classicId(book)
    val order=if(!sharedEdition(book)) listOf(false) else listOf(preferWu,!preferWu)
    for(useWu in order) try {
        val url=if(useWu) wu+editions.getValue(id) else "https://www.gutenberg.org/cache/epub/$id/pg$id.txt"
        val rows=if(useWu) platformIndex(url,load(url)) else parseEpisodes(book.url,load(url))
        require(rows.size==when(id){"23962"->100;"23863"->70;else->120})
        return (if(useWu) "无忧书城" else "Gutenberg") to rows
    } catch(e:CancellationException){throw e} catch(_:Exception){}
    error("没有完整目录")
}

internal fun checkedBody(ch:Episode):String {
    require(!ch.locked)
    val text=ch.body.ifBlank {episodeText(serialPage(ch.url))}
    require(text.isNotBlank() && listOf("请先登录","订阅本章","请购买章节","VIP章节，请","点击购买").none { it in text })
    if(ch.url.startsWith(wu)) require(text.length>1000)
    return text
}
