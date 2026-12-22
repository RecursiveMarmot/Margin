package com.recursivemarmot.margin

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.*
import java.net.URI
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

private const val TEXT_LIMIT = 12 * 1024 * 1024
private const val FILE_LIMIT = 256L * 1024 * 1024

private val sectionCache = object : LinkedHashMap<String, List<String>>(4, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > 2
}

internal fun readSectionsCached(file: File, type: String): List<String> {
    val key = file.path + "|" + file.lastModified() + "|" + file.length() + "|" + type
    synchronized(sectionCache) { sectionCache[key]?.let { return it } }
    val result = readSections(file, type)
    synchronized(sectionCache) { sectionCache[key] = result }
    return result
}

private fun cjkChar(c: Char) = c.code >= 0x2E80

private val blockTags = setOf("body", "p", "div", "section", "article", "aside", "header", "footer",
    "main", "nav", "blockquote", "li", "ul", "ol", "dl", "dt", "dd", "h1", "h2", "h3", "h4", "h5",
    "h6", "pre", "figure", "figcaption", "tr", "td", "th", "table")

private class EpubFrame(val tag: String, val id: String?, val classes: Set<String>,
                        val block: Boolean, var indent: Double, var emitted: Boolean = false)

private data class CssCompound(val tag: String?, val id: String?, val classes: List<String>)

private fun parseCssCompound(raw: String): CssCompound? {
    if (raw.isEmpty()) return null
    var i = 0
    var tag: String? = null
    var id: String? = null
    val classes = mutableListOf<String>()
    if (raw[0] == '*') {
        i = 1
    } else if (raw[0].isLetter()) {
        val end = scanCssName(raw, 0)
        tag = raw.substring(0, end).lowercase()
        i = end
    }
    while (i < raw.length) {
        val c = raw[i]
        if (c == '.' || c == '#') {
            val end = scanCssName(raw, i + 1)
            if (end == i + 1) return null
            val name = raw.substring(i + 1, end)
            if (c == '.') classes += name else id = name
            i = end
        } else return null
    }
    return CssCompound(tag, id, classes)
}

private fun compoundMatches(compound: CssCompound, frame: EpubFrame): Boolean {
    if (compound.tag != null && compound.tag != frame.tag) return false
    if (compound.id != null && compound.id != frame.id) return false
    return compound.classes.all { it in frame.classes }
}

private data class CompiledSelector(val compounds: List<CssCompound>)

private fun compileSelector(selector: String): CompiledSelector? {
    val parts = selector.replace(">", " ").trim().split(Regex("\\s+"))
    if (parts.isEmpty()) return null
    return CompiledSelector(parts.map { parseCssCompound(it) ?: return null })
}

private fun selectorMatches(selector: CompiledSelector, stack: List<EpubFrame>): Boolean {
    val compounds = selector.compounds
    if (stack.isEmpty()) return false
    if (!compoundMatches(compounds.last(), stack.last())) return false
    var frameIndex = stack.size - 2
    for (ci in compounds.lastIndex - 1 downTo 0) {
        var matched = false
        while (frameIndex >= 0) {
            if (compoundMatches(compounds[ci], stack[frameIndex])) {
                matched = true
                frameIndex--
                break
            }
            frameIndex--
        }
        if (!matched) return false
    }
    return true
}

private data class CompiledRule(val selector: CompiledSelector, val specificity: Int, val indent: Double)

private fun compileCss(text: String): List<CompiledRule> {
    if (text.isBlank()) return emptyList()
    return parseCssRules(text).mapNotNull { rule ->
        val value = rule.declarations["text-indent"] ?: return@mapNotNull null
        val indent = cssIndentEm(value) ?: return@mapNotNull null
        val selector = compileSelector(rule.selector) ?: return@mapNotNull null
        CompiledRule(selector, rule.specificity, indent)
    }
}

fun InputStream.copyChecked(dest: File, update: (Long) -> Unit): String {
    val hash = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(65536)
    var size = 0L
    dest.outputStream().use { out ->
        while (true) {
            val n = read(buf)
            if (n < 0) break
            size += n
            require(size <= FILE_LIMIT) { "文件超出 256 MB 上限" }
            hash.update(buf, 0, n)
            out.write(buf, 0, n)
            update(size)
        }
    }
    require(size > 0) { "文件为空" }
    return hash.digest().joinToString("") { "%02x".format(it) }
}

