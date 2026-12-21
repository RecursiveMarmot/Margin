package com.recursivemarmot.margin

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.cos.COSDictionary
import java.io.File
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.*

internal data class Chapter(val title:String,val page:Int,val depth:Int=0)

internal suspend fun embeddedOutline(file:File):List<Chapter> {
    val memory=MemoryUsageSetting.setupMixed(16L shl 20,256L shl 20).setTempDir(file.parentFile)
    return PDDocument.load(file,memory).use { doc ->
        val first=doc.documentCatalog.documentOutline?.firstChild ?: return@use emptyList()
        val pages=doc.pages.withIndex().associate { it.value.cosObject to it.index }
        val seen=HashSet<COSDictionary>()
        val rows=mutableListOf<Chapter>()
        val job=currentCoroutineContext()
        val stripper by lazy { PDFTextStripper().apply { sortByPosition=true } }
        var checks=0
        fun visit(start:PDOutlineItem?,depth:Int) {
            if(depth>32) return
            var cursor=start
            while(cursor!=null && seen.size<20000) {
                job.ensureActive()
                val item=cursor
                if(!seen.add(item.cosObject)) break
                val title=item.title.orEmpty().trim()
                val page=try { item.findDestinationPage(doc)?.let { pages[it.cosObject] } }
                    catch(_:Exception) { null }
                val pos=rows.size
                visit(item.firstChild,depth+1)
                val target=page ?: rows.getOrNull(pos)?.page
                if(title.isNotEmpty() && target!=null) {
                    val raw=(item.cosObject.getDictionaryObject(COSName.TITLE) as? COSString)?.bytes
                    val label=if(raw!=null && brokenUtf16(raw) && checks++<64) {
                        try {
                            stripper.startPage=target+1
                            stripper.endPage=target+1
                            repairTitle(raw,stripper.getText(doc)) ?: title
                        } catch(_:Exception) { title }
                    } else title
                    rows.add(pos,Chapter(label,target,depth))
                }
                else for(i in pos until rows.size) rows[i]=rows[i].copy(depth=rows[i].depth-1)
                cursor=item.nextSibling
            }
        }
        visit(first,0)
        rows
    }
}

internal class HeadingStack {
    private val parents=mutableListOf<Int>()
    fun level(title:String):Int {
        val rank=when {
            Regex("""^(第[零〇一二三四五六七八九十百千万两\d]+[篇部卷编]|part\b|book\b)""",RegexOption.IGNORE_CASE).containsMatchIn(title.substringBefore(' ')) -> 0
            Regex("""^(第[零〇一二三四五六七八九十百千万两\d]+[章回]|chapter\b)""",RegexOption.IGNORE_CASE).containsMatchIn(title) -> 1
            Regex("""^(第[零〇一二三四五六七八九十百千万两\d]+节|section\b)""",RegexOption.IGNORE_CASE).containsMatchIn(title) -> 2
            Regex("^[一二三四五六七八九十]+、").containsMatchIn(title) -> 3
            else -> -1
        }
        while(parents.isNotEmpty() && parents.last()>=rank) parents.removeAt(parents.lastIndex)
        val depth=parents.size
        if(rank>=0) parents.add(rank)
        return depth
    }
}

internal fun visibleRows(rows:List<Chapter>,closed:Set<Int>):List<Int> = buildList {
    var hiddenBelow=Int.MAX_VALUE
    for(i in rows.indices) {
        if(rows[i].depth>hiddenBelow) continue
        add(i)
        hiddenBelow=if(i in closed) rows[i].depth else Int.MAX_VALUE
    }
}

internal fun chaptersFromPages(pages:List<String>):List<Chapter> {
    val stack=HeadingStack()
    val found=mutableListOf<Chapter>()
    pages.forEachIndexed { i,text ->
        text.lineSequence().map { it.trim() }.filter(::headingLine).take(3).forEach { title ->
            if(found.lastOrNull()?.title!=title) found+=Chapter(title,i,stack.level(title))
        }
    }
    return found
}

// Some generators drop byte 0x09 even inside a UTF-16 code unit.
// Accept a repair only if the entire reconstructed heading occurs on the target page.
internal fun brokenUtf16(bytes:ByteArray)=bytes.size in 5..402 && bytes[0]==0xfe.toByte() && bytes[1]==0xff.toByte() &&
    (bytes.size%2==1 || String(bytes,Charsets.UTF_16).any { it.code in 0x80..0x2ff || it.code in 0xe000..0xf8ff || it=='�' })

internal fun repairTitle(bytes:ByteArray,text:String):String? {
    if(!brokenUtf16(bytes)) return null
    val payload=bytes.drop(2)
    for(line in text.lineSequence().map {it.trim()}.filter {it.length in 2..200}) {
        val encoded=line.toByteArray(Charsets.UTF_16BE).filterNot {it.toInt()==9}
        if(encoded==payload) return line
    }
    if(bytes.size%2==0) return null
    val body=text.filterNot(Char::isWhitespace)
    val restored=ByteArray(bytes.size+1)
    for(i in 2..bytes.size) {
        bytes.copyInto(restored,0,0,i)
        restored[i]=9
        bytes.copyInto(restored,i+1,i)
        val title=String(restored,2,restored.size-2,Charsets.UTF_16BE).trim()
        val key=title.filterNot(Char::isWhitespace)
        if(key.length>=2 && key in body) return title
    }
    return null
}
