package com.recursivemarmot.margin
import org.junit.Assert.*
import org.junit.Test

class TxtNovelTest {
    @get:org.junit.Rule val tmp=org.junit.rules.TemporaryFolder()
    @Test fun shelfSurvivesRestart(){
        val n=TxtNovel(Hit("书","来源","https://example.org/book"),rows,"来源")
        repeat(2){saveCatalog(tmp.root,n)}
        val restored=readCatalogs(tmp.root).single()
        assertEquals(n,restored)
        assertEquals(chapterKey(n,rows[2]),chapterKey(restored,restored.rows[2]))
        assertNotEquals(chapterKey(n,rows[0]),chapterKey(n,rows[1]))
    }
    @Test fun invalidCatalogDoesNotReplaceSavedBook(){
        val n=TxtNovel(Hit("书","来源","https://example.org/book"),rows,"来源")
        saveCatalog(tmp.root,n)
        assertTrue(runCatching {saveCatalog(tmp.root,n.copy(rows=listOf(Episode("VIP",locked=true))))}.isFailure)
        assertEquals(n,readCatalogs(tmp.root).single())
    }
    private val rows=(1..5).map {Episode("第"+it+"章","https://example.org/"+it)}
    @Test fun restrictedBookHidden(){
        assertTrue(runCatching {verifiedEpisodes(rows+Episode("VIP",locked=true)){ "正文".repeat(100) }}.isFailure)
    }
    @Test fun badEndHidden(){
        assertTrue(runCatching {verifiedEpisodes(rows){if(it==rows.last()) "" else "内容".repeat(80)}}.isFailure)
    }
    @Test fun firstAndLastOnly(){
        val good=verifiedEpisodes(rows){"文字".repeat(100)}
        assertEquals(2,good.count {it.body.isNotBlank()})
    }
    @Test fun plainText(){
        assertEquals("第1章\n\n正文\n\n",txtPart(rows.first(),"正文").toString(Charsets.UTF_8))
    }
}
