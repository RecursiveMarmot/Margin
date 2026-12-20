package com.recursivemarmot.margin

import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

internal data class Work(val titles:List<String>,val author:String)
internal val works by lazy {
    listOf(
        Work(listOf("证券分析","Security Analysis","證券分析"),"Benjamin Graham"),
        Work(listOf("聪明的投资者","The Intelligent Investor","聰明的投資者"),"Benjamin Graham"),
        Work(listOf("穷查理宝典","Poor Charlie's Almanack","窮查理寶典"),"Charlie Munger"),
        Work(listOf("国富论","The Wealth of Nations"),"Adam Smith")
    )+literature("").map { Work(it.title.split(" · "),it.info.split(" · ").getOrNull(1).orEmpty()) }
}
private val aliases by lazy {
    works.flatMap { w -> w.titles.map { canonical(it) to w } }.toMap()
}
internal fun knownWork(query:String)=aliases[canonical(query)]
private val editionSuffix=Regex("""\s*[\(（【\[][^)）】\]]{0,32}(版|本|edition)[)）】\]]\s*$""",RegexOption.IGNORE_CASE)
private val numberedEdition=Regex("""[,\s]+(?:\d+(?:st|nd|rd|th)|first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)\s+(?:ed\.?|edition)$""",RegexOption.IGNORE_CASE)
private val secondary=Regex("""解读|导读|摘要|书评|改编|精读|读后感|\b(a play|dramatized|dramatised|adaptation|retold|retelling|study guide|summary|criticism|review|analysis of|sequel|parody|abridged|workbook)\b""",RegexOption.IGNORE_CASE)
private val volume=Regex("""\b(vol(?:ume)?\.?|part)\s+[ivx\d]+\b|第[一二三四五六七八九十\d]+卷""",RegexOption.IGNORE_CASE)
internal fun bookKey(title:String):String {
    val base=title.trim().replace(editionSuffix,"").replace(numberedEdition,"").removeSurrounding("《","》")
    val clean=base.substringBefore(" by ").takeIf { prefix ->
        val author=knownWork(prefix)?.author?.substringAfterLast(' ') ?: return@takeIf false
        author.isNotBlank() && base.substringAfter(" by ","").contains(author,true)
    } ?: base
    val match=knownWork(clean) ?: knownWork(clean.substringBefore(" · "))?.takeIf { work ->
        clean.split(" · ").all { knownWork(it)==work }
    }
    return canonical(match?.titles?.first() ?: clean)
}
internal fun isDerivative(hit:Hit,terms:List<String>) =
    hit.info.startsWith("相关资料") ||
        (hit.info.startsWith("arXiv") && terms.any { knownWork(it)!=null }) || terms.none {canonical(it)==canonical(hit.title)} &&
        (secondary.containsMatchIn(hit.title) || volume.containsMatchIn(hit.title))

internal fun suggestions(q:String,history:List<String>,local:List<String>):List<String> {
    val needle=canonical(q)
    if(needle.isBlank() || q.contains("://")) return emptyList()
    return (history+local+works.flatMap { it.titles+it.author })
        .filter { val key=canonical(it); key!=needle && key.contains(needle) }
        .distinctBy(::canonical).sortedByDescending { canonical(it).startsWith(needle) }.take(5)
}

internal fun recentQueries(old:List<String>,q:String):List<String> {
    val text=q.trim()
    if(text.isEmpty() || text.length>100 || "://" in text || text.contains('\n') || text.startsWith("sk-")) return old
    return (listOf(text)+old).distinctBy(::canonical).take(10)
}

internal fun access(hit:Hit) = when {
    hit.format=="下载" -> "文件直链"
    hit.format!=null -> "可下载 · "+hit.format
    hit.availability.isNotBlank() -> hit.availability
    "分册试读" in hit.info -> "分册试读"
    "试读" in hit.info -> "在线试读"
    "平台阅读" in hit.info -> "平台阅读 · 可能付费"
    "档案馆" in hit.info -> "馆藏页面"
    else -> "书目信息"
}

internal fun groupWorks(base:List<Hit>,terms:List<String>,plan:Plan?):List<List<Hit>> {
    val groups=base.distinctBy {it.url}.groupBy {bookKey(it.title).ifBlank {it.url}}
    return groups.values.map { group ->
        group.sortedByDescending { relevance(it,terms,plan)+(if(it.format!=null) 8 else 0) }
    }
}

private val probeClient by lazy {
    client.newBuilder().callTimeout(10,TimeUnit.SECONDS).followSslRedirects(false).build()
}
internal suspend fun verifyResource(hit:Hit):String=withContext(Dispatchers.IO) {
    val url=hit.url.toHttpUrl()
    require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
    val request=Request.Builder().url(url).header("Range","bytes=0-4095").build()
    try {
        probeClient.newCall(request).execute().use { response ->
            when(response.code) {
                404,410 -> "链接失效"
                401,403 -> "需要授权或网站限制访问"
                429 -> "请求过多，请稍后重试"
                in 200..299 -> {
                    val bytes=response.peekBody(4096).bytes()
                    when {
                        hit.format==null -> "页面可访问"
                        bytes.take(1024).toByteArray().toString(Charsets.ISO_8859_1).contains("%PDF-") -> "已检测到 PDF 文件头"
                        bytes.size>3 && bytes[0]==80.toByte() && bytes[1]==75.toByte() -> "已检测到压缩文档，导入时确认格式"
                        else -> "未检测到电子书文件头"
                    }
                }
                else -> "暂时无法核验 · HTTP "+response.code
            }
        }
    } catch (_:IOException) { "网络超时或服务暂不可用" }
}
