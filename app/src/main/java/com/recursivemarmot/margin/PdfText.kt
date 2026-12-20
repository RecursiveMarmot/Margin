package com.recursivemarmot.margin

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import java.io.File
import java.io.StringWriter
import kotlin.math.*

data class Glyph(val text:String, val x:Float, val y:Float, val w:Float, val h:Float) {
    fun box() = listOf(x,y,w,h).joinToString(",")
}

fun extract(file:File, index:Int):List<Glyph> {
    val memory = MemoryUsageSetting.setupMixed(16L shl 20, 256L shl 20).setTempDir(file.parentFile)
    return PDDocument.load(file,memory).use { doc ->
        val page = doc.getPage(index)
        val crop = page.cropBox
        val sideways = page.rotation % 180 != 0
        val width = if (sideways) crop.height else crop.width
        val height = if (sideways) crop.width else crop.height
        val out = mutableListOf<Glyph>()
        val stripper = object: PDFTextStripper() {
            override fun writeString(text:String, positions:MutableList<TextPosition>) {
                for (p in positions) {
                    val h = max(p.height * 1.3f, p.fontSizeInPt * .75f)
                    val w = max(p.width, p.widthDirAdj)
                    if (out.size < 50000 && w > 0)
                        out += Glyph(p.unicode.orEmpty(), p.x/width, (p.y-h)/height, w/width, h*1.18f/height)
                }
            }
            override fun writeWordSeparator() { out += Glyph(" ",0f,0f,0f,0f) }
            override fun writeLineSeparator() { out += Glyph("\n",0f,0f,0f,0f) }
        }
        stripper.startPage = index+1
        stripper.endPage = index+1
        stripper.sortByPosition = true
        stripper.writeText(doc,StringWriter())
        out
    }
}

fun nearest(chars:List<Glyph>, x:Float,y:Float) = chars.indices.minByOrNull {
    val g = chars[it]
    if (g.w == 0f) Float.MAX_VALUE else {
        val dx = max(0f,abs(x-g.x-g.w/2)-g.w/2)
        val dy = max(0f,abs(y-g.y-g.h/2)-g.h/2)
        dx*dx + dy*dy*3
    }
} ?: 0

fun boxes(encoded:String) = encoded.split(';').mapNotNull { row ->
    val parts = row.split(',').mapNotNull { it.toFloatOrNull() }
    if (parts.size == 4) Glyph("",parts[0],parts[1],parts[2],parts[3]) else null
}