fun detect(file: File, name: String): String {
    val bytes = ByteArray(12)
    file.inputStream().use { it.read(bytes) }
    val head = String(bytes, Charsets.ISO_8859_1)
    return when {
        head.startsWith("%PDF-") -> "PDF"
        head.startsWith("PK") -> ZipFile(file).use {
            when {
                it.getEntry("word/document.xml") != null -> "DOCX"
                it.getEntry("META-INF/container.xml") != null -> "EPUB"
                else -> error("压缩包不是 DOCX 或 EPUB")
            }
        }
        head.startsWith("ÐÏ") -> error("旧版 DOC 或加密文档暂不支持")
        name.endsWith(".txt", true) -> "TXT"
        else -> error("请选择 PDF、DOCX、EPUB 或 TXT 文件")
    }
}

private fun decode(bytes: ByteArray): String {
    val text = when {
        bytes.size >= 2 && bytes[0] == (-1).toByte() && bytes[1] == (-2).toByte() ||
            bytes.size >= 2 && bytes[0] == (-2).toByte() && bytes[1] == (-1).toByte() ->
            String(bytes, Charsets.UTF_16)
        else -> runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() }
            .getOrElse { String(bytes, charset("GB18030")) }
    }.removePrefix("\uFEFF").trim { it == ' ' || it == '\t' || it == '\n' || it == '\r' }
    val html = text.take(1000).contains(Regex("(?i)<(!doctype\\s+html|html|head|body)\\b"))
    require('\u0000' !in text && !html) { "内容不是纯文本" }
    return text.replace("\r\n", "\n").replace('\r', '\n')
}

// Stable source positions used by the shelf, notes, chapter index and AI citations.
fun sections(text: String): List<String> {
    val result = ArrayList<String>()
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 420, text.length)
        if (end < text.length) {
            val split = text.lastIndexOfAny(charArrayOf('\n', '。', '！', '？', ' '), end - 1)
            if (split >= start + 210) end = split + 1
            if (text[end - 1].isHighSurrogate()) end--
        }
        result += text.substring(start, end)
        start = end
    }
    require(result.isNotEmpty()) { "未提取到正文，可能是图片或受保护的文件" }
    return result
}

