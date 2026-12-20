package com.recursivemarmot.margin

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import java.nio.charset.Charset

internal data class Episode(val title:String,val url:String="",val body:String="",val locked:Boolean=false)
internal val classicsOnline=literature("").filter {it.info.startsWith("中文") && !it.title.startsWith("唐诗")}
internal fun parseEpisodes(url:String,html:String):List<Episode> {
    val u=url.toHttpUrl()
    if(u.host=="www.gutenberg.org") {
        val lines=html.replace("\r","").substringBefore("*** END OF THE PROJECT GUTENBERG")
        val marks=Regex("""(?m)^[ \t　]*第[零○〇一二三四五六七八九十百千兩两\d]+[回章][^\n]{0,75}""").findAll(lines).distinctBy {it.value.trim().substringBefore("回").substringBefore("章")}.toList()
        return marks.mapIndexedNotNull { i,m ->
            val body=lines.substring(m.range.last+1,marks.getOrNull(i+1)?.range?.first ?: lines.length).trim().trimStart('-').trim()
            if(body.length<100) null else Episode(m.value.trim(),body=body)
        }
    }
    if(dynamicBook(url)) return webChapters(url,html)
    if(url.startsWith(wu) || url.startsWith(fl)) return platformIndex(url,html)
    val doc=Jsoup.parse(html,url)
    return doc.select("a[href], a[id^=vip_][rel]").mapNotNull { a ->
        val href=u.resolve(if(a.id().startsWith("vip_")) a.attr("rel") else a.attr("href")) ?: return@mapNotNull null
        val title=a.text().trim()
        if(title.isBlank()) return@mapNotNull null
        when(u.host) {
            "www.jjwxc.net" -> {
                val id=u.queryParameter("novelid") ?: return@mapNotNull null
                val number=href.queryParameter("chapterid")?.toIntOrNull() ?: return@mapNotNull null
                if(href.queryParameter("novelid")!=id) return@mapNotNull null
                val vip=href.host=="my.jjwxc.net" && href.encodedPath=="/onebook_vip.php"
                if(!vip && (href.host!=u.host || href.encodedPath!="/onebook.php")) return@mapNotNull null
                Episode(title,if(vip) "vip$number" else "$url&chapterid=$number",locked=vip)
            }
            "www.17k.com" -> {
                val id=u.pathSegments.last().substringBefore(".")
                if(href.host==u.host && href.encodedPath.matches(Regex("/chapter/$id/[0-9]+[.]html")))
                    Episode(title,"https://www.17k.com"+href.encodedPath,locked=a.select(".vip").isNotEmpty()) else null
            }
            else -> null
        }
    }.distinctBy {it.url}
}

internal fun serialPage(url:String):String=fetch(url).use {
    val src=it.body!!.source()
    require(!src.request(8_000_000))
    val data=src.readByteArray()
    val utf=data.toString(Charsets.UTF_8)
    if((url.contains("www.jjwxc.net") || url.startsWith(fl)) && '�' in utf) data.toString(Charset.forName("GB18030")) else utf
}

internal fun episodeText(html:String):String {
    val box=Jsoup.parse(html).selectFirst("#neirong, .noveContent, #paragraph_comment_content, #chapterContent .p, .muye-reader-content") ?: return ""
    box.select("script,style,iframe,.ad,.author-say").remove()
    return box.wholeText().trim().takeIf {it.length>40 && it.none {c->c in '\uE000'..'\uF8FF' || c=='�'}}.orEmpty()
}
