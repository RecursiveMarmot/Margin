package com.recursivemarmot.margin
import org.jsoup.Jsoup

internal const val libraryRoot="https://www.51shucheng.net/"
private val path=Regex("""https://www\.51shucheng\.net/[a-z0-9_-]+/[a-z0-9_-]+""")
internal fun dynamicBook(url:String)=path.matches(url) && !url.startsWith(wu)
private val authors=mapOf("光阴之外" to "耳根","仙逆" to "耳根","诡秘之主" to "爱潜水的乌贼","剑来" to "烽火戏诸侯","凡人修仙传" to "忘语")
internal fun catalogMatches(page:String,q:String):List<Hit> {
    val doc=Jsoup.parse(page,libraryRoot)
    require("无忧书城" in doc.title() || doc.selectFirst(".search-book-type")!=null)
    return doc.select("h3 a[href]").mapNotNull { link ->
        val url=link.absUrl("href").trimEnd('/')
        val title=link.text().trim()
        val card=link.parent()?.parent() ?: return@mapNotNull null
        if(!dynamicBook(url) || card.selectFirst(".search-book-type")==null ||
            canonical(q) !in canonical(title)) return@mapNotNull null
        val intro=card.selectFirst(".search-book-intro")?.text().orEmpty()
        val author=card.selectFirst(".search-book-author a")?.text()?.trim().orEmpty().ifBlank {
            Regex("是([一-龥]{2,12})所[撰著写]").find(intro)?.groupValues?.get(1).orEmpty()
        }
        Hit(title,"无忧书城 · "+author.ifBlank {"作者待核实"},url,author=author,availability="在线目录 · 完整性未核实")
    }.distinctBy {it.url}
}
internal fun rankNovels(hits:List<Hit>,q:String):List<Hit> {
    val author=authors[q]
    return rankHits(hits,listOf(q),null).sortedBy {
        when {
            canonical(it.title)!=canonical(q) -> 3
            author!=null && it.author==author -> 0
            author!=null && it.author.isNotBlank() -> 2
            else -> 1
        }
    }
}
internal fun webChapters(url:String,page:String):List<Episode> {
    require(dynamicBook(url))
    val linkPattern=Regex(Regex.escape(url)+"""/\d+\.html""")
    return Jsoup.parse(page,url).select("li a[href]").mapNotNull { a ->
        val link=a.absUrl("href")
        val title=a.text().trim()
        if(title.isBlank() || !linkPattern.matches(link)) null else Episode(title,link)
    }.distinctBy {it.url}
}
internal fun serialNotice(rows:List<Episode>):String {
    val pattern=Regex("""第\s*(\d{1,6})\s*[章回]""")
    val numbers=rows.mapNotNull {pattern.find(it.title)?.groupValues?.get(1)?.toIntOrNull()}
    val gaps=numbers.zipWithNext().filter { (a,b)->b>a+1 }.take(3)
    val gap=if(gaps.isEmpty()) "" else " · 疑似跳章 "+gaps.joinToString("、") {it.first.toString()+"→"+it.second}
    return "完整性未核实 · 末条 "+rows.lastOrNull()?.title.orEmpty().take(28)+gap
}
