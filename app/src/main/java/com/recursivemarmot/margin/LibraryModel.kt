package com.recursivemarmot.margin

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.*

class LibraryModel(private val app: Application) : AndroidViewModel(app) {
    private val dao = Room.databaseBuilder(app, Library::class.java, "library.db").addMigrations(preserveReaderData).build().catalog()
    val books = dao.shelf().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val notes = dao.notes().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val options = app.settings.data.stateIn(viewModelScope, SharingStarted.Eagerly, emptyPreferences())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 20)
    fun set(key: String, value: Int) {
        viewModelScope.launch { app.settings.edit { it[intPreferencesKey(key)] = value } }
    }

    fun searchHistory(query:String?) {
        viewModelScope.launch {
            app.settings.edit { prefs ->
                val key=stringPreferencesKey("recentSearch")
                if(query==null) prefs.remove(key)
                else prefs[key]=recentQueries(prefs[key].orEmpty().lines().filter(String::isNotBlank),query).joinToString("\n")
            }
        }
    }
    private val gate = Mutex()
    fun file(id: String) = File(app.filesDir, id)
    var current by mutableStateOf<Book?>(null)
    var status by mutableStateOf("")
    val gateway=AiGateway(app)
    val explorer = Explorer(viewModelScope, gateway::chat).also { it.gateway=gateway }
    fun open(book: Book, index: Int = book.page) {
        current = book.copy(page = index.coerceIn(0, book.total - 1))
        position(book.id, current!!.page)
    }
    fun saveSheet(id: String, page: Int, start: Int) {
        viewModelScope.launch {
            app.settings.edit { it[longPreferencesKey("sheet:"+id)] = (page.toLong() shl 32) or start.toLong() }
        }
    }
    fun position(id: String, page: Int) {
        viewModelScope.launch { dao.position(id, page, System.currentTimeMillis()) }
    }
    fun save(note: Note) { viewModelScope.launch { dao.save(note) } }
    fun delete(note: Note) { viewModelScope.launch { dao.remove(note) } }
    fun star(book: Book) { viewModelScope.launch { dao.star(book.id) } }
    fun remove(book: Book) {
        viewModelScope.launch(Dispatchers.IO) {
            gate.withLock {
                dao.remove(book)
                if (book.type == "PDF") PdfReading.clear(file(book.id))
                if (!file(book.id).delete()) messages.tryEmit("未能清除文件副本")
            }
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            for(book in dao.shelf().first()) {
                if(book.type!="EPUB" || !isRedirectTitle(book.title)) continue
                ensureActive()
                val source=file(book.id)
                if(!source.isFile) continue
                val title=epubShelfTitle(source,book.fileName,book.id)
                dao.repairEpub(book,title)
                withContext(Dispatchers.Main) {
                    current?.takeIf { it.id==book.id && it.title==book.title }?.let {
                        current=it.copy(title=title,fileName="$title.epub")
                    }
                }
            }
        }
    }

    private suspend fun importOne(name: String, stream: InputStream): Pair<Book, Boolean> = gate.withLock {
        val temp = File.createTempFile("incoming", ".part", app.cacheDir)
        try {
            val job = currentCoroutineContext()
            val id = stream.copyChecked(temp) { job.ensureActive() }
            val known = dao.find(id)
            if (known != null && file(id).exists()) return@withLock known to false
            val type = detect(temp, name)
            val count = if (type == "PDF") pdf(temp).use { it.pageCount } else readSections(temp, type).size
            require(count > 0) { "文档没有可读页面" }
            val title = if(type=="EPUB") epubShelfTitle(temp,name,id)
                else name.substringBeforeLast('.').ifBlank { "未命名文档" }
            val fileName = if(type=="EPUB" && isRedirectTitle(name.substringBeforeLast('.'))) "$title.epub" else name
            val book = known ?: Book(id, title, type, fileName, total = count)
            check(temp.renameTo(file(id))) { "写入失败，请检查剩余空间" }
            try { dao.add(book) } catch (e: Exception) { file(id).delete(); throw e }
            if (type == "PDF") viewModelScope.launch(Dispatchers.IO) {
                runCatching { PdfReading.page(file(id),book.page) }
            }
            book to true
        } finally { temp.delete() }
    }

    var convertOnOpen: String? = null
    private fun transfer(items: List<suspend () -> Pair<Book, Boolean>>, convert: Boolean = false) {
        if (status.isNotEmpty() || items.isEmpty()) return
        viewModelScope.launch {
            var added = 0
            var duplicates = 0
            var failed = 0
            var reason = ""
            try {
                items.forEachIndexed { i, task ->
                    status = "正在获取并导入  " + (i + 1) + " / " + items.size
                    try {
                        val (book, fresh) = withContext(Dispatchers.IO) { task() }
                        if (fresh) added++ else duplicates++
                        if (items.size == 1 && current == null) {
                            if (convert && book.type == "PDF") {
                                app.settings.edit { it[intPreferencesKey("reflow:"+book.id)] = 1 }
                                convertOnOpen = book.id
                            }
                            open(book)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        failed++
                        reason = when (e) {
                            is SecurityException -> "加密或无权读取"
                            is IllegalArgumentException, is IllegalStateException -> e.message ?: "无法识别格式"
                            else -> "文件损坏、空间不足或网络不可用"
                        }
                    }
                }
                messages.emit("新增 $added · 重复 $duplicates · 失败 $failed  $reason")
            } finally { status = "" }
        }
    }
    fun importFiles(uris: List<Uri>, convert: Boolean = false) = transfer(uris.map { uri ->
        suspend {
            val resolver = app.contentResolver
            val column = OpenableColumns.DISPLAY_NAME
            val name = resolver.query(uri, arrayOf(column), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: uri.lastPathSegment ?: "文档"
            resolver.openInputStream(uri)!!.use { importOne(name, it) }
        }
    }, convert)
    internal val transfers=NovelTransfer(app,viewModelScope) { name,stream-> importOne(name,stream).first }

    fun exportTxt(book:Book,uri:Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                require(book.type=="TXT")
                file(book.id).inputStream().use {input ->
                    checkNotNull(app.contentResolver.openOutputStream(uri,"wt")).use {input.copyTo(it)}
                }
                messages.emit("TXT 已另存")
            } catch(e:CancellationException){throw e}
            catch(_:Exception){messages.emit("另存失败，请检查保存位置")}
        }
    }
    internal val zPool=ZPool(app)
    internal val siteAccess=SiteAccess()
    internal fun downloadZ(url:String,agent:String,disposition:String?,mime:String?,
        accountId:String,cookies:android.webkit.CookieManager) = transfer(listOf(suspend {
        val session=client.newBuilder().followRedirects(false).retryOnConnectionFailure(false).build()
        var target=url
        var book:Pair<Book,Boolean>?=null
        for(step in 0..5){
            require(siteAccess.approve(target,true,accountId)){"下载地址未获授权"}
            val official=isZLink(target)
            val req=okhttp3.Request.Builder().url(target).header("User-Agent",agent)
            if(official) cookies.getCookie(target)?.let {req.header("Cookie",it)}
            session.newCall(req.build()).execute().use {r->
                if(official) r.headers("Set-Cookie").forEach {cookies.setCookie(target,it)}
                if(r.isRedirect){
                    val location=r.header("Location")?.takeIf { it.isNotBlank() } ?: error("缺少下载地址")
                    target=r.request.url.resolve(location)?.toString() ?: error("下载地址无效")
                }else{
                    require(r.code==200){"下载失败 HTTP "+r.code+"，请检查登录状态或额度"}
                    val type=r.header("Content-Type") ?: mime
                    val name=android.webkit.URLUtil.guessFileName(target,r.header("Content-Disposition") ?: disposition,type)
                    val source=r.body!!.source()
                    require(source.request(1) && isBookResponse(type,source.peek().readByteArray(minOf(source.buffer.size,512L)))){"返回的不是书籍，请检查登录、验证或下载额度"}
                    book=importOne(name,source.inputStream())
                    if(book?.second==true) withContext(NonCancellable+Dispatchers.Main.immediate) {
                        val before=zPool.active
                        zPool.record(accountId)
                        if(before!=zPool.active) messages.tryEmit("下次下载使用 "+zPool.current.label)
                    }
                }
            }
            if(book!=null) break
        }
        book ?: error("下载重定向次数过多")
    }))

    fun download(hit: Hit) = transfer(listOf(suspend {
        fetch(hit.url).use {
            val name = when (hit.format) {
                "PDF" -> hit.title + ".pdf"
                "EPUB" -> hit.title + ".epub"
                else -> hit.title
            }
            importOne(name, it.body!!.byteStream())
        }
    }))

    fun export(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                app.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { writer ->
                    notes.value.forEach {
                        writer.appendLine("## " + it.title + " · " + (it.page + 1))
                        writer.appendLine(if (it.bookmark) "书签" else "> " + it.quote.replace("\n", "\n> "))
                        writer.appendLine("\n" + it.thought + "\n")
                    }
                }
            }.onSuccess { messages.tryEmit("笔记已导出") }.onFailure { messages.tryEmit("导出失败") }
        }
    }
}
