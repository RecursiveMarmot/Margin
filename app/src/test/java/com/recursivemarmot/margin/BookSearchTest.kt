package com.recursivemarmot.margin
import org.junit.Test
import org.junit.Assert.*
class BookSearchTest {
    private fun hit(name:String)=Hit(name,"",name)
    @Test fun aliases() {
        assertEquals(bookKey("证券分析（第六版）"),bookKey("Security Analysis"))
        assertEquals(bookKey("傲慢与偏见 · Pride and Prejudice"),bookKey("Pride and Prejudice"))
    }
    @Test fun relatedLast() {
        val original=hit("Pride and Prejudice")
        val other=hit("Pride and Prejudice Volume II")
        assertEquals(original,rankHits(listOf(other,hit("Pride and Prejudice study guide"),original),listOf("傲慢与偏见","Pride and Prejudice"),null,listOf(other.url)).first())
    }
    @Test fun grouped() {
        assertEquals(2,groupWorks(listOf(hit("证券分析"),hit("Security Analysis"),hit("证券分析导读")),listOf("证券分析"),null).size)
    }
    @Test fun privateHistory() {
        val history=listOf("A","B")
        assertEquals(history,recentQueries(history,"https://example.org/a"))
        assertEquals(listOf("b","A"),recentQueries(history,"b"))
        assertEquals(10,recentQueries((1..20).map {it.toString()},"book").size)
    }
    @Test fun editionsAndPapers() {
        assertEquals(bookKey("证券分析"),bookKey("Security Analysis, 7th Edition"))
        val paper=Hit("Pride and Prejudice: A Framework","arXiv · 123","paper","PDF")
        val terms=listOf("Pride and Prejudice")
        assertTrue(isDerivative(paper,terms))
        assertTrue(relevance(paper,terms,null)<relevance(hit("Pride and Prejudice by Jane Austen"),terms,null))
    }
    @Test fun hints() {
        assertTrue("证券分析" in suggestions("证券",emptyList(),emptyList()))
        assertTrue("Pride and Prejudice" in suggestions("Pride",emptyList(),emptyList()))
    }
}
