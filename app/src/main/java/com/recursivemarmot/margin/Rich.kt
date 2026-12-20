package com.recursivemarmot.margin

import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.jsoup.safety.Safelist
import java.io.*
import java.net.URI
import java.util.zip.ZipFile

data class LayoutDoc(val html:String, val images:List<String>)

fun layoutDoc(file:File,type:String):LayoutDoc = ZipFile(file).use { zip ->
    var remaining = 8L*1024*1024
    val images = mutableListOf<String>()
    fun xml(path:String):Element {
        val entry = zip.getEntry(path) ?: error("缺少 $path")
        remaining -= entry.size
        require(entry.size >= 0 && remaining >= 0)
        val raw = zip.getInputStream(entry).bufferedReader().use { it.readText() }
        return Jsoup.parse(raw,"",Parser.xmlParser())
    }
    fun resolve(base:String,ref:String):String {
        val target = URI(null,null,"/$base",null).resolve(ref.replace(" ","%20"))
        require(target.scheme == null && target.authority == null)
        return target.path.removePrefix("/")
    }
    fun picture(base:String, ref:String):String {
        val path = runCatching { resolve(base,ref) }.getOrNull() ?: return ""
        val entry = zip.getEntry(path) ?: return ""
        if (entry.size !in 1..12582912L || path.substringAfterLast('.').lowercase() !in
            setOf("png","jpg","jpeg","gif","webp","bmp")) return ""
        images += path
        return "https://book.invalid/" + images.lastIndex
    }
    val html = if (type == "EPUB") {
        val opf = xml("META-INF/container.xml").selectFirst("rootfile")!!.attr("full-path")
        val manifest = xml(opf)
        val items = manifest.select("item").associate { it.id() to it.attr("href") }
        val rules = Safelist.relaxed().addTags("figure","figcaption","sup","sub","section","del","ruby","rt")
            .addAttributes(":all","style").removeAttributes("a","href")
        manifest.select("itemref").joinToString("<hr>") { item ->
            val path = resolve(opf,items.getValue(item.attr("idref")))
            val body = xml(path).selectFirst("body") ?: return@joinToString ""
            body.select("img,image").forEach {
                val src = picture(path,it.attr("src").ifBlank { it.attr("xlink:href") })
                if (src.isBlank()) it.replaceWith(Element("small").text("［图片不可用］"))
                else it.tagName("img").attr("src",src)
            }
            body.select("[style]").forEach { el ->
                val safe = el.attr("style").split(';').filter {
                    Regex("""(?i)\s*(text-align|text-indent|font-weight|font-style|font-size|line-height|vertical-align)\s*:\s*[-. a-z0-9%]+""").matches(it)
                }
                el.attr("style",safe.joinToString(";"))
            }
            Jsoup.clean(body.html(),rules)
        }
    } else {
        val path = "word/document.xml"
        val refs = if (zip.getEntry("word/_rels/document.xml.rels") != null)
            xml("word/_rels/document.xml.rels").select("Relationship").associate { it.attr("Id") to it.attr("Target") }
            else emptyMap()
        val body = xml(path).getElementsByTag("w:body").first()!!
        fun Element.child(name:String) = children().firstOrNull { it.tagName()=="w:$name" }
        fun Element.prop(name:String) = child(name)?.attr("w:val").orEmpty()
        fun encode(e:Element, depth:Int):String {
            require(depth < 80)
            fun inside() = e.children().joinToString("") { encode(it,depth+1) }
            return when(e.tagName().substringAfter(':')) {
                "t" -> org.jsoup.nodes.Entities.escape(e.wholeText())
                "br" -> "<br>"
                "tab" -> "&emsp;"
                "blip","imagedata" -> {
                    val id = e.attr("r:embed").ifBlank { e.attr("r:id") }
                    val src = picture(path,refs[id].orEmpty())
                    if (src.isBlank()) "［图片不可用］" else "<img src='$src'>"
                }
                "tbl" -> "<div class='wide'><table>"+inside()+"</table></div>"
                "tr" -> "<tr>"+inside()+"</tr>"
                "tc" -> {
                    val span = e.child("tcPr")?.prop("gridSpan")?.toIntOrNull()?.coerceIn(1,100) ?: 1
                    "<td colspan='$span'>"+inside()+"</td>"
                }
                "p" -> {
                    val props = e.child("pPr")
                    val style = props?.prop("pStyle").orEmpty().lowercase()
                    val tag = when(style) {
                        "heading1","1","title" -> "h1"
                        "heading2","2" -> "h2"
                        "heading3","3" -> "h3"
                        else -> "p"
                    }
                    val align = props?.prop("jc")?.takeIf { it in listOf("center","right","left") } ?: "start"
                    val bullet = if (props?.child("numPr") != null) "• " else ""
                    "<$tag style='text-align:$align'>$bullet"+inside()+"</$tag>"
                }
                "r" -> {
                    val p = e.child("rPr")
                    var run = inside()
                    for ((key,tag) in mapOf("b" to "b","i" to "i","u" to "u","strike" to "s"))
                        if (p?.child(key)!=null && p.prop(key) !in listOf("0","false","none")) run="<$tag>$run</$tag>"
                    when(p?.prop("vertAlign")) {
                        "superscript" -> "<sup>$run</sup>"
                        "subscript" -> "<sub>$run</sub>"
                        else -> run
                    }
                }
                "del","pPr","rPr","tcPr","fallback","Fallback" -> ""
                else -> inside()
            }
        }
        encode(body,0)
    }
    LayoutDoc(html,images)
}

