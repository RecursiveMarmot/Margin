package com.recursivemarmot.margin

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.jsoup.Jsoup

internal fun novelLink(base:String,key:String,q:String)=base.toHttpUrl().newBuilder()
    .addQueryParameter(key,q).build().toString()

internal fun jinjiang(data:String):List<Hit> {
    val root=JSONObject(data)
    require(root.optInt("status")==200)
    val rows=root.getJSONArray("data")
    return (0 until rows.length()).mapNotNull {
        val r=rows.getJSONObject(it)
        val id=r.optLong("novelid")
        val title=r.optString("novelname").trim()
        val author=r.optString("authorname")
        if(id<=0 || title.isBlank()) null else Hit(title,"晋江文学城 · $author",
            "https://www.jjwxc.net/onebook.php?novelid=$id",author=author,availability="查看目录")
    }.distinctBy {it.url}
}

internal fun rankedNovels(html:String):List<Hit> {
    val rule=Regex("""https://www\.17k\.com/book/(\d+)\.html""")
    return Jsoup.parse(html,"https://www.17k.com/top/").select("a[href]:not(.book)").mapNotNull {
        val url=it.absUrl("href")
        val id=rule.matchEntire(url)?.groupValues?.get(1)
        val title=it.text().trim()
        if(id==null || title.isEmpty()) null else Hit(title,"17K 小说网 · 公开榜单",
            "https://www.17k.com/list/$id.html",availability="查看目录")
    }.distinctBy {it.url}.also {require(it.isNotEmpty())}
}

private fun novelPage(url:String)=fetch(url).use {
    val src=it.body!!.source()
    require(!src.request(2000000))
    src.readUtf8()
}

private val sites=listOf("无忧书城","晋江","飞卢","17K 榜单","经典小说")
private fun findTitles(id:Int,q:String):List<Hit> = when(id) {
    0 -> catalogMatches(serialPage(novelLink(libraryRoot+"search","q",q)),q)
    1 -> jinjiang(novelPage(novelLink("https://www.jjwxc.net/search/search_ajax.php?action=search&type=1&version=0&getfull=1","keywords",q)))
    2 -> falooBooks(serialPage(falooUrl(q)),q)
    3 -> rankedNovels(novelPage("https://www.17k.com/top/"))
    else -> classicsOnline+water120
}.filter {canonical(q) in canonical(it.title)}

@Composable
internal fun NovelSearch(vm:LibraryModel,back:()->Unit) {
    var selected by remember {mutableStateOf<TxtNovel?>(null)}
    var input by rememberSaveable {mutableStateOf("")}
    var term by rememberSaveable {mutableStateOf("")}
    var round by remember {mutableIntStateOf(0)}
    var mask by rememberSaveable {mutableIntStateOf(31)}
    var choices by remember {mutableStateOf(false)}
    val keyboard=LocalSoftwareKeyboardController.current
    val transfer=vm.transfers
    val matches=remember(term,round,mask){mutableStateListOf<TxtNovel>()}
    val blocked=remember(term,round,mask){mutableStateListOf<String>()}
    var checking by remember(term,round,mask){mutableStateOf(false)}
    var limit by remember(term,round,mask){mutableIntStateOf(6)}
    var more by remember(term,round,mask){mutableStateOf(false)}
    val rejected=remember(term,round,mask){mutableSetOf<String>()}
    fun search(q:String) {
        input=q
        term=q.trim().removeSurrounding("《","》")
        keyboard?.hide()
        round++
    }
    BackHandler {if(selected!=null) selected=null else back()}
    LaunchedEffect(term,round,mask,limit) {
        if(canonical(term).isEmpty()) return@LaunchedEffect
        checking=true
        blocked.clear()
        val permits=Semaphore(3)
        more=false
        try {
            coroutineScope {
                for(id in sites.indices.filter { mask and (1 shl it)!=0 }) launch {
                    val titles=try {
                        withContext(Dispatchers.IO){findTitles(id,term)}
                    } catch(e:CancellationException){throw e}
                    catch(_:Exception){blocked+=sites[id];return@launch}
                    if(titles.size>limit) more=true
                    for(hit in rankNovels(titles,term).take(limit)) {
                        if(matches.any {it.hit.url==hit.url} || hit.url in rejected) continue
                        try {
                            val ready=permits.withPermit {
                                withContext(Dispatchers.IO){verifyNovel(hit)}
                            }
                            matches+=ready
                        } catch(e:CancellationException){throw e}
                        catch(_:Exception){rejected+=hit.url}
                    }
                }
            }
        } finally {checking=false}
    }
    selected?.let { TxtSelection(vm,it){selected=null};return }
    heading("网文下载"){TextButton({choices=true}){Text("书源")};TextButton(back){Text("返回")}}
    if(choices) Panel("选择搜索站点",{choices=false}) {
        var m by remember {mutableIntStateOf(mask)}
        sites.forEachIndexed {i,s->
            val bit=1 shl i
            Row(verticalAlignment=Alignment.CenterVertically){
                Checkbox(m and bit!=0,{m=m xor bit})
                Text(s)
            }
        }
        Button({mask=m;choices=false},enabled=m!=0){Text("应用")}
    }
    field(input,"输入小说名，查找可下载正文",{input=it.take(80)}){search(input)}
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
        Text("仅显示通过正文抽检的书",Modifier.weight(1f),fontSize=13.sp,color=colors.onSurfaceVariant)
        Button({search(input)},enabled=canonical(input).isNotBlank()){Text("搜索")}
    }
    if(checking) LinearProgressIndicator(Modifier.fillMaxWidth())
    val sorted=rankNovels(matches.map {it.hit},term)
    key(term,round){
        LazyColumn(contentPadding=PaddingValues(18.dp)){
            transfer.active?.let { novel -> item {
                TextButton({selected=novel}){Text(novel.hit.title+" · "+transfer.info)}
            }}
            if(term.isEmpty()) item {
                Text("试试这些书名",fontWeight=FontWeight.Bold)
                listOf("光阴之外","仙逆","诡秘之主","剑来","凡人修仙传","西游记","红楼梦").forEach {q->
                    TextButton({search(q)},Modifier.fillMaxWidth()){Text(q,Modifier.weight(1f));Text("搜索 ›")}
                }
            } else item {
                Text(if(checking) "核验目录和正文中 · 已找到 "+sorted.size+" 本"
                    else if(sorted.isEmpty()) "未找到通过下载验证的小说" else "可下载 · "+sorted.size+" 本",
                    color=colors.primary)
                if(blocked.isNotEmpty()) Text("暂不可用："+blocked.joinToString("、"),fontSize=13.sp)
            }
            items(sorted,key={it.url}){h->
                val entry=matches.first {it.hit.url==h.url}
                CatalogRow(h.copy(format="TXT",info=listOf(entry.source,h.author).filter {it.isNotBlank()}.joinToString(" · ")+" · 目录 "+entry.rows.size+" 项"),1,false){selected=entry}
            }
            if(more && !checking) item {TextButton({limit+=6}){Text("继续核验更多作品")}}
        }
    }
}

