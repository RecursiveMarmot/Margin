package com.recursivemarmot.margin

import java.io.File
import java.net.URI
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

private val redirectName = Regex("""(?i)redirection(?:\s*\(\d+\))?(?:\.[a-z0-9]+)*""")
internal fun isRedirectTitle(value:String) = redirectName.matches(value.trim())

private fun usableTitle(text:String):String? = text.trim().takeIf {
    it.isNotEmpty() && !isRedirectTitle(it) &&
        it.lowercase() !in setOf("untitled","unknown","无标题","未命名","cover","封面","title page")
}

private fun Element.named(name:String) = tagName().substringAfterLast(':').equals(name,true)

private fun <T> ZipFile.withPackage(read:(String,Element,(String)->Element)->T):T {
    val zip=this
    // Only inspect the package and, if necessary, its title page. Never unpack the book.
    var remaining=4L*1024*1024
    fun xml(path:String):Element {
        val entry=zip.getEntry(path) ?: error("缺少书籍元数据")
        require(entry.size in 1..remaining)
        remaining-=entry.size
        return zip.getInputStream(entry).use { Jsoup.parse(it,null,"",Parser.xmlParser()) }
    }
    val container=xml("META-INF/container.xml")
    val path=container.getAllElements().first { it.named("rootfile") }.attr("full-path")
    val pkg=xml(path)
    return read(path,pkg,::xml)
}

private fun localEntry(base:String,href:String):String? {
    val target=URI(null,null,"/$base",null).resolve(href.replace(" ","%20"))
    if(target.scheme!=null || target.authority!=null) return null
    return target.path.removePrefix("/")
}

internal fun ZipFile.epubCoverEntry():java.util.zip.ZipEntry? = withPackage { path,pkg,xml ->
    val items=pkg.getAllElements().filter { it.named("item") }
    val coverId=pkg.getAllElements().firstOrNull {
        it.named("meta") && it.attr("name").equals("cover",true)
    }?.attr("content")?.takeIf { it.isNotBlank() }
    val candidates=listOfNotNull(
        items.firstOrNull { "cover-image" in it.attr("properties").split(' ') },
        items.firstOrNull { it.id()==coverId },
        items.firstOrNull { it.attr("media-type").startsWith("image/") &&
            it.attr("href").substringAfterLast('/').substringBeforeLast('.').equals("cover",true) },
        items.firstOrNull { it.id().equals("cover",true) }
    )
    for(item in candidates.distinct()) {
        var entry=localEntry(path,item.attr("href")) ?: continue
        if(item.attr("media-type")=="application/xhtml+xml"){
            val image=xml(entry).selectFirst("img,image") ?: continue
            val src=image.attr("src").ifBlank { image.attr("xlink:href") }
            entry=localEntry(entry,src) ?: continue
        }
        val candidate=getEntry(entry) ?: continue
        if(candidate.size in 1L..12L*1024*1024) return@withPackage candidate
    }
    null
}

private fun epubTitle(file:File,tryTitlePage:Boolean):String? = ZipFile(file).use { zip ->
    zip.withPackage { path,pkg,xml ->
        val metadata=pkg.getAllElements().firstOrNull { it.named("metadata") }
        if(metadata!=null) {
            val fields=metadata.children().toList()
            val main=fields.firstOrNull {
                it.named("meta") && it.attr("property")=="title-type" && it.text()=="main"
            }?.attr("refines")?.removePrefix("#")?.takeIf { it.isNotBlank() }
            val titles=fields.filter { it.named("title") }
            val preferred=titles.firstOrNull { it.id()==main }
            val title=preferred?.let { usableTitle(it.text()) }
                ?: titles.firstNotNullOfOrNull { usableTitle(it.text()) }
            if(title!=null) return@withPackage title
        }
        if(!tryTitlePage) return@withPackage null
        val items=pkg.getAllElements().filter { it.named("item") && it.attr("media-type")=="application/xhtml+xml" }
        val first=pkg.getAllElements().firstOrNull { it.named("itemref") }?.attr("idref")
        val page=items.firstOrNull { "titlepage" in it.id().lowercase() || "titlepage" in it.attr("href").lowercase() }
            ?: items.firstOrNull { it.id()==first } ?: return@withPackage null
        val target=localEntry(path,page.attr("href")) ?: return@withPackage null
        val html=xml(target)
        html.select("head title, body h1").firstNotNullOfOrNull { usableTitle(it.text()) }
    }
}

internal fun epubShelfTitle(file:File,name:String,id:String):String {
    val base=name.substringBeforeLast('.').trim()
    val fallback=base.takeUnless { it.isBlank() || isRedirectTitle(it) }
    val title=try { epubTitle(file,fallback==null) } catch(_:Exception){ null }
    return title ?: fallback ?: "未命名 EPUB · "+id.take(8)
}
