package com.recursivemarmot.margin
import org.junit.Test
import org.junit.Assert.*
class OutlineTest {
    @Test fun missingLevels() {
        val stack=HeadingStack()
        assertEquals(listOf(0,0,1,2,1,0,1,2,0),listOf("前言","第一篇","第一章","第一节","第二章","第二篇","第三章","一、概念","附录").map(stack::level))
    }
    @Test fun english() {
        val stack=HeadingStack()
        assertEquals(listOf(0,1,0,1,2),listOf("Chapter I","Section 1","Part II","Chapter II","Section 3").map(stack::level))
    }
    @Test fun nesting() {
        val rows=listOf(0,1,2,3,2,1,0).map {Chapter("标题",0,it)}
        assertEquals(listOf(0,6),visibleRows(rows,setOf(0,1)))
        assertEquals(listOf(0,1,5,6),visibleRows(rows,setOf(1)))
        assertEquals(rows.indices.toList(),visibleRows(rows,emptySet()))
    }
    @Test fun loadedPages() {
        val rows=chaptersFromPages(listOf("第一章 起点\n正文","","第二章 继续"))
        assertEquals(listOf("第一章 起点","第二章 继续"),rows.map { it.title })
        assertEquals(listOf(0,2),rows.map { it.page })
    }
    @Test fun damagedBookmark() {
        val title="第二篇 股票选择的原则"
        val raw=title.toByteArray(Charsets.UTF_16).filterNot { it.toInt()==9 }.toByteArray()
        assertEquals(title,repairTitle(raw,"第二篇 股票选择的原则\n第八章"))
        assertNull(repairTitle(raw,"其他标题"))
    }
    @Test fun multipleLostBytes() {
        val title="第三篇 作为公司所有者的投资者"
        val raw=title.toByteArray(Charsets.UTF_16).filterNot { it.toInt()==9 }.toByteArray()
        assertEquals(title,repairTitle(raw,title))
    }
}
