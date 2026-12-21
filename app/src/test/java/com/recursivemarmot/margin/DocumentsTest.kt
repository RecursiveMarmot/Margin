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


    @Test fun literaryAliases() {
        assertEquals(24,literature("").size)
        assertEquals(literature("红楼梦"),literature("紅樓夢"))
        assertEquals(literature("《简·爱》"),literature("JANE EYRE"))
        assertEquals(3,literature("狄更斯").size)
        assertEquals("Pride and Prejudice",translatedTitle("傲慢与偏见"))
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

    private fun titledEpub(metadata:String) = archive(
        "META-INF/container.xml" to """<container><rootfile full-path="OPS/package.opf"/></container>""",
        "OPS/package.opf" to """<package xmlns:dc="http://purl.org/dc/elements/1.1/">
            <metadata>$metadata</metadata>
            <manifest><item id="titlepage" href="text/title.xhtml" media-type="application/xhtml+xml"/></manifest>
            <spine><itemref idref="titlepage"/></spine></package>""",
        "OPS/text/title.xhtml" to "<html><head><title>封面</title></head><body><h1>书名页标题</h1></body></html>")

    @Test fun preferredEpubTitle() {
        val f=titledEpub("""<dc:title id="sub">副标题</dc:title><dc:title id="main">金融 &amp; 市场</dc:title>
            <meta refines="#main" property="title-type">main</meta>""")
        assertEquals("金融 & 市场",epubShelfTitle(f,"redirection.epub","aaa"))
        assertEquals("金融 & 市场",epubShelfTitle(f,"123456.epub","aaa"))
    }
    @Test fun repairRedirectedEpubNames(){
        assertTrue(isRedirectTitle("Redirection (2)"))
        assertFalse(isRedirectTitle("Redirection of Trade"))
        val f=titledEpub("<dc:title>聪明的投资者</dc:title>")
        assertEquals("聪明的投资者",epubShelfTitle(f,"redirection","bbb"))
        assertEquals("书名页标题",epubShelfTitle(titledEpub(""),"redirection.bin","ccc"))
        assertEquals("原文件名",epubShelfTitle(titledEpub(""),"原文件名.epub","ddd"))
    }
    @Test fun brokenEpubTitleFallback(){
        val f=archive("other" to "missing")
        assertEquals("未命名 EPUB · abcd1234",epubShelfTitle(f,"redirection.epub","abcd123456"))
        assertEquals("原书",epubShelfTitle(f,"原书.epub","abcd"))
    }

    @Test fun shelfLayoutDefaults(){
        assertEquals(3,shelfColumns(null))
        assertEquals(1,shelfColumns(1))
        assertEquals(3,shelfColumns(3))
        for(i in listOf(0,2,4,5)) assertEquals(3,shelfColumns(i))
    }

    @Test fun epubCovers(){
        fun cover(metadata:String,manifest:String):String? {
            val f=archive("META-INF/container.xml" to """<container><rootfile full-path="OPS/book.opf"/></container>""",
                "OPS/book.opf" to """<package><metadata>$metadata</metadata><manifest>$manifest</manifest></package>""",
                "OPS/front.xhtml" to """<html><body><img src="../art/book%20one.jpg"/></body></html>""",
                "art/book one.jpg" to "test")
            return ZipFile(f).use { it.epubCoverEntry()?.name }
        }
        val picture="""<item id="pic" href="../art/book%20one.jpg" media-type="image/jpeg"/>"""
        assertEquals("art/book one.jpg",cover("""<meta name="cover" content="pic"/>""",picture))
        assertEquals("art/book one.jpg",cover("", """<item properties="cover-image" href="../art/book one.jpg"/>"""))
        assertEquals("art/book one.jpg",cover("", """<item id="cover" media-type="application/xhtml+xml" href="front.xhtml"/>"""))
        assertNull(cover("",picture))
        assertNull(cover("", """<item properties="cover-image" href="https://example.com/art/book%20one.jpg"/>"""))
    }

    @Test fun epubBlankParagraphsAndImages(){
        val f=archive(
            "META-INF/container.xml" to """<container><rootfile full-path="OPS/book.opf"/></container>""",
            "OPS/book.opf" to """<package><manifest><item id="c" href="c.xhtml"/></manifest><spine><itemref idref="c"/></spine></package>""",
            "OPS/c.xhtml" to """<html><body>
                <div><p>第一段</p></div>
                <p>&#160;</p><div><p><br/></p></div>
                <p style="line-height:400%">第二段<br/><br/>第三段</p>
                <p><img src="i.jpg"/></p>
            </body></html>""","OPS/i.jpg" to "image")
        assertEquals("第一段\n第二段\n第三段",readSections(f,"EPUB").single())
        val rich=layoutDoc(f,"EPUB")
        assertEquals(listOf("OPS/i.jpg"),rich.images)
        assertTrue(rich.html.contains("book.invalid/0"))
        assertFalse(rich.html.contains("400%"))
        assertEquals(1,org.jsoup.Jsoup.parse(rich.html).select("br").size)
    }

    @Test fun epubPositionsSurviveEmptySections(){
        val parts=compactEpubSections(listOf("正文\n  ","\n \u00a0\n","\n下一段 ","with   spaces"))
        assertEquals(4,parts.size)
        val text=EpubText(parts)
        assertEquals("正文\n下一段 with spaces",text.slice(0,text.length))
        assertEquals(EpubPosition(2,1),text.position(3))
        for(i in 0 until text.length){
            val pos=text.position(i)
            assertEquals(i,text.absolute(pos.section,pos.offset))
        }
    }

    @Test fun epubLongParagraphHasNoArtificialBreak(){
        val original="正常段落的第一行。".repeat(500)
        val source=sections(original)
        val flow=EpubText(compactEpubSections(source))
        assertEquals(original,flow.slice(0,flow.length))
        assertEquals(original.substring(307,1122),flow.slice(307,1122))
    }

    @Test fun epubPreservesFirstLineIndent(){
        val file=archive(
            "META-INF/container.xml" to """<container><rootfile full-path="OPS/book.opf"/></container>""",
            "OPS/book.opf" to """<package><manifest>
                <item id="c" href="text/c.xhtml"/><item id="css" href="styles/book.css"/>
                </manifest><spine><itemref idref="c"/></spine></package>""",
            "OPS/text/c.xhtml" to """<html><head><link rel="stylesheet" href="../styles/book.css"/></head>
                <body><p class="indent">第一段</p><p>　　第二段</p>
                <p style="text-indent:2em">第三段</p></body></html>""",
            "OPS/styles/book.css" to """.indent { text-indent: 2em; }""")
        assertEquals("　　第一段\n　　第二段\n　　第三段",readSections(file,"EPUB").single())
        val rich=layoutDoc(file,"EPUB")
        assertTrue(rich.html,rich.html.contains("text-indent:2em"))
    }

    @Test fun readerIndentModes(){
        assertEquals("　　第一段\n　　第二段",
            applyReaderIndent(listOf("第一段\n","第二段"),1).joinToString(""))
        assertEquals("　　已有\n　　无缩进",
            applyReaderIndent(listOf("　　已有\n","无缩进"),1).joinToString(""))
        assertEquals("　　前半后半",
            applyReaderIndent(listOf("前半","后半"),1).joinToString(""))
        assertEquals("第一段\n第二段",
            applyReaderIndent(listOf("　　第一段\n　　","  第二段"),2).joinToString(""))
    }

    @Test fun compactKeepsIdeographicIndent(){
        assertEquals("　　正文\n　　下一段",
            compactEpubSections(listOf("　　正文\n　　","下一段")).joinToString(""))
    }

    @Test fun wordFirstLineIndent(){
        val file=archive(
            "word/document.xml" to """<w:document xmlns:w="urn:w"><w:body>
                <w:p><w:pPr><w:ind w:firstLineChars="200"/></w:pPr><w:r><w:t>第一段</w:t></w:r></w:p>
                <w:p><w:pPr><w:pStyle w:val="Body"/></w:pPr><w:r><w:t>第二段</w:t></w:r></w:p>
                <w:p><w:r><w:t>无缩进</w:t></w:r></w:p>
                </w:body></w:document>""",
            "word/styles.xml" to """<w:styles xmlns:w="urn:w"><w:style w:type="paragraph" w:styleId="Body">
                <w:pPr><w:ind w:firstLine="480"/></w:pPr></w:style></w:styles>""")
        assertEquals("　　第一段\n　　第二段\n无缩进",readSections(file,"DOCX").single())
        val rich=layoutDoc(file,"DOCX")
        assertTrue(rich.html,rich.html.contains("text-indent:2em"))
    }

    @Test fun epubEnglishHardWrappedLines(){
        val file=archive(
            "META-INF/container.xml" to """<container><rootfile full-path="OPS/book.opf"/></container>""",
            "OPS/book.opf" to """<package><manifest><item id="c" href="c.xhtml"/></manifest>
                <spine><itemref idref="c"/></spine></package>""",
            "OPS/c.xhtml" to """<html><body>
                <p>Hello
                    world    again</p>
                <p>Hello <em>world</em>
                today</p>
                <p>line<br/>break</p>
            </body></html>""")
        assertEquals("Hello world again\nHello world today\nline\nbreak",
            readSections(file,"EPUB").single())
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
        assertEquals("B",parseHits(json).single().title)
    }

    @Test fun paperIdBecomesPdfLink() {
        val atom = """<feed xmlns="http://www.w3.org/2005/Atom">
            <title>Query</title><entry><id>http://arxiv.org/abs/2511.00100v2</id>
            <title>Finance</title></entry></feed>"""
        val hit = parsePapers(atom.byteInputStream()).single()
        assertEquals("Finance",hit.title)
        assertEquals("https://arxiv.org/pdf/2511.00100v2",hit.url)
    }



}
