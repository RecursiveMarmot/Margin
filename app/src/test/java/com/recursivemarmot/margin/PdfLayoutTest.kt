package com.recursivemarmot.margin
import org.junit.Test
import org.junit.Assert.*

class PdfLayoutTest {
    private fun row(text:String,y:Float)=RowText(listOf(Glyph(text,.1f,y,.5f,.02f)))
    @Test fun removeRepeatedEdgesOnly() {
        val page=listOf(row("One title",.03f),row("Chapter 2",.06f),row("One title",.31f),row("12",.93f))
        val headers=recurring(listOf(page,page))
        assertEquals(listOf("Chapter 2","One title"),cleanRows(page,headers).map{it.text})
    }
    @Test fun numericColumnsAreFigures() {
        fun line(a:String,b:String,y:Float)=RowText(listOf(Glyph(a,.1f,y,.11f,.02f),Glyph(b,.5f,y,.15f,.02f)))
        val data=listOf(row("Chapter 1",.15f),line("Year","Revenue",.40f),line("2025","1,234.56",.45f),row("Notes",.78f))
        val result=assembleRows(data,tableBands(data))
        assertEquals("Chapter 1\n\n\uFFFC\n\nNotes",result.text)
        assertEquals(3,contentPieces(result.text).size)
        assertTrue(assembleRows(data,emptyList()).text.contains("1,234.56"))
    }
    @Test fun figureOffsetsSurvive() {
        val raw="甲\n\n\uFFFC\n\n乙"
        val pieces=contentPieces(raw)
        assertEquals(listOf("甲","\uFFFC","乙"),pieces.map { raw.substring(it.start,it.end) })
    }

    @Test fun columnsNeedEnoughProse() {
        val lines=(1..4).map { RowText(listOf(Glyph("First column $it",.1f,.1f*it,.34f,.02f),
            Glyph("Second column $it",.56f,.1f*it,.32f,.02f))) }
        val ordered=readingOrder(lines)
        assertEquals(8,ordered.size)
        assertEquals("Second column 1",ordered[4].text)
        assertEquals(2,readingOrder(lines.take(2)).size)
    }
}
