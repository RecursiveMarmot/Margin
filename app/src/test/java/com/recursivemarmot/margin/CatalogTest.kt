package com.recursivemarmot.margin
import org.junit.Test
import org.junit.Assert.*
class CatalogTest {
    @Test fun exactAuthor(){
        val h=catalogMatches("""<div><div class="search-book-type"></div><h3><a href="/wangluo/test">光阴之外</a></h3><p class="search-book-author"><a>耳根</a></p></div>""","光阴之外").single()
        assertEquals("耳根",h.author)
        assertEquals(h,rankNovels(listOf(h.copy(author="别人",url="other"),h),"光阴之外").first())
    }
    @Test fun chapterScope(){
        val rows=webChapters(libraryRoot+"wangluo/test","""<ul><li><a href="/wangluo/test/1.html">第1章</a></li><li><a href="/wangluo/test/3.html">第3章</a></li><li><a href="/wangluo/other/4.html">第4章</a></li></ul>""")
        assertEquals(2,rows.size)
        assertTrue("1→3" in serialNotice(rows))
    }
}