fun readSections(file: File, type: String): List<String> {
    require(type != "PDF")
    if (type == "TXT") {
        require(file.length() <= TEXT_LIMIT) { "TXT 超出 12 MB 上限" }
        return sections(decode(file.readBytes()))
    }
    return ZipFile(file).use { zip ->
        require(zip.size() <= 10000) { "文件条目过多" }
        val body = StringBuilder()
        var budget = TEXT_LIMIT.toLong()
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        fun xmlText(path: String): String {
            val entry = zip.getEntry(path) ?: error("缺少章节或文档结构")
            budget -= entry.size
            require(entry.size >= 0 && budget >= 0) { "解压后正文超出 12 MB 上限" }
            val xml = zip.getInputStream(entry).bufferedReader().use { it.readText() }
            require(!xml.contains("<!ENTITY", true)) { "不支持自定义 XML 实体" }
            return xml
        }
        fun parse(path: String, handler: DefaultHandler) {
            val xml = xmlText(path)
            val reader = factory.newSAXParser().xmlReader
            reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }
            reader.contentHandler = handler
            reader.parse(InputSource(StringReader(xml)))
        }
        fun saxAttr(attrs: Attributes, name: String): String? {
            for (i in 0 until attrs.length) {
                if (attrs.getLocalName(i) == name || attrs.getQName(i) == name ||
                    attrs.getQName(i) == "w:$name") return attrs.getValue(i)
            }
            return null
        }
        fun resolveFrom(base: String, ref: String): String? {
            val target = runCatching {
                URI(null, null, "/$base", null).resolve(ref.replace(" ", "%20"))
            }.getOrNull() ?: return null
            if (target.scheme != null || target.authority != null) return null
            return target.path.removePrefix("/")
        }
        val cssCache = mutableMapOf<String, List<CompiledRule>>()
        fun chapter(path: String) {
            var show = false
            var hidden = 0
            if (type == "DOCX") {
                val styles = if (zip.getEntry("word/styles.xml") != null)
                    docxStyles(Jsoup.parse(xmlText("word/styles.xml"), "", Parser.xmlParser()))
                else DocxStyles(null, emptyMap())
                class Paragraph {
                    var style: String? = null
                    var direct: Double? = null
                    var hasDirect = false
                    var emitted = false
                }
                val paragraphs = ArrayDeque<Paragraph>()
                var pprDepth = 0
                parse(path, object : DefaultHandler() {
                    override fun startElement(uri: String, local: String, q: String, attrs: Attributes) {
                        when (local) {
                            "p" -> paragraphs.addLast(Paragraph())
                            "pPr" -> pprDepth++
                            "pStyle" -> paragraphs.lastOrNull()?.style = saxAttr(attrs, "val")
                            "ind" -> if (pprDepth > 0) paragraphs.lastOrNull()?.let { para ->
                                para.hasDirect = true
                                para.direct = docxIndentEm(saxAttr(attrs, "firstLineChars"),
                                    saxAttr(attrs, "firstLine"), saxAttr(attrs, "hangingChars"),
                                    saxAttr(attrs, "hanging"))
                            }
                            "t" -> show = true
                            "br" -> body.appendLine()
                            "tab" -> body.append('\t')
                        }
                    }
                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (!show) return
                        val para = paragraphs.lastOrNull()
                        if (para != null && !para.emitted) {
                            var i = start
                            val end = start + length
                            var first = -1
                            var existing = false
                            while (i < end) {
                                val c = ch[i]
                                if (c == '　') { existing = true; first = i; break }
                                if (!c.isWhitespace()) { first = i; break }
                                i++
                            }
                            if (first >= 0) {
                                if (!existing) {
                                    val em = if (para.hasDirect) para.direct else {
                                        val id = para.style
                                        id?.let {
                                            styles.styles[it] ?: styles.styles.entries
                                                .firstOrNull { entry -> entry.key.equals(it, true) }?.value
                                        } ?: styles.defaultIndent
                                    }
                                    body.append(indentSpaces(em))
                                }
                                para.emitted = true
                            }
                        }
                        body.append(ch, start, length)
                    }
                    override fun endElement(uri: String, local: String, q: String) {
                        when (local) {
                            "t" -> show = false
                            "pPr" -> if (pprDepth > 0) pprDepth--
                            "p", "tr" -> {
                                body.appendLine()
                                if (local == "p") paragraphs.removeLastOrNull()
                            }
                            "tc", "td" -> body.append('\t')
                        }
                    }
                })
            } else {
                val cssRules = mutableListOf<CompiledRule>()
                val styleText = StringBuilder()
                var inStyle = false
                var pendingSpace = false
                fun appendText(c: Char, block: EpubFrame?) {
                    if (c == '​' || c == '﻿') return
                    if (c == '　') {
                        if (block != null && !block.emitted) {
                            body.append(c)
                            block.emitted = true
                            pendingSpace = false
                            return
                        }
                        if (pendingSpace) {
                            val prev = body.lastOrNull()
                            if (prev != null && prev != '\n' && prev != ' ' && prev != '\t' &&
                                prev != '　' && !(cjkChar(prev) && cjkChar(c))) body.append(' ')
                            pendingSpace = false
                        }
                        body.append(c)
                        return
                    }
                    if (block != null && !block.emitted) {
                        body.append(indentSpaces(block.indent)).append(c)
                        block.emitted = true
                        pendingSpace = false
                        return
                    }
                    if (pendingSpace) {
                        val prev = body.lastOrNull()
                        if (prev != null && prev != '\n' && prev != ' ' && prev != '\t' &&
                            prev != '　' && !(cjkChar(prev) && cjkChar(c))) body.append(' ')
                        pendingSpace = false
                    }
                    body.append(c)
                }
                fun addRules(rules: List<CompiledRule>) {
                    if (rules.isEmpty()) return
                    cssRules += rules
                    cssRules.sortBy { it.specificity }
                }
                fun addCss(text: String) = addRules(compileCss(text))
                val stack = ArrayList<EpubFrame>()
                parse(path, object : DefaultHandler() {
                    override fun startElement(uri: String, local: String, q: String, attrs: Attributes) {
                        val tag = local.lowercase()
                        if (tag == "body") show = true
                        if (tag == "script" || tag == "style") hidden++
                        if (tag == "br") {
                            pendingSpace = false
                            body.appendLine()
                        }
                        if (tag == "link") {
                            val rel = saxAttr(attrs, "rel")?.lowercase().orEmpty()
                            val href = saxAttr(attrs, "href")
                            if ("stylesheet" in rel && href != null) {
                                val cssPath = resolveFrom(path, href)
                                if (cssPath != null) {
                                    val cached = cssCache[cssPath]
                                    if (cached != null) addRules(cached)
                                    else {
                                        val entry = zip.getEntry(cssPath)
                                        if (entry != null && entry.size >= 0 && entry.size <= budget) {
                                            budget -= entry.size
                                            val rules = compileCss(zip.getInputStream(entry)
                                                .bufferedReader().use { it.readText() })
                                            cssCache[cssPath] = rules
                                            addRules(rules)
                                        }
                                    }
                                }
                            }
                        }
                        if (tag == "style") {
                            inStyle = true
                            styleText.setLength(0)
                        }
                        val id = saxAttr(attrs, "id")
                        val classes = saxAttr(attrs, "class")?.split(Regex("\\s+"))
                            ?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
                        val frame = EpubFrame(tag, id, classes, tag in blockTags,
                            stack.lastOrNull()?.indent ?: 0.0)
                        if (cssRules.isNotEmpty()) {
                            val path = stack + frame
                            for (rule in cssRules) {
                                if (selectorMatches(rule.selector, path)) frame.indent = rule.indent
                            }
                        }
                        saxAttr(attrs, "style")?.let { style ->
                            parseDeclarations(style)["text-indent"]?.let { value ->
                                cssIndentEm(value)?.let { frame.indent = it }
                            }
                        }
                        stack.add(frame)
                    }
                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (inStyle) {
                            styleText.append(ch, start, length)
                            return
                        }
                        if (!show || hidden > 0) return
                        val block = stack.lastOrNull { it.block }
                        for (i in start until start + length) {
                            val c = ch[i]
                            when {
                                c == '　' -> appendText(c, block)
                                c.isWhitespace() || c == ' ' -> pendingSpace = true
                                else -> appendText(c, block)
                            }
                        }
                    }
                    override fun endElement(uri: String, local: String, q: String) {
                        val tag = local.lowercase()
                        if (tag == "style") {
                            inStyle = false
                            addCss(styleText.toString())
                        }
                        if (tag == "script" || tag == "style") hidden--
                        if (tag == "body") show = false
                        when (tag) {
                            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "tr" -> {
                                pendingSpace = false
                                body.appendLine()
                            }
                            "tc", "td" -> {
                                pendingSpace = false
                                body.append('\t')
                            }
                        }
                        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                    }
                })
            }
            body.appendLine()
        }
        if (type == "DOCX") chapter("word/document.xml") else {
            require(zip.getEntry("META-INF/encryption.xml") == null) { "暂不支持有加密标记的 EPUB" }
            var opf = ""
            parse("META-INF/container.xml", object : DefaultHandler() {
                override fun startElement(uri: String, local: String, q: String, attrs: Attributes) {
                    if (local == "rootfile" && opf.isEmpty()) opf = attrs.getValue("full-path")
                }
            })
            val ids = mutableMapOf<String, String>()
            val order = mutableListOf<String>()
            parse(opf, object : DefaultHandler() {
                override fun startElement(uri: String, local: String, q: String, attrs: Attributes) {
                    if (local == "item") ids[attrs.getValue("id")] = attrs.getValue("href")
                    if (local == "itemref") order += attrs.getValue("idref")
                }
            })
            require(order.size <= 2000) { "章节过多" }
            val base = URI(null, null, "/$opf", null)
            order.forEach { id ->
                val ref = base.resolve(ids.getValue(id).replace(" ", "%20"))
                require(ref.scheme == null && ref.authority == null)
                chapter(ref.path.removePrefix("/"))
            }
        }
        val plain = body.toString().trim { it == ' ' || it == '\t' || it == '\n' || it == '\r' }
        if (plain.isEmpty() && layoutDoc(file,type).images.isNotEmpty())
            listOf("本书为图片内容，请点击顶部「图文」阅读。")
        else if(type=="EPUB") compactEpubSections(sections(plain))
        else sections(plain)
    }
}

fun pdf(file: File): PdfRenderer {
    val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    return try { PdfRenderer(fd) } catch (e: Exception) { fd.close(); throw e }
}

fun render(file: File, index: Int, width: Int): Bitmap = pdf(file).use { doc ->
    doc.openPage(index).use { page ->
        val scale = minOf(width.coerceIn(1, 1440).toFloat() / page.width, minOf(2400f,width * 2f) / page.height)
        val bitmap = Bitmap.createBitmap((scale * page.width).toInt().coerceAtLeast(1),
            (scale * page.height).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bitmap
    }
}
