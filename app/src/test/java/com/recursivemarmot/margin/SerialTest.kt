package com.recursivemarmot.margin
import org.junit.Test
import org.junit.Assert.*
class SerialTest {
    @Test fun vipAndForeignChapters(){
        val chapters=parseEpisodes("https://www.jjwxc.net/onebook.php?novelid=12","""
            <a href="http://www.jjwxc.net/onebook.php?novelid=12&chapterid=1">第一章</a>
            <a id="vip_2" rel="http://my.jjwxc.net/onebook_vip.php?novelid=12&chapterid=2">第二章</a>
            <a href="http://www.jjwxc.net/onebook.php?novelid=15&chapterid=3">其他</a>""")
        assertEquals(2,chapters.size)
        assertTrue(chapters.last().locked)
        assertTrue(chapters.first().url.startsWith("https://"))
    }
    @Test fun cleanBody(){
        val t="正文".repeat(60)
        assertEquals(t,episodeText("<div id=paragraph_comment_content>$t<script>ad</script></div>"))
        assertEquals("",episodeText("<div class=muye-reader-content>$t\uE422</div>"))
    }
    @Test fun classic(){
        val text="正文".repeat(80)
        val r=parseEpisodes("https://www.gutenberg.org/ebooks/24264.epub3.images","第一回 题目\n$text\n第二回 续篇\n$text")
        assertEquals(2,r.size)
        assertEquals(text,r.last().body)
    }
    @Test fun fallback(){
        val book=Hit("西游记","","https://www.gutenberg.org/ebooks/23962.epub3.images")
        val result=classicIndex(book,true) {url ->
            if(url.startsWith(wu)) "<html>not available</html>"
            else (1..100).joinToString("\n") {"第${it}回 题目\n"+"内容".repeat(120)}
        }
        assertEquals("Gutenberg",result.first)
        assertEquals(100,result.second.size)
        assertFalse(sharedEdition(book.copy(url="https://www.gutenberg.org/ebooks/23863.epub3.images")))
    }
    @Test fun restricted(){
        val html="""<a href="/12_1.html" target="_self">初见</a><h2>VIP章节</h2><a href="/12_2.html" target="_self">后来</a>"""
        val chapters=platformIndex(fl+"12.html",html)
        assertTrue(chapters.last().locked)
        assertFalse(chapters.first().locked)
        assertTrue(runCatching {checkedBody(chapters.last())}.isFailure)
    }
}
