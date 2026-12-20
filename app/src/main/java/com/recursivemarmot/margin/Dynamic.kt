package com.recursivemarmot.margin

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private fun json(url:String) = fetch(url).use {
    val source = it.body!!.source()
    require(!source.request(2_000_000))
    JSONObject(source.readUtf8())
}

fun commons(raw:String,page:Int=0):List<Hit> {
    val q=raw.removeSurrounding("《","》")
    val url="https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=30&prop=imageinfo&iiprop=url%7Cmime%7Csize&format=json".toHttpUrl()
        .newBuilder().addQueryParameter("gsroffset",(page*30).toString()).addQueryParameter("gsrsearch","filetype:pdf $q").build()
    return parseCommons(json(url.toString()))
}

fun parseCommons(root:JSONObject):List<Hit> = buildList {
    require(!root.has("error"))
    val pages=root.optJSONObject("query")?.optJSONObject("pages") ?: return@buildList
    for (key in pages.keys()) {
        val page=pages.getJSONObject(key)
        val info=page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
        val link=info.optString("url").toHttpUrlOrNull() ?: continue
        if (!link.isHttps || link.host!="upload.wikimedia.org" ||
            info.optString("mime")!="application/pdf" || !link.encodedPath.endsWith(".pdf",true) ||
            info.optLong("size") !in 1..268435456L) continue
        val title=page.getString("title").substringAfter(':').dropLast(4)
        add(Hit(title,"维基共享资源 · 扫描资料",link.newBuilder().query(null).build().toString(),"PDF"))
    }
}

private val license=Regex("""https?://creativecommons\.org/(publicdomain/(mark|zero)|licenses/by(-nc)?(-sa|-nd)?)/[0-9.]+/?""")
private val identifier=Regex("[a-zA-Z0-9_][a-zA-Z0-9._-]*")
private val slots=Semaphore(3)

suspend fun archives(raw:String,page:Int=0):List<Hit> = coroutineScope {
    val term=translatedTitle(raw).filter { it.isLetterOrDigit() || it==' ' }.trim().take(120)
    if(term.isBlank()) return@coroutineScope emptyList()
    val q="(title:(\"$term\") OR creator:(\"$term\")) AND mediatype:texts AND licenseurl:(*creativecommons.org*)"
    val url="https://archive.org/advancedsearch.php?rows=5&output=json".toHttpUrl().newBuilder()
        .addQueryParameter("page",(page+1).toString()).addQueryParameter("fl[]","identifier,title,licenseurl").addQueryParameter("q",q).build()
    val docs=json(url.toString()).getJSONObject("response").getJSONArray("docs")
    (0 until docs.length()).map { i ->
        async {
            val item=docs.getJSONObject(i)
            val id=item.optString("identifier")
            if (!identifier.matches(id) || !license.matches(item.optString("licenseurl"))) return@async emptyList<Hit>()
            val page=Hit(item.optString("title",id),"互联网档案馆 · 查看馆藏","https://archive.org/details/$id")
            slots.withPermit {
                ensureActive()
                try {
                    archiveFiles(id,json("https://archive.org/metadata/$id")).ifEmpty { listOf(page) }
                } catch (e:CancellationException) { throw e }
                catch (_:Exception) { listOf(page) }
            }
        }
    }.awaitAll().flatten()
}

fun archiveFiles(id:String,root:JSONObject):List<Hit> = buildList {
    val meta=root.getJSONObject("metadata")
    if (!identifier.matches(id) || meta.optString("identifier")!=id ||
        !license.matches(meta.optString("licenseurl")) || meta.optBoolean("access-restricted-item") ||
        meta.optBoolean("is_dark") || root.optBoolean("is_dark")) return@buildList
    val files=root.getJSONArray("files")
    for(i in 0 until files.length()) {
        val file=files.getJSONObject(i)
        val name=file.optString("name")
        val format=name.substringAfterLast('.').uppercase()
        if (format !in listOf("EPUB","PDF") || file.optBoolean("private") ||
            file.optLong("size") !in 1..268435456L || '/' in name || '\\' in name ||
            name.contains("_encrypted",true) || name.contains("_bw.",true)) continue
        val link="https://archive.org/download/".toHttpUrl().newBuilder().addPathSegment(id).addPathSegment(name).build()
        add(Hit(meta.optString("title",id),"互联网档案馆 · "+meta.optString("language","开放馆藏"),link.toString(),format))
    }
}

fun providerIds(category:Int) = when(category) {
    0 -> providers.indices.toList()
    6 -> listOf(5,7,8,9)
    7 -> listOf(6,1,7,8,9,10)
    else -> listOf(category-1)
}

fun matchesLanguage(hit:Hit,language:Int):Boolean {
    if(language==0) return true
    val chinese=when {
        hit.info.startsWith("英文") || "· eng" in hit.info -> false
        hit.info.startsWith("中文") || "· chi" in hit.info || "· zho" in hit.info -> true
        else -> hit.title.any { it in '\u3400'..'\u9fff' }
    }
    return if(language==1) chinese else !chinese &&
        (hit.info.startsWith("英文") || "· eng" in hit.info || hit.title.any { it in 'A'..'Z' || it in 'a'..'z' })
}

internal fun wikisource(term:String,page:Int,zh:Boolean):List<Hit> {
    val lang=if(zh) "zh" else "en"
    val url="https://$lang.wikisource.org/w/api.php?action=query&list=search&srnamespace=0&srlimit=15&format=json"
        .toHttpUrl().newBuilder().addQueryParameter("sroffset",(page*15).toString())
        .addQueryParameter("srsearch",term).build()
    return wikiRows(json(url.toString()),zh)
}

internal fun wikiRows(root:JSONObject,zh:Boolean):List<Hit> = buildList {
    val items=root.getJSONObject("query").getJSONArray("search")
    val lang=if(zh) "zh" else "en"
    for(i in 0 until items.length()) {
        val row=items.getJSONObject(i)
        val id=row.optLong("pageid")
        val title=row.optString("title").trim()
        if(title.isEmpty() || id<=0) continue
        add(Hit(title,(if(zh) "中文" else "英文")+" · 维基文库 · 原文页面",
            "https://$lang.wikisource.org/?curid=$id",availability="在线阅读"))
    }
}
