package com.recursivemarmot.margin

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File
import java.io.InputStream
import java.util.UUID

internal data class TxtNovel(val hit:Hit,val rows:List<Episode>,val source:String)
internal fun verifiedEpisodes(rows:List<Episode>,read:(Episode)->String):List<Episode> {
    require(rows.isNotEmpty() && rows.none { it.locked })
    val copy=rows.toMutableList()
    for(i in setOf(0,rows.lastIndex)) {
        val text=read(rows[i])
        require(text.count {it.isLetter()}>=50 && '<' !in text.take(1))
        copy[i]=rows[i].copy(body=text)
    }
    return copy
}
internal fun verifyNovel(hit:Hit):TxtNovel {
    val (source,rows)=if(hit.url.startsWith("https://www.gutenberg.org/"))
        classicIndex(hit,false,::serialPage)
    else hit.info.substringBefore(" · ") to parseEpisodes(hit.url,serialPage(hit.url))
    return TxtNovel(hit,verifiedEpisodes(rows,::checkedBody),source)
}

internal fun chapterKey(book:TxtNovel,ch:Episode)=UUID.nameUUIDFromBytes(
    listOf(book.hit.url,book.source,ch.url,ch.title).joinToString("\u0000").toByteArray()).toString()

internal fun txtPart(ch:Episode,text:String)=(ch.title.trim()+"\n\n"+text.trim()+"\n\n").toByteArray()
internal const val volumeLimit=10*1024*1024

internal class NovelTransfer(
    private val context:Context,private val scope:CoroutineScope,
    private val add:suspend (String,InputStream)->Book
) {
    private val folder=File(context.cacheDir,"novel-txt-v2")
    private var job:Job?=null
    var running by mutableStateOf(false)
        private set
    var active by mutableStateOf<TxtNovel?>(null)
        private set
    var range by mutableStateOf(0..0)
        private set
    var info by mutableStateOf("")
        private set
    var failures by mutableStateOf(listOf<Int>())
        private set
    var completed by mutableStateOf(listOf<Book>())
        private set

    fun stop(){job?.cancel()}
    fun start(n:TxtNovel,selection:IntRange) {
        if(running || selection.isEmpty() || selection.first<0 || selection.last>=n.rows.size) return
        range=selection
        running=true
        active=n
        failures=emptyList()
        completed=emptyList()
        info="准备下载"
        job=scope.launch {
            try {
                withContext(Dispatchers.IO){download(n,selection)}
                info=if(failures.isEmpty()) "已导入书架 · "+completed.size+" 个 TXT 文件"
                    else "有 "+failures.size+" 章未成功，已保留其余章节。可补下载后再合并。"
            } catch(e:CancellationException){info="已暂停，继续时会跳过已下载章节";throw e}
            catch(_:Exception){info="保存中断，检查可用空间或网络后继续"}
            finally {running=false}
        }
    }

    private suspend fun download(n:TxtNovel,selection:IntRange) {
        folder.mkdirs()
        val parts=mutableListOf<Pair<Int,File>>()
        var consecutive=0
        for(i in selection) {
            currentCoroutineContext().ensureActive()
            val ch=n.rows[i]
            check(!ch.locked)
            val file=File(folder,chapterKey(n,ch))
            info="下载 "+(i-selection.first+1)+" / "+selection.count()+" · "+ch.title.take(25)
            if(!file.isFile || file.length()==0L) {
                val text=try {
                    if(ch.body.isEmpty()) delay(750)
                    checkedBody(ch)
                } catch(e:CancellationException){throw e}
                catch(_:Exception){
                    failures=failures+(i+1)
                    if(++consecutive>=3) {
                        info="连续 3 章失败，已暂停。请检查书源后继续"
                        return
                    }
                    continue
                }
                val tmp=File.createTempFile("part",".tmp",folder)
                try {
                    tmp.writeBytes(txtPart(ch,text))
                    check(tmp.renameTo(file))
                } finally {tmp.delete()}
            }
            consecutive=0
            parts+=i to file
        }
        if(failures.isNotEmpty()) return
        var index=0
        while(index<parts.size) {
            currentCoroutineContext().ensureActive()
            val start=parts[index].first+1
            val tmp=File.createTempFile("novel",".txt",folder)
            try {
                var size=0L
                tmp.outputStream().buffered().use {out ->
                    while(index<parts.size) {
                        val part=parts[index].second
                        require(part.length() in 1..volumeLimit.toLong())
                        if(size+part.length()>volumeLimit) break
                        part.inputStream().use { it.copyTo(out) }
                        size+=part.length()
                        index++
                    }
                }
                val end=parts[index-1].first+1
                val title=n.hit.title.substringBefore(" · ").replace(Regex("""[\\/:*?"<>|]"""),"_").take(60)
                val name=title+" · 目录 "+start+"-"+end+".txt"
                val book=tmp.inputStream().use {add(name,it)}
                completed=completed+book
            } finally {tmp.delete()}
        }
        parts.forEach {it.second.delete()}
    }
}
