package com.recursivemarmot.margin
import org.junit.Test
import org.junit.Assert.*
class AiQualityTest {
    private val a=Passage("b","t",1,"订单回款延迟。")
    private val b=a.copy(page=2,text="优先偿还 30 万元。")
    @Test fun uniqueQuote() {
        assertEquals(b,resolveQuote(listOf(a,b),1,"优先偿还30万元。"))
        assertNull(resolveQuote(listOf(a,b,b),1,"优先偿还30万元。"))
        assertNull(resolveQuote(listOf(a,b),1,"伪造的引用"))
    }
    @Test fun direction(){
        assertEquals(Translation.WORD,translationKind("risk"))
        assertEquals(Translation.TERM,translationKind("margin of safety"))
        assertEquals(Translation.SENTENCE,translationKind("收入增长 8%，但净利润下降 3%。"))
        assertFalse(validTranslation("收入增长 8%，但净利润下降 3%。","收入(income)"))
        assertTrue(validTranslation("Revenue grew by 8%.","营收增长8%。"))
    }
    @Test fun preference(){
        val zh=Hit("聪明的投资者","中文译本","a")
        val en=Hit("The Intelligent Investor","英文","b")
        assertEquals(en,rankHits(listOf(zh,en),listOf(zh.title,en.title),Plan(zh.title,language="en",original=true),listOf("a")).first())
    }
    @Test fun retryOnce()=kotlinx.coroutines.runBlocking {
        var n=0
        assertEquals(2,retryModel { require(++n>1);n })
        assertEquals(2,n)
    }
    @Test fun streaming(){
        assertEquals("现金",partialText("""{"claims":[{"answer":"现金"""))
    }
    @Test fun combined(){
        val first=Answer("[1] 原因",listOf(a))
        val next=Answer("[1] 偿债",listOf(b))
        assertEquals(Answer("[1] 原因\n\n[2] 偿债",listOf(a,b)),mergeSummaries(listOf(first,first,next)))
    }
    @Test fun replayWrongId() {
        val raw="""{"claims":[{"id":1,"answer":"计划偿债","quote":"优先偿还 30 万元。"}]}"""
        assertEquals(b,parseAnswer(Task.ASK,raw,listOf(a,b)).sources.single())
    }
    @Test fun languageAndEdition() {
        val p=parsePlan("""{"title":"证券分析","language":"en","original":true,"kind":"book","edition":"7th Edition"}""")
        assertTrue(p.original)
        val old=Hit("Security Analysis","英文","old")
        val target=Hit("Security Analysis, 7th Edition","英文","new")
        assertEquals(target,rankHits(listOf(old,target),listOf(p.title),p).first())
        assertFalse(validTranslation("Profit fell.","Profit：名词，利润；fell：动词，下降"))
        assertTrue(isDerivative(Hit("Pride and Prejudice, a play","英文","play"),listOf("Pride and Prejudice")))
    }
}