@Composable
internal fun TxtSelection(vm:LibraryModel,novel:TxtNovel,back:()->Unit) {
    val rows=novel.rows
    val t=vm.transfers
    val same=t.active?.hit?.url==novel.hit.url
    var preview by rememberSaveable {mutableIntStateOf(-1)}
    val saved by produceState(false,t.revision>0,novel.hit.url){
        value=withContext(Dispatchers.IO){catalogFile(t.folder,novel).exists()}
    }
    var pinned by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    var error by remember {mutableStateOf(false)}
    val chapterList=rememberLazyListState()
    if(preview in rows.indices){
        ChapterPreview(novel,t,preview,{preview=it}){preview=-1}
        return
    }
    var first by remember {mutableStateOf(if(same) (t.range.first+1).toString() else "1")}
    var last by remember {mutableStateOf(if(same) (t.range.last+1).toString() else rows.size.toString())}
    val a=first.toIntOrNull() ?: 0
    val b=last.toIntOrNull() ?: 0
    val valid=a in 1..rows.size && b in a..rows.size
    var picking by rememberSaveable {mutableStateOf("")}
    val picker=rememberLauncherForActivityResult(CreateDocument("text/plain")){ uri->
        if(uri!=null) t.completed.firstOrNull {it.id==picking}?.let {vm.exportTxt(it,uri)}
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        TextButton(back){Text("返回")}
        Text(novel.hit.title,Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold,maxLines=2)
        Text(novel.source,Modifier.padding(end=12.dp),fontSize=12.sp)
    }
    Column(Modifier.padding(horizontal=16.dp)){
        Text("目录 "+rows.size+" 项 · 按列表序号下载",color=colors.primary)
        if(dynamicBook(novel.hit.url)) Text(remember(rows){serialNotice(rows)},fontSize=13.sp)
        TextButton(enabled=!saved && !pinned && !(same && t.running),onClick={
            scope.launch {
                error=runCatching {withContext(Dispatchers.IO){saveCatalog(t.folder,novel)}}.isFailure
                pinned=!error
            }
        }){Text(if(error)"保存失败，重试" else if(saved || pinned || same && t.running)"已加入书架" else "＋ 加入书架")}

        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(first,{first=it.filter(Char::isDigit).take(6)},Modifier.weight(1f),singleLine=true,label={Text("起始序号")})
            OutlinedTextField(last,{last=it.filter(Char::isDigit).take(6)},Modifier.weight(1f),singleLine=true,label={Text("结束序号")})
        }
        Row {
            TextButton({first="1";last=rows.size.toString()}){Text("全部目录")}
            TextButton({first="1";last=minOf(rows.size,10).toString()}){Text("前 10 章")}
            TextButton({first="1";last="1"}){Text("第一章")}
        }
        if(same){
            Text(t.info,color=colors.primary)
            if(t.failures.isNotEmpty()) Text("失败序号 "+t.failures.take(10).joinToString("、"))
            if(t.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if(t.running) TextButton(t::stop){Text(if(same) "暂停" else "暂停其他下载")}
        else Button({t.launchDownload(novel,a-1..b-1)},Modifier.fillMaxWidth(),enabled=valid){
            Text(if(!valid)"请检查范围" else if(same && t.range==(a-1..b-1) && t.completed.isEmpty()) "继续下载并补缺" else "下载 TXT 并导入 · "+(b-a+1)+" 章")
        }
    }
    LazyColumn(Modifier.fillMaxWidth(),state=chapterList,contentPadding=PaddingValues(16.dp)) {
        if(same) items(t.completed){book->
            Text(book.title)
            Row {
                TextButton({vm.open(book)}){Text("本地阅读")}
                TextButton({picking=book.id;picker.launch(book.fileName)}){Text("另存 TXT 到手机")}
            }
        }
        item {Text("点击章名试读 · 下载后可离线打开",fontSize=13.sp)}
        itemsIndexed(rows){i,ch->
            val local by produceState(false,t.revision,i){
                value=withContext(Dispatchers.IO){t.part(novel,i).isFile}
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("${i+1}   ${ch.title}",Modifier.weight(1f).clickable {preview=i}.padding(vertical=15.dp))
                if(local) TextButton({preview=i}){Text("已下载")}
                else TextButton({t.launchDownload(novel,i..i,false)},enabled=!t.running){Text("下载")}
            }
            HorizontalDivider(color=colors.outlineVariant)
        }
    }
}
