package com.recursivemarmot.margin

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

val providers = listOf("Open Library","Gutenberg","arXiv","世界银行","Crossref","中文搜书","文学","共享 PDF","开放馆藏","中文维基文库","英文维基文库")
suspend fun searchProvider(query:String, provider:Int, page:Int=0):List<Hit> {
    if (provider in 9..10) return wikisource(query,page,provider==9)
    if (provider == 7) return commons(query,page)
    if (provider == 8) return archives(query,page)
    if (provider == 6) return literature(query)
    if (provider == 5) return chinese(query)
    if (provider < 3) return lookup(if(provider==1) translatedTitle(query) else query,provider,page)
    val url = if (provider == 3)
        "https://search.worldbank.org/api/v2/wds?format=json&rows=12&fl=display_title,pdfurl".toHttpUrl()
            .newBuilder().addQueryParameter("os",(page*12).toString()).addQueryParameter("qterm",query)
    else "https://api.crossref.org/works?filter=type:book&rows=10&select=title,URL".toHttpUrl()
        .newBuilder().addQueryParameter("offset",(page*10).toString()).addQueryParameter(if(isIsbn(query)) "query.bibliographic" else "query.title",catalogQuery(query))
    return fetch(url.build().toString()).use {
        val source = it.body!!.source()
        require(!source.request(2_000_000))
        parseExtra(JSONObject(source.readUtf8()),provider)
    }
}

fun parseExtra(json:JSONObject,provider:Int):List<Hit> = buildList {
    if (provider == 3) {
        val docs=json.getJSONObject("documents")
        for (key in docs.keys()) {
            val item=docs.optJSONObject(key) ?: continue
            val title=item.optString("display_title").replace(Regex("\\s+")," ").trim()
            val url=item.optString("pdfurl").toHttpUrlOrNull() ?: continue
            if (title.isNotBlank() && url.host.endsWith(".worldbank.org") && url.encodedPath.endsWith(".pdf",true))
                add(Hit(title,"世界银行 · 开放报告",url.newBuilder().scheme("https").build().toString(),"PDF"))
        }
    } else {
        val items=json.getJSONObject("message").getJSONArray("items")
        for (i in 0 until items.length()) {
            val item=items.getJSONObject(i)
            val title=item.optJSONArray("title")?.optString(0) ?: continue
            val url=item.optString("URL")
            if (title.isNotBlank() && url.startsWith("https://doi.org/"))
                add(Hit(title,"Crossref · 出版书目",url))
        }
    }
}

fun aggregate(parts:Map<Int,List<Hit>>) = (parts[6].orEmpty() + parts[5].orEmpty() + (parts - 5 - 6).toSortedMap().values.flatten())
    .distinctBy { it.url }.sortedBy { it.format == null }

fun filtered(hits:List<Hit>,free:Boolean) = hits.filter {
    !free || it.format in listOf("PDF","EPUB")
}
