package com.recursivemarmot.margin

import android.graphics.Bitmap
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit


internal data class Graphic(val top:Float,val bottom:Float,val ratio:Float=1.5f)
internal data class Rebuilt(val text:String,val figures:Map<Int,Graphic> = emptyMap())
internal data class RowText(val glyphs:List<Glyph>) {
    val text=glyphs.joinToString("") {it.text}.trim()
    val cells=glyphs.filter {it.w>0 && it.text.isNotBlank()}
    val top=cells.minOfOrNull {it.y} ?: 0f
    val bottom=cells.maxOfOrNull {it.y+it.h} ?: 0f
    val mid=(top+bottom)/2
    val gap=cells.zipWithNext { a,b -> b.x-a.x-a.w }.maxOrNull() ?: 0f
}

private val newline=Glyph("\n",0f,0f,0f,0f)
internal fun linesOf(items:List<Glyph>):List<RowText> {
    val rows=mutableListOf<RowText>()
    var line=mutableListOf<Glyph>()
    fun flush() {
        if(line.any {it.w>0 && it.text.isNotBlank()}) rows+=RowText(line)
        line=mutableListOf()
    }
    for(g in items) if(g.text=="\n") flush() else line+=g
    flush()
    return rows
}

private val printedPage=Regex("""(?i)^[—–\-\s]*(?:(?:page|第)\s*)?\d{1,5}(?:\s*页)?[—–\-\s]*$""")
private fun edge(row:RowText) = row.mid<.095f || row.mid>.905f
private fun signature(row:RowText)=row.text.lowercase().replace(Regex("""[\s\d]+"""),"")
internal fun recurring(rows:List<List<RowText>>):Set<String> =
    rows.flatMap { page->page.filter { edge(it) && !headingLine(it.text) }.map(::signature).distinct() }
        .groupingBy {it}.eachCount().filter {it.key.length in 3..65 && it.value>=2}.keys

internal fun cleanRows(rows:List<RowText>, repeated:Set<String>):List<RowText> =
    rows.filterNot { edge(it) && (printedPage.matches(it.text) ||
        !headingLine(it.text) && signature(it) in repeated) }

// Detect ink outside text bands at thumbnail resolution. Never replace numeric text with OCR estimates.
internal fun rasterBands(bitmap:Bitmap, rows:List<RowText>):List<Graphic> {
    val h=bitmap.height
    val w=bitmap.width
    val pixels=IntArray(w)
    val blocked=BooleanArray(h)
    for(r in rows) for(y in ((r.top*h).toInt()-2).coerceAtLeast(0)..((r.bottom*h).toInt()+2).coerceAtMost(h-1)) blocked[y]=true
    val bands=mutableListOf<Graphic>()
    var start=-1
    var end=-1
    for(y in 0..h) {
        var active=false
        if(y<h && !blocked[y]) {
            bitmap.getPixels(pixels,0,w,0,y,w,1)
            active=pixels.count { (it and 255)<212 || ((it shr 8) and 255)<212 || ((it shr 16) and 255)<212 }>w/12
        }
        if(active) {
            if(start<0) start=y
            end=y
        } else if(start>=0 && (y==h || y-end>4)) {
            if(end-start>h*.054f && end-start<h*.88f) bands+=Graphic(start.toFloat()/h,end.toFloat()/h)
            start=-1
        }
    }
    return bands
}

// Require a consistent centre gutter and substantial prose on both sides.
// Numeric columns stay intact for figure rendering.
internal fun readingOrder(rows:List<RowText>):List<RowText> {
    fun split(r:RowText):Pair<RowText,RowText>? {
        if (r.cells.any { it.x<.515f && it.x+it.w>.485f }) return null
        val left=r.cells.filter { it.x<.5f }
        val right=r.cells.filter { it.x>=.5f }
        if(left.joinToString(""){it.text}.count(Char::isLetter)<10 ||
            right.joinToString(""){it.text}.count(Char::isLetter)<10) return null
        val pos=r.glyphs.indexOf(right.first())
        if(pos<=0) return null
        return RowText(r.glyphs.take(pos)) to RowText(r.glyphs.drop(pos))
    }
    val result=mutableListOf<RowText>()
    var i=0
    while(i<rows.size) {
        val pair=split(rows[i])
        if(pair==null) {result+=rows[i++];continue}
        val start=i
        val columns=mutableListOf(pair)
        i++
        while(i<rows.size) {
            val next=split(rows[i]) ?: break
            columns+=next
            i++
        }
        if(columns.size<4) result+=rows.subList(start,i)
        else {
            result+=columns.map {it.first}
            result+=columns.map {it.second}
        }
    }
    return result
}

