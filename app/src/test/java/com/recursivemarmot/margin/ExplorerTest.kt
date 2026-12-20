package com.recursivemarmot.margin

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ExplorerTest {
    private val book=Hit("证券分析","格雷厄姆","https://example.org/book")
    private val guide=Hit("证券分析解读","相关资料 · 财报","https://example.org/guide","PDF")
    private val plan="""{"title":"证券分析","alias":"Security Analysis","author":"格雷厄姆","kind":"book"}"""

    @Test fun originalBeforeFreeGuide() {
        assertEquals(listOf(book,guide),rankHits(listOf(guide,book,book),listOf("证券分析"),parsePlan(plan),listOf(guide.url)))
    }
    @Test fun rejectsInventedIdsAndLinks() {
        assertTrue(runCatching { parseRank("""{"ids":[99]}""",listOf(book)) }.isFailure)
        assertTrue(runCatching { parsePlan("""{"title":"https://fake.com","kind":"book"}""") }.isFailure)
    }
    @Test fun isbnChecks() {
        assertTrue(isIsbn("978-0-06-055566-5"))
        assertTrue(isIsbn("0-306-40615-2"))
        assertFalse(isIsbn("9780060555666"))
    }

    private suspend fun CoroutineScope.settle() {
        repeat(4) {
            val pending=coroutineContext.job.children.toList()
            if(pending.isEmpty()) return
            withTimeout(5000) { pending.joinAll() }
        }
        check(coroutineContext.job.children.none())
    }

    @Test fun smartSearchStopsForApprovalAndLimitsCalls() = runBlocking {
        var calls=0
        val x=Explorer(this,{_,_->if(++calls==1) plan else """{"ids":[999]}"""}) { _,_,_ -> listOf(guide,book) }
        x.smart=true
        x.query="格雷厄姆的证券分析"
        x.prepare()
        settle()
        assertTrue(x.hits.isEmpty())
        x.start(x.draft!!)
        settle()
        assertEquals(book,x.hits.first())
        assertEquals(2,calls)
        assertTrue(x.status.contains("本地"))
    }

    @Test fun retryPaginationAndFallback() = runBlocking {
        var fail=true
        val x=Explorer(this,{_,_-> error("no model") }) { _,_,page ->
            if(fail) error("source down")
            if(page==0) listOf(book) else listOf(book,guide)
        }
        x.category=1
        x.smart=true
        x.query="证券分析"
        x.prepare()
        settle()
        assertEquals(setOf(0),x.failed)
        fail=false
        x.load(0,true)
        settle()
        assertEquals(listOf(book),x.hits)
        x.load(0,false)
        settle()
        assertEquals(listOf(book,guide),x.hits)
        x.load(0,false)
        settle()
        assertTrue(x.more.isEmpty())
    }

    @Test fun directLinkSkipsModelAndProviders() = runBlocking {
        var calls=0
        val x=Explorer(this,{_,_->calls++;plan}) { _,_,_-> calls++;emptyList() }
        x.query="https://example.org/my.pdf?signature=private"
        x.smart=true
        x.prepare()
        settle()
        assertEquals(0,calls)
        assertEquals(x.query,x.hits.single().url)
    }
}
