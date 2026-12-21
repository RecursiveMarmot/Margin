package com.recursivemarmot.margin

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup

val providers=listOf("Z-Library","Gutenberg","arXiv")
fun providerIds(category:Int)=if(category==0) providers.indices.toList() else listOf(category-1)
internal fun zSearch(term:String,page:Int=0)=(zHome+"s/").toHttpUrl().newBuilder()
    .addPathSegment(term).addQueryParameter("page",(page+1).toString()).build().toString()

internal fun zBooks(html:String):List<Hit>{
    val doc=Jsoup.parse(html,zHome)
    require(!doc.title().contains("checking your browser",true))
    return doc.select("z-bookcard[href],a[href*=/book/]").mapNotNull { card->
        val url=runCatching {card.absUrl("href").toHttpUrl()}.getOrNull() ?: return@mapNotNull null
        if(!url.isHttps || url.host!=zHome.toHttpUrl().host || !url.encodedPath.startsWith("/book/")) return@mapNotNull null
        val title=card.selectFirst("[slot=title]")?.text() ?: card.text()
        val author=card.selectFirst("[slot=author]")?.text().orEmpty()
        if(title.isBlank()) null else Hit(title,"Z-Library · $author",url.toString(),author=author)
    }.distinctBy { it.url }
}

suspend fun searchProvider(query:String,provider:Int,page:Int=0):List<Hit>{
    if(provider==0) return fetch(zSearch(query,page)).use {
        val source=it.body!!.source()
        require(!source.request(3000000))
        zBooks(source.readUtf8())
    }
    require(provider in 1..2)
    return lookup(query,provider,page)
}

fun aggregate(parts:Map<Int,List<Hit>>) = parts.toSortedMap().values.flatten()
    .distinctBy { it.url }.sortedBy { it.format == null }

fun filtered(hits:List<Hit>,free:Boolean) = hits.filter {
    !free || it.format in listOf("PDF","EPUB")
}