internal fun tableBands(lines:List<RowText>):List<Graphic> {
    val bands=mutableListOf<Graphic>()
    val candidates=lines.filter { it.gap>.075f && it.text.length<100 }
    for((a,b) in candidates.zipWithNext()) {
        if(b.mid-a.mid in .007f..0.09f && (a.text+b.text).any(Char::isDigit))
            bands+=Graphic(a.top-.031f,b.bottom+.032f)
    }
    return bands
}

private fun joinBands(bands:List<Graphic>):List<Graphic> {
    val out=mutableListOf<Graphic>()
    for(b in bands.sortedBy { it.top }) {
        val prev=out.lastOrNull()
        if(prev!=null && b.top<=prev.bottom+.015f) out[out.lastIndex]=Graphic(prev.top,maxOf(prev.bottom,b.bottom))
        else out+=b
    }
    return out
}

internal fun assembleRows(lines:List<RowText>,bands:List<Graphic>):Rebuilt {
    val text=StringBuilder()
    val figures=mutableMapOf<Int,Graphic>()
    val rows=lines.toMutableList()
    fun emit(sub:List<RowText>) {
        if(sub.isEmpty()) return
        if(text.isNotEmpty()) text.append("\n\n")
        text.append(reflow(sub.flatMap {it.glyphs+newline}))
    }
    for(band in joinBands(bands)) {
        emit(rows.filter {it.mid<band.top})
        rows.removeAll {it.mid<band.top}
        val inside=rows.filter {it.mid<=band.bottom}
        // Keep paragraphs when uncertain, e.g. a graph with a long caption.
        val retain=inside.filter {it.gap<.05f && it.text.length>38}
        rows.removeAll {it.mid<=band.bottom}
        if(text.isNotEmpty()) text.append("\n\n")
        figures[text.length]=Graphic((band.top-.006f).coerceIn(0f,1f),(band.bottom+.006f).coerceIn(0f,1f))
        text.append('\uFFFC')
        emit(retain)
    }
    emit(rows)
    return Rebuilt(text.toString(),figures)
}

internal suspend fun pageEdges(file:File,total:Int):Set<String> = withContext(Dispatchers.IO) {
    val pages=listOf(0,1,2,total/2,total-2).distinct().filter {it in 0 until total}
    recurring(pages.map {
        ensureActive()
        try { linesOf(extract(file,it)).filter(::edge) } catch (_:Exception) { emptyList() }
    })
}

internal suspend fun rebuild(file:File,page:Int,repeated:Set<String>,plain:Boolean):Rebuilt =
    withContext(Dispatchers.IO) {
        val rows=linesOf(PdfReading.page(file,page))
        val clean=readingOrder(cleanRows(rows,repeated))
        if(plain) return@withContext assembleRows(clean,emptyList())
        var ratio=1.5f
        val graphics=rendering.withPermit {
            val thumbnail=render(file,page,360)
            try { ratio=thumbnail.height.toFloat()/thumbnail.width; rasterBands(thumbnail,rows) } finally { thumbnail.recycle() }
        }
        if(clean.isEmpty() && graphics.isEmpty()) Rebuilt("\uFFFC",mapOf(0 to Graphic(0f,1f)))
        else assembleRows(clean,graphics+tableBands(clean)).let { result ->
            result.copy(figures=result.figures.mapValues {it.value.copy(ratio=ratio)})
        }
    }



internal suspend fun chapters(file:File,book:Book,publish:(List<Chapter>)->Unit) = withContext(Dispatchers.IO) {
    if(book.type=="PDF") {
        val outline=try { embeddedOutline(file) }
            catch(e:kotlinx.coroutines.CancellationException) { throw e }
            catch(_:Exception) { emptyList() }
        if(outline.isNotEmpty()) {
            publish(outline)
            return@withContext
        }
    }
    val stack=HeadingStack()
    val found=mutableListOf<Chapter>()
    visitPages(file,book,0 until book.total) { i,raw ->
        val text=if(raw.isBlank() && book.type=="PDF" && PdfReading.hasPage(file,i))
            PdfReading.page(file,i).joinToString("") {it.text} else raw
        text.lineSequence().map {it.trim()}.filter(::headingLine).take(3).forEach { title ->
            if(found.lastOrNull()?.title!=title) found+=Chapter(title,i,stack.level(title))
        }
        if(i%12==0) publish(found.toList())
    }
    publish(found.toList())
}
