package com.recursivemarmot.margin

import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.json.JSONObject
import java.io.File
import java.util.zip.*

class DocumentsTest {
    @Test fun modelEndpoint() {
        assertEquals("https://api.deepseek.com/chat/completions",endpoint("https://api.deepseek.com"))
        assertEquals("https://example.org/v1/chat/completions",endpoint("https://example.org/v1/"))
        listOf("http://example.org","https://user@example.org","https://example.org?token=x")
            .forEach { assertTrue(runCatching { endpoint(it) }.isFailure) }
    }
    @Test fun archiveAccess() {
        val root=JSONObject("""{"metadata":{"identifier":"abc","licenseurl":"https://creativecommons.org/publicdomain/mark/1.0/"},"files":[{"name":"a b.pdf","size":"200"},{"name":"x.epub","size":200,"private":"true"}]}""")
        assertEquals("https://archive.org/download/abc/a%20b.pdf",archiveFiles("abc",root).single().url)
        root.getJSONObject("metadata").put("access-restricted-item","true")
        assertTrue(archiveFiles("abc",root).isEmpty())
    }
    @Test fun commonsPdfOnly() {
        val page=JSONObject("""{"query":{"pages":{"1":{"title":"File:样本.pdf","imageinfo":[{"url":"https://upload.wikimedia.org/a.pdf?utm_source=x","size":300,"mime":"application/pdf"}]},"2":{"imageinfo":[{"url":"https://upload.wikimedia.org/a.djvu","size":100,"mime":"image/vnd.djvu"}]}}}}""")
        assertEquals("https://upload.wikimedia.org/a.pdf",parseCommons(page).single().url)
        assertTrue(providerIds(7).containsAll(listOf(1,7,8)))
        assertTrue(providerIds(6).containsAll(listOf(7,8)))
    }
    @Test fun literaryAliases() {
        assertEquals(24,literature("").size)
        assertEquals(literature("红楼梦"),literature("紅樓夢"))
        assertEquals(literature("《简·爱》"),literature("JANE EYRE"))
        assertEquals(3,literature("狄更斯").size)
        assertEquals("Pride and Prejudice",translatedTitle("傲慢与偏见"))
    }
    @Test fun chineseDownloads() {
        val hits = chinese("《证券分析》")
        assertTrue(hits.any { it.title.startsWith("证券分析") && it.format == null })
        assertTrue(filtered(hits,true).all { it.info.startsWith("相关资料") })
        assertEquals(8,filtered(chinese(""),true).size)
        assertTrue(chinese("财报").isNotEmpty())
        assertTrue(chinese("未知书名").isEmpty())
    }
    @Test fun aggregateFreeOnly() {
        val reports=parseExtra(JSONObject("""{"documents":{"a":{"display_title":"Finance","pdfurl":"http://documents.worldbank.org/test.pdf"},"b":{"display_title":"bad","pdfurl":"https://other.org/bad.pdf"}}}"""),3)
        val books=parseExtra(JSONObject("""{"message":{"items":[{"title":["Book"],"URL":"https://doi.org/10.1/example"}]}}"""),4)
        val hits=aggregate(mapOf(3 to reports+reports,4 to books))
        assertEquals(2,hits.size)
        assertEquals("PDF",hits.first().format)
        assertEquals("https://documents.worldbank.org/test.pdf",filtered(hits,true).single().url)
    }
    @get:Rule val dir = TemporaryFolder()