@Composable
fun RichView(file:File,type:String,night:Boolean,size:Int,paper:Int,font:Int,leading:Double,gutter:Int) {
    var doc by remember(file) { mutableStateOf<LayoutDoc?>(null) }
    var failed by remember(file) { mutableStateOf(false) }
    LaunchedEffect(file) {
        try { doc = withContext(Dispatchers.IO) { layoutDoc(file,type) } }
        catch (e:Exception) { failed = true }
    }
    val layout = doc
    if (layout == null) {
        if (failed) Text("无法呈现图文，请切换文字模式") else CircularProgressIndicator()
        return
    }
    Text("图文预览 · 滚动阅读，切回文字模式可记笔记",Modifier.padding(8.dp),style=MaterialTheme.typography.labelMedium)
    val bg = if (night) "#191918" else "#"+papers.getOrElse(paper){papers.first()}.toString(16).takeLast(6)
    val family=listOf("serif","sans-serif","monospace").getOrElse(font){"serif"}
    val ink = if (night) "#d1cdc4" else "#242321"
    key(night,size,paper,font,leading,gutter) {
        AndroidView(modifier=Modifier.fillMaxSize(),factory={ ctx ->
            WebView(ctx).apply {
                settings.apply {
                    javaScriptEnabled=false
                    allowFileAccess=false
                    allowContentAccess=false
                    blockNetworkLoads=true
                    builtInZoomControls=true
                    displayZoomControls=false
                }
                setBackgroundColor(android.graphics.Color.parseColor(bg))
                webViewClient=object:WebViewClient() {
                    override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=true
                    override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse {
                        fun reject() = WebResourceResponse("text/plain",null,null)
                        val uri = request.url
                        if (uri.host!="book.invalid") return reject()
                        val name = layout.images.getOrNull(uri.lastPathSegment?.toIntOrNull() ?: -1) ?: return reject()
                        return runCatching {
                            val bytes = ZipFile(file).use { it.getInputStream(it.getEntry(name)).use { stream -> stream.readBytes() } }
                            val mime = when(val ext=name.substringAfterLast('.').lowercase()) {
                                "jpg" -> "jpeg"
                                else -> ext
                            }
                            WebResourceResponse("image/$mime",null,bytes.inputStream())
                        }.getOrElse { reject() }
                    }
                }
                val head = """<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width">
                    <meta http-equiv="Content-Security-Policy" content="default-src 'none';img-src https://book.invalid;style-src 'unsafe-inline'">
                    <style>body{background:$bg;color:$ink;font:${size}px $family;margin:16px ${gutter}px;line-height:$leading;overflow-wrap:anywhere}
                    img{display:block;max-width:100%;height:auto;margin:auto}table{border-collapse:collapse;display:block;overflow:auto}
                    td,th{border:1px solid #888;padding:6px;min-width:4em}td p{margin:0}blockquote{margin:1em;border-left:3px solid #579ddd;padding-left:1em}
                    h1{font-size:1.5em}h2{font-size:1.3em}pre{white-space:pre-wrap}</style>"""
                loadDataWithBaseURL("https://book.invalid/",head+layout.html,"text/html","UTF-8",null)
            }
        },onRelease={ it.destroy() })
    }
}
