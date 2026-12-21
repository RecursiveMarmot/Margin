package com.recursivemarmot.margin

import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream

data class Hit(val title: String, val info: String, val url: String, val format: String? = null, val author:String="",val year:String="",val availability:String="")

val client = OkHttpClient.Builder()
    .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .build()

fun fetch(url: String): Response {
    require(url.toHttpUrl().isHttps) { "仅支持 HTTPS 链接" }
    val response = client.newCall(Request.Builder().header("User-Agent","Margin/1.8 (https://github.com/RecursiveMarmot/Margin)").url(url).build()).execute()
    if (!response.isSuccessful) {
        response.close()
        throw IOException("请求失败 HTTP " + response.code)
    }
    return response
}

fun catalogQuery(raw: String) = when (raw.removeSurrounding("《", "》")) {
    "证券分析", "證券分析" -> "Security Analysis Benjamin Graham"
    "聪明的投资者", "聰明的投資者" -> "The Intelligent Investor Benjamin Graham"
    "穷查理宝典", "窮查理寶典" -> "Poor Charlie's Almanack"
    "格雷厄姆" -> "Benjamin Graham"
    else -> raw
}

fun lookup(query: String, category: Int, page:Int=0): List<Hit> {
    if (category == 2) {
        val url = "https://export.arxiv.org/api/query".toHttpUrl().newBuilder()
            .addQueryParameter("search_query", "all:" + query)
            .addQueryParameter("start",(page*10).toString()).addQueryParameter("max_results", "10").build()
        return fetch(url.toString()).use { response ->
            val source = response.body!!.source()
            require(!source.request(2_000_000))
            parsePapers(source.inputStream())
        }
    }
    require(category==1)
    val url = "https://gutendex.com/books/".toHttpUrl().newBuilder()
        .addQueryParameter("search", query).addQueryParameter("page",(page+1).toString())
    val json = fetch(url.build().toString()).use { response ->
        val source = response.body!!.source()
        require(!source.request(2_000_000)) { "结果过大，请缩小搜索范围" }
        JSONObject(source.readUtf8())
    }
    return parseHits(json)
}

fun parsePapers(stream: InputStream): List<Hit> {
    val papers = mutableListOf<Hit>()
    val parser = SAXParserFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://xml.org/sax/features/external-general-entities", false)
        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
    }.newSAXParser()
    parser.parse(stream, object : DefaultHandler() {
        var inEntry = false
        var title = ""
        var id = ""
        val text = StringBuilder()
        override fun startElement(uri: String, local: String, q: String, attrs: Attributes) {
            if (local == "entry") { inEntry = true; title = ""; id = "" }
            text.clear()
        }
        override fun characters(ch: CharArray, start: Int, length: Int) { text.append(ch,start,length) }
        override fun endElement(uri: String, local: String, q: String) {
            if (!inEntry) return
            when (local) {
                "id" -> id = text.toString().trim().substringAfter("/abs/", "")
                "title" -> title = text.toString().trim().replace('\n',' ')
                "entry" -> {
                    if (id.matches(Regex("[a-zA-Z0-9./-]+")) && title.isNotBlank())
                        papers += Hit(title,"arXiv · $id","https://arxiv.org/pdf/$id","PDF")
                    inEntry = false
                }
            }
        }
    })
    return papers
}

fun parseHits(json: JSONObject): List<Hit> = buildList {
    val list = json.getJSONArray("results")
    for (index in 0 until list.length()) {
        val item = list.getJSONObject(index)
        val title = item.getString("title")
        run {
            val formats = item.getJSONObject("formats")
            val link = formats.optString("application/epub+zip")
            if (link.startsWith("https://") && !item.optBoolean("copyright", true)) {
                val author = item.optJSONArray("authors")?.optJSONObject(0)?.optString("name").orEmpty()
                val language = when(item.optJSONArray("languages")?.optString(0)) {
                    "zh" -> "中文 · "
                    "en" -> "英文 · "
                    else -> ""
                }
                add(Hit(title, "$language$author · Gutenberg", link, "EPUB",author=author))
            }
        }
    }
}