    private fun archive(vararg entries: Pair<String,String>): File = dir.newFile().apply {
        ZipOutputStream(outputStream()).use { zip ->
            entries.forEach { (name,text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }

    @Test fun hashAndContent() {
        val file = dir.newFile()
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            "abc".byteInputStream().copyChecked(file) {})
        assertEquals("abc",file.readText())
        file.writeText("%PDF-1.4")
        assertEquals("PDF",detect(file,"renamed.txt"))
    }

    @Test fun paginationDoesNotLoseUnicode() {
        val original = "拾".repeat(419) + "📕" + "卷。\n".repeat(500)
        val pages = sections(original)
        assertEquals(original,pages.joinToString(""))
        assertTrue(pages.none { it.last().isHighSurrogate() })
    }

    @Test fun chineseText() {
        for (encoding in listOf("UTF-8","GB18030","UTF-16")) {
            val file = dir.newFile()
            file.writeBytes("价值投资\r\n格雷厄姆".toByteArray(charset(encoding)))
            assertEquals("价值投资\n格雷厄姆",readSections(file,"TXT").single())
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectHtmlDisguisedAsText() {
        readSections(dir.newFile().apply { writeText("<!DOCTYPE html><html>login</html>") },"TXT")
    }

    @Test fun wordText() {
        val file = archive("word/document.xml" to
            """<w:document xmlns:w="urn:w"><w:p><w:r><w:t>投资</w:t><w:t>笔记</w:t></w:r></w:p></w:document>""")
        assertEquals("DOCX",detect(file,"abc.zip"))
        assertEquals("投资笔记",readSections(file,"DOCX").single())
    }

    @Test fun richWord() {
        val file = archive("word/document.xml" to """<w:document><w:body>
            <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:rPr><w:b/></w:rPr><w:t>投资</w:t></w:r></w:p>
            <w:tbl><w:tr><w:tc><w:tcPr><w:gridSpan w:val="2"/></w:tcPr><w:p><w:r><w:t>收益</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
            <w:drawing><a:blip r:embed="pic"/></w:drawing></w:body></w:document>""",
            "word/_rels/document.xml.rels" to """<Relationships><Relationship Id="pic" Target="media/a.png"/></Relationships>""",
            "word/media/a.png" to "img")
        val result=layoutDoc(file,"DOCX")
        assertTrue(result.html,result.html.contains("<h1") && result.html.contains("<b>投资</b>"))
        assertTrue(result.html.contains("colspan='2'"))
        assertEquals(listOf("word/media/a.png"),result.images)
    }

    @Test fun richEpub() {
        val file=archive("META-INF/container.xml" to """<rootfile full-path="OPS/book.opf"/>""",
            "OPS/book.opf" to """<package><item id="a" href="text/a.xhtml"/><itemref idref="a"/></package>""",
            "OPS/text/a.xhtml" to """<html><body><h2>内容</h2><img src="../a.png"/><script>evil()</script><img src="https://bad.invalid/x.jpg"/></body></html>""",
            "OPS/a.png" to "img")
        val result=layoutDoc(file,"EPUB")
        assertEquals(listOf("OPS/a.png"),result.images)
        assertTrue(result.html,result.html.contains("book.invalid/0") && result.html.contains("<h2>"))
        assertFalse(result.html.contains("bad.invalid") || result.html.contains("evil"))
    }

    @Test fun highlightGeometry() {
        val a = Glyph("A",.1f,.2f,.04f,.03f)
        val b = a.copy(x=.25f)
        assertEquals(1,nearest(listOf(a,b),.27f,.21f))
        assertEquals(listOf(a.copy(text=""),b.copy(text="")),boxes(a.box()+";"+b.box()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectEntities() {
        readSections(archive("word/document.xml" to """<!DOCTYPE w [<!ENTITY test "b">]><w/>"""),"DOCX")
    }

    @Test fun epubSpine() {
        val file = archive(
            "META-INF/container.xml" to """<container><rootfile full-path="EPUB/book.opf"/></container>""",
            "EPUB/book.opf" to """<package><manifest><item id="a" href="a.xhtml"/><item id="b" href="b.xhtml"/></manifest>
            <spine><itemref idref="b"/><itemref idref="a"/></spine></package>""",
            "EPUB/a.xhtml" to "<html><body>后</body></html>",
            "EPUB/b.xhtml" to "<html><body>先<script>skip</script></body></html>")
        assertEquals("EPUB",detect(file,"book"))
        assertEquals("先\n后",readSections(file,"EPUB").single())
    }

    @Test fun downloadsRequireFreeHttps() {
        val json = JSONObject("""{"results":[
           {"title":"A","copyright":true,"formats":{"application/epub+zip":"https://example.org/a"}},
           {"title":"B","copyright":false,"formats":{"application/epub+zip":"https://example.org/b"}},
           {"title":"C","copyright":false,"formats":{"application/epub+zip":"http://example.org/c"}}]}""")
        assertEquals("B",parseHits(json,true).single().title)
    }

    @Test fun paperIdBecomesPdfLink() {
        val atom = """<feed xmlns="http://www.w3.org/2005/Atom">
            <title>Query</title><entry><id>http://arxiv.org/abs/2511.00100v2</id>
            <title>Finance</title></entry></feed>"""
        val hit = parsePapers(atom.byteInputStream()).single()
        assertEquals("Finance",hit.title)
        assertEquals("https://arxiv.org/pdf/2511.00100v2",hit.url)
    }

    @Test fun catalogOnlyLinksToWork() {
        assertEquals("Security Analysis Benjamin Graham",catalogQuery("《证券分析》"))
        val results = JSONObject("""{"docs":[{"key":"/works/OL273188W","title":"Security Analysis"}]}""")
        val hit = parseHits(results,false).single()
        assertEquals("https://openlibrary.org/works/OL273188W",hit.url)
        assertNull(hit.format)
    }
    @Test fun onlineBooksAreNotDownloads() {
        val rows=wikiRows(org.json.JSONObject("""{"query":{"search":[{"pageid":23,"title":"紅樓夢"}]}}"""),true)
        assertEquals("https://zh.wikisource.org/?curid=23",rows.single().url)
        assertTrue(filtered(rows,true).isEmpty())
        assertEquals(11,providerIds(0).size)
    }
}
