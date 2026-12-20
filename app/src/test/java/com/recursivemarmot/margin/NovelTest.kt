package com.recursivemarmot.margin
import org.junit.Test
import org.junit.Assert.*
class NovelTest {
    @Test fun board(){
        val link="""<a href="//www.17k.com/book/123.html">星痕之门</a>"""
        val rows=rankedNovels(link+link+link.replace("www.17k.com","example.org"))
        assertEquals("https://www.17k.com/list/123.html",rows.single().url)
    }
    @Test fun exact(){
        val hit=jinjiang("""{"status":200,"data":[{"novelid":123,"authorname":"作者","novelname":"作品"}]}""").single()
        assertEquals("作者",hit.author)
        assertNull(hit.format)
    }
}
