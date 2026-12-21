package com.recursivemarmot.margin

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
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
    }.removePrefix("\uFEFF").trim()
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
        fun parse(path: String, handler: DefaultHandler) {
            val entry = zip.getEntry(path) ?: error("缺少章节或文档结构")
            budget -= entry.size
            require(entry.size >= 0 && budget >= 0) { "解压后正文超出 12 MB 上限" }
            val xml = zip.getInputStream(entry).bufferedReader().use { it.readText() }
            require(!xml.contains("<!ENTITY", true)) { "不支持自定义 XML 实体" }
            val reader = factory.newSAXParser().xmlReader
            reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }
            reader.contentHandler = handler
            reader.parse(InputSource(StringReader(xml)))
        }
        fun chapter(path: String) {
            var show = false
            var hidden = 0
            parse(path, object : DefaultHandler() {
                override fun startElement(uri: String, local: String, q: String, attrs: Attributes) {
                    if (local == (if (type == "DOCX") "t" else "body")) show = true
                    if (local == "script" || local == "style") hidden++
                    if (local == "br") body.appendLine()
                    if (local == "tab") body.append('\t')
                }
                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (show && hidden == 0) body.append(ch, start, length)
                }
                override fun endElement(uri: String, local: String, q: String) {
                    if (local == "style" || local == "script") hidden--
                    if (local == (if (type == "DOCX") "t" else "body")) show = false
                    when (local) {
                        "p","div","h1","h2","h3","h4","li","tr" -> body.appendLine()
                        "tc","td" -> body.append('\t')
                    }
                }
            })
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
        val plain = body.toString().trim()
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
