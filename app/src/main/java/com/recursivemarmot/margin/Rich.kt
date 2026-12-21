package com.recursivemarmot.margin

import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.saveable.rememberSaveable
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.roundToInt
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

// Merge stylesheet and inline paragraph styles into the sanitized HTML. Jsoup.clean
// drops stylesheet rules and the body wrapper, so apply them to elements first.
private fun applyCssStyles(document:Element, body:Element, rules:List<CssRule>) {
    val allowed = setOf("text-indent","text-align","font-weight","font-style","vertical-align")
    val inherited = setOf("text-indent","text-align","font-weight","font-style")
    val styled = LinkedHashMap<Element,LinkedHashMap<String,String>>()
    for(rule in rules.sortedBy { it.specificity }) {
        val declarations = rule.declarations.filterKeys { it in allowed }
        if(declarations.isEmpty()) continue
        val selected = runCatching { document.select(rule.selector) }.getOrNull() ?: continue
        for(el in selected) styled.getOrPut(el) { LinkedHashMap() }.putAll(declarations)
    }
    for(el in document.select("[style]")) {
        val declarations = parseDeclarations(el.attr("style")).filterKeys { it in allowed }
        if(declarations.isNotEmpty()) styled.getOrPut(el) { LinkedHashMap() }.putAll(declarations)
    }
    val rootStyle = LinkedHashMap<String,String>()
    for(ancestor in listOfNotNull(document.selectFirst("html"), body)) {
        styled[ancestor]?.filterKeys { it in inherited }?.let { rootStyle.putAll(it) }
    }
    if(rootStyle.isNotEmpty()) for(child in body.children()) {
        val declarations = styled.getOrPut(child) { LinkedHashMap() }
        for((key,value) in rootStyle) if(key !in declarations) declarations[key]=value
    }
    for((el,declarations) in styled) {
        el.attr("style",declarations.entries.joinToString(";") { "${it.key}:${it.value}" })
    }
}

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
    fun cssText(path:String):String {
        val entry = zip.getEntry(path) ?: return ""
        remaining -= entry.size
        require(entry.size >= 0 && remaining >= 0)
        return zip.getInputStream(entry).bufferedReader().use { it.readText() }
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
        manifest.select("itemref").joinToString("\n") { item ->
            val path = resolve(opf,items.getValue(item.attr("idref")))
            val document = xml(path)
            val body = document.selectFirst("body") ?: return@joinToString ""
            body.select("img,image").forEach {
                val src = picture(path,it.attr("src").ifBlank { it.attr("xlink:href") })
                if (src.isBlank()) it.replaceWith(Element("small").text("［图片不可用］"))
                else it.tagName("img").attr("src",src)
            }
            // Remove visual spacer paragraphs without dropping images, tables or verse.
            body.select("p,div,span,section,h1,h2,h3,h4,h5,h6").asReversed().forEach { el ->
                if(el.childrenSize()==0 || el.children().all { it.normalName()=="br" }) {
                    if(el.text().all { it.isWhitespace() || it=='\u200b' || it=='\ufeff' }) el.remove()
                }
            }
            body.select("br").forEach { br ->
                val parent=br.parent() ?: return@forEach
                val prev=br.previousSibling()
                val next=br.nextSibling()
                if(prev==null || next==null || prev is Element && (prev.isBlock || prev.normalName()=="br") ||
                    next is Element && next.isBlock || parent.normalName()=="body") br.remove()
            }
            val chapterCss = buildString {
                for(style in document.select("style")) append('\n').append(style.wholeText())
                for(link in document.select("link")) {
                    if("stylesheet" !in link.attr("rel").lowercase()) continue
                    val href = link.attr("href")
                    if(href.isEmpty()) continue
                    val cssPath = runCatching { resolve(path,href) }.getOrNull() ?: continue
                    append('\n').append(cssText(cssPath))
                }
            }
            applyCssStyles(document,body,parseCssRules(chapterCss))
            body.select("[style]").forEach { el ->
                val safe = el.attr("style").split(';').filter {
                    Regex("""(?i)\s*(text-align|text-indent|font-weight|font-style|vertical-align)\s*:\s*[-. a-z0-9%]+""").matches(it)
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
        val docStyles = if (zip.getEntry("word/styles.xml") != null)
            docxStyles(xml("word/styles.xml")) else DocxStyles(null, emptyMap())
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
                    val indent = paragraphIndentEm(props,docStyles)
                    val css = buildString {
                        append("text-align:").append(align)
                        if (indent != null && indent > 0) append(";text-indent:").append(cssEm(indent))
                    }
                    "<$tag style='$css'>$bullet"+inside()+"</$tag>"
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

// CSS columns overflow horizontally. Keep the WebView offline and JavaScript disabled.
private class ColumnReader(ctx:android.content.Context):WebView(ctx) {
    fun columns():Int=if(width>0) (computeHorizontalScrollRange().toFloat()/width).roundToInt().coerceAtLeast(1) else 1
}

@Composable
fun RichView(file:File,type:String,night:Boolean,size:Int,paper:Int,font:Int,leading:Double,gutter:Int,
             paged:Boolean=false,tapMode:Int=0,indent:Int=0) {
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
    var index by rememberSaveable(file.path) { mutableIntStateOf(0) }
    var count by remember { mutableIntStateOf(1) }
    var reader by remember { mutableStateOf<ColumnReader?>(null) }
    fun turn(delta:Int) {
        val web=reader ?: return
        count=web.columns()
        index=(index+delta).coerceIn(0,count-1)
        web.scrollTo(index*web.width,0)
    }
    if(paged) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        verticalAlignment=Alignment.CenterVertically){
        TextButton({turn(-1)},enabled=index>0){Text("上一页")}
        Text("图文 · ${index+1} / $count",style=MaterialTheme.typography.labelMedium)
        TextButton({turn(1)},enabled=index+1<count){Text("下一页")}
    } else Text("图文预览 · 滚动阅读，切回文字模式可记笔记",Modifier.padding(8.dp),style=MaterialTheme.typography.labelMedium)
    val bg = if (night) "#191918" else "#"+papers.getOrElse(paper){papers.first()}.toString(16).takeLast(6)
    val family=listOf("serif","sans-serif","monospace").getOrElse(font){"serif"}
    val ink = if (night) "#d1cdc4" else "#242321"
    val indentStyle=when(indent) {
        1 -> "p{text-indent:2em!important}"
        2 -> "p{text-indent:0!important}"
        else -> ""
    }
    val epubStyle=if(type=="EPUB") """
        p,div,section,figure,pre{margin:0;padding:0}
        p+p{margin-top:.28em}
        p:empty,div:empty{display:none}
        h1,h2,h3,h4,h5,h6{margin:.55em 0 .35em;break-after:avoid;line-height:1.35}
        blockquote{margin:.35em .6em}
        img{max-width:100%!important;height:auto!important;object-fit:contain}
        pre{white-space:pre-wrap}
    """ else ""
    val indentCss=if(type in listOf("EPUB","DOCX")) indentStyle else ""
    BoxWithConstraints(Modifier.fillMaxSize()){
    val columnHeight=(maxHeight.value.toInt()-22).coerceAtLeast(1)
    val pageStyle=if(paged) """
        html{overflow-y:hidden;overflow-x:auto}
        body{margin:10px ${gutter}px;height:${columnHeight}px;column-count:1;column-fill:auto;
             column-gap:${2*gutter}px;orphans:1;widows:1;-webkit-text-size-adjust:100%}
        img{width:auto!important;max-height:${columnHeight}px!important;break-inside:avoid}
        table{display:table;width:100%;table-layout:fixed;overflow-wrap:anywhere}
        td,th{padding:2px;min-width:0}
    """ else ""
    key(night,size,paper,font,leading,gutter,paged,columnHeight,tapMode,indent) {
        AndroidView(modifier=Modifier.fillMaxSize().clipToBounds(),factory={ ctx ->
            ColumnReader(ctx).apply {
                if(paged) {
                    reader=this
                    isHorizontalScrollBarEnabled=false
                    isVerticalScrollBarEnabled=false
                    overScrollMode=android.view.View.OVER_SCROLL_NEVER
                    var x=0f
                    var y=0f
                    val density=resources.displayMetrics.density
                    setOnTouchListener { _,event ->
                        when(event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> { x=event.x; y=event.y }
                            MotionEvent.ACTION_UP -> {
                                val dx=event.x-x
                                val dy=event.y-y
                                if(abs(dx)>36*density && abs(dx)>abs(dy)) turn(if(dx<0) 1 else -1)
                                else if(abs(dx)<8*density && abs(dy)<8*density && tapMode!=2) {
                                    val side=tapZone(x,width)
                                    if(side!=0) turn(if(tapMode==1) -side else side)
                                }
                            }
                        }
                        true
                    }
                }
                settings.apply {
                    javaScriptEnabled=false
                    allowFileAccess=false
                    allowContentAccess=false
                    blockNetworkLoads=true
                    builtInZoomControls=!paged
                    displayZoomControls=false
                }
                setBackgroundColor(android.graphics.Color.parseColor(bg))
                webViewClient=object:WebViewClient() {
                    override fun onPageFinished(view:WebView,url:String) {
                        if(paged) view.postVisualStateCallback(1,object:WebView.VisualStateCallback(){
                            override fun onComplete(requestId:Long) {
                                if(reader===view) turn(0)
                            }
                        })
                    }
                    override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=true
                    override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse? {
                        fun reject() = WebResourceResponse("text/plain",null,null)
                        val uri = request.url
                        // loadDataWithBaseURL may dispatch the generated main document here.
                        if(request.isForMainFrame && (uri.scheme=="data" || uri.host=="book.invalid")) return null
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
                    h1{font-size:1.5em}h2{font-size:1.3em}pre{white-space:pre-wrap}$indentCss$epubStyle$pageStyle</style>"""
                loadDataWithBaseURL("https://book.invalid/",head+layout.html,"text/html","UTF-8",null)
            }
        },onRelease={ if(reader===it) reader=null; it.destroy() })
    }
    }
}
