package com.recursivemarmot.margin

import androidx.compose.ui.text.*
import androidx.compose.ui.unit.Constraints

// Keep the legacy section numbers even for previously imported books. Whitespace
// can span a section boundary (pretty-printed XML, nested divs, empty p and br).
internal fun compactEpubSections(parts:List<String>):List<String> {
    var pending='\u0000'
    var hasText=false
    return parts.map { part ->
        buildString {
            for(c in part) {
                when {
                    c=='\n' || c=='\r' -> pending='\n'
                    c=='\u200b' || c=='\ufeff' -> Unit
                    // Full-width spaces carry intentional paragraph indentation.
                    c=='\u3000' -> {
                        if(hasText && pending!='\u0000') append(pending)
                        pending='\u0000'
                        append(c)
                        hasText=true
                    }
                    c.isWhitespace() -> if(pending!='\n') pending=' '
                    else -> {
                        if(hasText && pending!='\u0000') append(pending)
                        pending='\u0000'
                        append(c)
                        hasText=true
                    }
                }
            }
        }
    }
}

internal data class EpubPosition(val section:Int,val offset:Int)

// The viewport can span multiple source sections. Only measure text near the
// current anchor; pagination cost should not depend on the length of the book.
internal class EpubText(val parts:List<String>) {
    private val starts=IntArray(parts.size+1).also { a ->
        for(i in parts.indices) a[i+1]=a[i]+parts[i].length
    }
    val length get()=starts.last()

    init { require(parts.isNotEmpty()) }

    fun absolute(section:Int,offset:Int):Int {
        val index=section.coerceIn(parts.indices)
        return (starts[index]+offset.coerceIn(0,parts[index].length)).coerceAtMost((length-1).coerceAtLeast(0))
    }

    fun position(index:Int):EpubPosition {
        val target=index.coerceIn(0,length)
        var lo=0
        var hi=parts.size
        while(lo+1<hi) {
            val mid=(lo+hi)/2
            if(starts[mid]<=target) lo=mid else hi=mid
        }
        return EpubPosition(lo,target-starts[lo])
    }

    fun slice(start:Int,end:Int):String=buildString {
        if(start>=end) return@buildString
        val first=position(start)
        val last=position(end-1)
        for(i in first.section..last.section) {
            append(parts[i],if(i==first.section) first.offset else 0,
                if(i==last.section) last.offset+1 else parts[i].length)
        }
    }

    fun highlighted(start:Int,end:Int,notes:List<Note>)=buildAnnotatedString {
        append(slice(start,end).trimEnd())
        val last=position(end).section
        for(note in notes) {
            if(note.page !in 0..last || note.page>=parts.size || note.quote.isEmpty()) continue
            val quote=compactEpubSections(listOf(note.quote)).single()
            if(quote.isBlank() || starts[note.page+1]+quote.length<start) continue
            val origin=starts[note.page]
            val index=markIndex(slice(origin,minOf(this@EpubText.length,starts[note.page+1]+quote.length)),quote,note.startOffset)
            if(index<0) continue
            val left=origin+index-start
            val right=minOf(this.length,left+quote.length)
            if(right>maxOf(0,left)) addStyle(markerStyle(note.marker),maxOf(0,left),right)
        }
    }
}

internal class EpubPagination(private val text:EpubText,private val measurer:TextMeasurer,
                             private val style:TextStyle,width:Int,private val height:Int) {
    private val bounds=Constraints(maxWidth=width.coerceAtLeast(1))
    private val previous=mutableMapOf<Int,Int>()
    private val next=mutableMapOf<Int,Int>()

    private fun measure(start:Int,end:Int)=measurer.measure(
        AnnotatedString(text.slice(start,end)),style,constraints=bounds)

    private fun record(start:Int,end:Int):Int {
        next[start]=end
        previous[end]=start
        return end
    }

    fun startAt(section:Int,offset:Int):Int {
        val index=text.absolute(section,offset)
        return if(index+1<text.length && text.slice(index,index+1).isBlank()) index+1 else index
    }

    fun turn(section:Int,offset:Int,delta:Int):EpubPosition? {
        if(text.length==0 || delta==0) return null
        val start=startAt(section,offset)
        val target=if(delta>0) end(start) else before(start)
        return if(target in 0 until text.length && target!=start) text.position(target) else null
    }

    fun end(start:Int):Int {
        next[start]?.let { return it }
        val limit=minOf(text.length,start+4096)
        val layout=measure(start,limit)
        var lines=1
        while(lines<layout.lineCount && layout.getLineBottom(lines)<=height) lines++
        var end=if(lines<layout.lineCount) start+layout.getLineStart(lines) else limit
        if(end<text.length && end>start && text.slice(end-1,end)[0].isHighSurrogate()) end--
        while(end<text.length && text.slice(end,end+1)[0].isWhitespace()) end++
        return record(start,end)
    }

    fun before(start:Int):Int {
        previous[start]?.let { return it }
        if(start==0) return 0
        val base=(start-4096).coerceAtLeast(0)
        val window=text.slice(base,start).trimEnd()
        if(window.isEmpty()) return 0
        val layout=measure(base,base+window.length)
        var line=layout.lineCount-1
        val bottom=layout.getLineBottom(line)
        while(line>0 && bottom-layout.getLineTop(line-1)<=height) line--
        var result=base+layout.getLineStart(line)
        if(result>0 && text.slice(result,result+1)[0].isLowSurrogate()) result++
        // A suffix can rewrap when laid out independently (e.g. English words).
        while(line<layout.lineCount-1 && measure(result,base+window.length).size.height>height)
            result=base+layout.getLineStart(++line)
        record(result,start)
        return result
    }
}
