package com.recursivemarmot.margin

import org.junit.Assert.*
import org.junit.Test

class PaginationTest {
    @Test fun wholeLines() {
        val text = "甲乙丙丁戊己庚辛"
        fun pages(h:Int) = splitLines(text,listOf(0,2,4,6),listOf(0f,10f,20f,30f),listOf(10f,20f,30f,40f),h)
        assertEquals(listOf(Sheet(0,4),Sheet(4,8)),pages(20))
        assertEquals(4,pages(19).size)
        for (h in 1..45) assertEquals(text,pages(h).joinToString("") { text.substring(it.start,it.end) })
    }
    @Test fun keepChapterWithBody() {
        val text = "上段\n\n第二章\n\n下一段"
        val pages = splitLines(text,listOf(0,3,4,8,9),listOf(0f,10f,20f,30f,40f),
            listOf(10f,20f,30f,40f,50f),30)
        assertEquals(listOf("上段","第二章\n\n下一段"),pages.map { text.substring(it.start,it.end) })
        assertTrue(headingLine("Chapter IV   The Market"))
        assertTrue(headingLine("第十二章 风险与回报"))
    }
    @Test fun paragraphLayout() {
        val lines = mutableListOf<Glyph>()
        fun row(s:String,x:Float,y:Float) {
            lines += Glyph(s,x,y,.95f-x,.03f)
            lines += Glyph("\n",0f,0f,0f,0f)
        }
        row("上一行",.1f,.1f)
        row("接续行",.1f,.15f)
        row("缩进段",.16f,.2f)
        row("段后留白",.1f,.31f)
        assertEquals("上一行接续行\n\n缩进段\n\n段后留白",reflow(lines))
    }
    @Test fun preserveBlank() {
        val text = "An unfinished sentence\n\nnext paragraph"
        assertEquals(text,reflow(text.map { Glyph(it.toString(),0f,0f,1f,1f) }))
    }
}
