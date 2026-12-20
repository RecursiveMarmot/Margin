package com.recursivemarmot.margin

import org.junit.Assert.*
import org.junit.Test

class ReadingSourcesTest {
    private val a=Passage("A","第一本",3,"安全边际保留了判断空间")
    private val b=Passage("B","第二本",8,"投资者需要安全边际。")
    private val rows=listOf(a,b)

    @Test fun tokens() {
        assertEquals(listOf("安全","全边","边际","value","42"),termsOf("安全边际 Value 42"))
        assertEquals(listOf("or"),termsOf("\" OR * -"))
    }
    @Test fun quoteVerification() {
        val raw="""{"claims":[{"id":2,"quote":"安全边际","answer":"可验证"},
            {"id":1,"quote":"错误引用","answer":"拒绝"},{"id":9,"quote":"投资者","answer":"未知编号"}]}"""
        val result=parseAnswer(Task.ASK,raw,rows)
        assertEquals("[1] 可验证",result.body)
        assertEquals(b.copy(text="安全边际"),result.sources.single())
    }
    @Test fun insufficientEvidence() {
        assertTrue(parseAnswer(Task.ASK,"""{"claims":[]}""",rows).sources.isEmpty())
    }
    @Test fun savedReferences() {
        assertEquals(listOf(a.copy(text=""),b.copy(text="")),decodeRefs(encodeRefs(rows+a)))
        assertTrue(decodeRefs("").isEmpty())
    }
    @Test fun translateAmounts() {
        assertTrue(numberWarning("Profit -12%","利润 12%"))
        assertTrue(numberWarning("10%","10"))
        assertFalse(numberWarning("10%","百分比 10％"))
    }
    @Test fun summaryBatchesHaveNoGaps() {
        val long=a.copy(text="甲".repeat(12400))
        val groups=summaryBatches(listOf(long,b))
        assertTrue(groups.all { it.sumOf { r->r.text.length }<=6000 })
        assertEquals(long.text+b.text,groups.flatten().joinToString("") { it.text })
        assertEquals(3,groups.size)
    }
    @Test fun promptUsesOnlySelectedText() {
        val prompt=promptFor(Task.TRANSLATE,"",listOf(a))
        assertTrue(prompt.contains(a.text))
        assertFalse(prompt.contains(b.text))
        assertFalse(prompt.contains(a.title))
    }
}
