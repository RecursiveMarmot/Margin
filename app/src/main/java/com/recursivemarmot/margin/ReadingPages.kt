package com.recursivemarmot.margin

import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp

internal fun styledReading(text:String, size:Int): AnnotatedString = buildAnnotatedString {
    append(text)
    var pos = 0
    for (line in text.split('\n')) {
        if (headingLine(line)) addStyle(SpanStyle(fontWeight = FontWeight.Bold,
            fontSize = (size*1.18).sp), pos, pos+line.length)
        pos += line.length+1
    }
}

// All offsets refer to the reflowed text of one original PDF page.
internal data class Sheet(val start:Int, val end:Int, val illustration:Int?=null)

internal fun splitLines(text:String, starts:List<Int>, tops:List<Float>, bottoms:List<Float>,
                        height:Int): List<Sheet> {
    val result = mutableListOf<Sheet>()
    val ends = starts.drop(1)+text.length
    val lines = starts.indices.map { text.substring(starts[it],ends[it]).trim() }
    var i = 0
    while (i < starts.size) {
        if (lines[i].isEmpty()) { i++; continue }
        var next = i+1
        while (next < starts.size && bottoms[next]-tops[i] <= height) next++
        var last = next-1
        while (last > i && lines[last].isEmpty()) last--
        if (next < starts.size && last > i && headingLine(lines[last])) {
            next = last
            last--
            while (last > i && lines[last].isEmpty()) last--
        }
        var end = ends[last]
        while (end > starts[last] && text[end-1] == '\n') end--
        result += Sheet(starts[i],end)
        i = next
    }
    return result
}

internal fun measureSheets(measurer: TextMeasurer, text: AnnotatedString, style: TextStyle,
                           width:Int, height:Int):List<Sheet> {
    val layout = measurer.measure(text,style, constraints = Constraints(maxWidth=width.coerceAtLeast(1)))
    val count = layout.lineCount
    return splitLines(text.text,List(count) { layout.getLineStart(it) },
        List(count) { layout.getLineTop(it) }, List(count) { layout.getLineBottom(it) },height)
        .ifEmpty { listOf(Sheet(0,text.length)) }
}

internal fun contentPieces(text:String):List<Sheet> {
    val result=mutableListOf<Sheet>()
    var start=0
    fun add(end:Int) {
        var last=end
        while(start<last && text[start]=='\n') start++
        while(last>start && text[last-1]=='\n') last--
        if(start<last) result+=Sheet(start,last)
    }
    text.forEachIndexed { i,c ->
        if(c=='\uFFFC') {
            add(i)
            result+=Sheet(i,i+1)
            start=i+1
        }
    }
    add(text.length)
    return result.ifEmpty { listOf(Sheet(0,text.length)) }
}
