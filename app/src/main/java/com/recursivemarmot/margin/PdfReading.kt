package com.recursivemarmot.margin

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

object PdfReading {
    private val lock = Mutex()
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private fun folder(file: File) = File(file.parentFile, "reading-v1-" + file.name)
    fun hasPage(file:File,index:Int)=File(folder(file),"$index.gz").isFile
    suspend fun clear(file: File) = lock.withLock { folder(file).deleteRecursively() }

    suspend fun page(file: File, index: Int): List<Glyph> = withContext(Dispatchers.IO) {
        lock.withLock {
            val cache = File(folder(file), "$index.gz")
            if (cache.exists()) try {
                return@withLock DataInputStream(GZIPInputStream(cache.inputStream().buffered())).use { input ->
                    List(input.readInt()) {
                        Glyph(input.readUTF(), input.readFloat(), input.readFloat(), input.readFloat(), input.readFloat())
                    }
                }
            } catch (_: IOException) { cache.delete() }
            ensureActive()
            val native = try { extract(file,index) } catch (_: Exception) { emptyList() }
            val glyphs = if (usable(native)) native else scan(file,index).ifEmpty { native }
            ensureActive()
            if (glyphs.isNotEmpty() && file.exists()) try {
                cache.parentFile!!.mkdirs()
                val tmp = File(cache.path + ".part")
                try {
                    DataOutputStream(GZIPOutputStream(tmp.outputStream().buffered())).use { out ->
                        out.writeInt(glyphs.size)
                        for (g in glyphs) {
                            out.writeUTF(g.text)
                            out.writeFloat(g.x); out.writeFloat(g.y)
                            out.writeFloat(g.w); out.writeFloat(g.h)
                        }
                    }
                    tmp.renameTo(cache)
                } finally { tmp.delete() }
            } catch (_: IOException) { /* Low storage should not block reading. */ }
            glyphs
        }
    }

    private fun scan(file: File, index: Int): List<Glyph> {
        val bitmap = render(file,index,1440)
        try {
            val result = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap,0)))
            val glyphs = mutableListOf<Glyph>()
            for (block in result.textBlocks) for (line in block.lines) {
                var previous = ""
                for (element in line.elements) {
                    val b = element.boundingBox ?: continue
                    val text = element.text
                    if (text.isBlank() || b.width() <= 0 || b.height() <= 0) continue
                    if (previous.lastOrNull()?.isLetterOrDigit() == true &&
                        previous.last() < '\u0100' && text.first() < '\u0100' && text.first().isLetterOrDigit())
                        glyphs += Glyph(" ",0f,0f,0f,0f)
                    val count = text.codePointCount(0,text.length)
                    val width = b.width().toFloat()/bitmap.width/count
                    var start = 0
                    repeat(count) { j ->
                        val end = text.offsetByCodePoints(start,1)
                        glyphs += Glyph(text.substring(start,end),b.left.toFloat()/bitmap.width+j*width,
                            b.top.toFloat()/bitmap.height,width,b.height().toFloat()/bitmap.height)
                        start = end
                    }
                    previous = text
                }
                glyphs += Glyph("\n",0f,0f,0f,0f)
            }
            return glyphs
        } finally { bitmap.recycle() }
    }
}

internal fun usable(glyphs: List<Glyph>): Boolean {
    val text = glyphs.joinToString("") { it.text }.filterNot { it.isWhitespace() }
    return text.any { it.isLetterOrDigit() } && text.count { it == '\uFFFD' || it.category == CharCategory.PRIVATE_USE } * 5 < text.length
}

private val chapterPattern = Regex(
    """^(?:第[零〇一二三四五六七八九十百千万两\d]+[章节篇部卷回编]|(?:chapter|part|book|section)\s+(?:\d+|[ivxlcdm]+|one|two|three|four|five|six|seven|eight|nine|ten)\b|(?:序言|前言|引言|后记|附录|目录|结语|导言|致谢|绪论|preface|introduction|epilogue)(?:$|[\s：:])|[一二三四五六七八九十]+、)""",
    RegexOption.IGNORE_CASE
)

internal fun headingLine(text: String) = text.length <= 90 &&
    chapterPattern.containsMatchIn(text.trim()) && text.lastOrNull() !in listOf('。','；',',')

private data class SourceLine(val text:String, val first:Glyph, val right:Float, val blankBefore:Boolean)

internal fun reflow(glyphs: List<Glyph>): String {
    val rows = mutableListOf<SourceLine>()
    val row = mutableListOf<Glyph>()
    var blank = false
    fun flush() {
        val text = row.joinToString("") { it.text }.trim()
        if (text.isNotEmpty()) {
            val visible = row.filter { it.w > 0 && it.text.isNotBlank() }
            rows += SourceLine(text,visible.firstOrNull() ?: row.first(),
                visible.maxOfOrNull { it.x+it.w } ?: 0f,blank)
        }
        blank = text.isEmpty()
        row.clear()
    }
    for (g in glyphs) {
        if (g.text == "\n" || g.text == "\r\n") flush() else row += g
    }
    if (row.isNotEmpty()) flush()
    if (rows.isEmpty()) return ""
    val left = rows.minOf { it.first.x }
    val right = rows.maxOf { it.right }
    val steps = rows.zipWithNext { a,b -> b.first.y-a.first.y }.filter { it > 0f }.sorted()
    val step = steps.getOrNull((steps.size-1).coerceAtLeast(0)/2) ?: 0f
    val typical = rows.map { it.first.h }.sorted()[rows.size/2]
    fun title(r: SourceLine) = headingLine(r.text) ||
        (r.text.length <= 60 && typical > 0 && r.first.h > typical*1.24f)
    return buildString {
        for ((i,r) in rows.withIndex()) {
            if (i > 0) {
                val prev = rows[i-1]
                val hasLayout = step > 0 && right-left > .15f
                val indented = r.first.x-left > .018f && r.first.x-prev.first.x > .014f
                val separated = r.first.y-prev.first.y > minOf(step*1.4f,typical.coerceAtLeast(.01f)*1.95f)
                val short = right-prev.right > (right-left)*.16f && prev.right>.53f
                val footnote = r.first.y>.62f && r.first.h<typical*.86f &&
                    (r.text.first().isDigit() || r.text.first() in "*①②③④⑤⑥⑦⑧⑨")
                when {
                    footnote || r.blankBefore || (r.first.y<prev.first.y-.08f) || title(prev) || title(r) || r.text.all { it.isDigit() } ||
                        (hasLayout && (indented || separated || short)) ||
                        (!hasLayout && (prev.text.length < 12 || prev.text.last() in "。！？：.!?”」")) ->
                        append("\n\n")
                    prev.text.last() == '-' && r.text.first() in 'a'..'z' -> deleteCharAt(length-1)
                    prev.text.last() in "。！？" && r.first.x>left+.01f -> append("\n\n")
                    prev.text.last() < '\u0100'  && r.text.first() < '\u0100' -> append(' ')
                }
            }
            append(r.text)
        }
    }
}

internal fun wordAt(chars: List<Glyph>, first: Int, last: Int): List<Glyph> {
    var left = minOf(first,last)
    var right = maxOf(first,last)
    fun latin(i: Int) = chars.getOrNull(i)?.text?.let { s ->
        s.isNotEmpty() && s.all { it < '\u0100' && it.isLetterOrDigit() }
    } == true
    if (first == last && latin(first)) {
        while (latin(left-1)) left--
        while (latin(right+1)) right++
    }
    return chars.subList(left,right+1).toList()
}
