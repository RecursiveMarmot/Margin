package com.recursivemarmot.margin
import org.junit.Assert.*
import org.junit.Test

class ProviderTest {
    @Test fun sessionBoundaries(){
        assertTrue(isZLink(zSearch("简爱")))
        for(url in listOf("http://z-lib.sk","https://z-lib.sk.example.org","https://z-lib.sk@other.org","file:///a"))
            assertFalse(isZLink(url))
        assertFalse(isBookResponse("text/html","<html>".toByteArray()))
        assertFalse(isBookResponse("application/octet-stream","<html>".toByteArray()))
        assertTrue(isBookResponse("application/pdf","%PDF-".toByteArray()))
        assertTrue(isBookResponse("application/epub+zip","PK".toByteArray()))
    }
    @Test fun externalLinksAreScoped(){
        assertEquals("files.example.org",externalHost("https://files.example.org/book?id=123"))
        assertTrue(matchesDomain("files.example.org","files.example.org"))
        assertTrue(matchesDomain("cdn.files.example.org","files.example.org"))
        assertFalse(matchesDomain("other.example.org","files.example.org"))
        assertFalse(matchesDomain("badfiles.example.org","files.example.org"))
        assertFalse(matchesDomain("files.example.org.evil.com","files.example.org"))
        assertFalse(isZLink("https://cdn.files.example.org/book"))
    }
    @Test fun unsafeDestinationsRejected(){
        for(url in listOf("file:///a","javascript:alert(1)","http://host.org","https://host.org:123",
            "https://user@host.org","https://127.0.0.1","https://localhost","https://co.uk","https://[::1]"))
            assertNull(url,externalHost(url))
    }
    @Test fun sources(){
        assertEquals(listOf("Z-Library","Gutenberg","arXiv"),providers)
        assertEquals(listOf(0,1,2),providerIds(0))
        assertEquals(listOf(2),providerIds(3))
    }
    @Test fun results(){
        val rows=zBooks("<z-bookcard href='/book/1/a'><span slot='title'>Book</span></z-bookcard><a href='https://example.org/book/2'>Bad</a>")
        assertEquals("Book",rows.single().title)
        assertEquals("https://zh.z-library.sk/book/1/a",rows.single().url)
        assertTrue(zSearch("书").startsWith("https://zh.z-library.sk/s/"))
        assertNull(rows.single().format)
        assertTrue(zSearch("A/B").contains("A%2FB"))
    }
}
