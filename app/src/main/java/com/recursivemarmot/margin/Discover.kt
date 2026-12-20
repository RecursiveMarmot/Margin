package com.recursivemarmot.margin

import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.launch
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.intPreferencesKey

@Composable
fun Discover(vm:LibraryModel) {
    val x=vm.explorer
    val ctx=LocalContext.current
    val keyboard=LocalSoftwareKeyboardController.current
    val prefs by vm.options.collectAsState()
    val free=prefs[intPreferencesKey("freeOnly")]==1
    val books by vm.books.collectAsState()
    var language by rememberSaveable { mutableIntStateOf(0) }
    var format by rememberSaveable { mutableIntStateOf(0) }
    var consent by remember { mutableStateOf(false) }
    var filters by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<List<Hit>?>(null) }
    var download by remember { mutableStateOf<Hit?>(null) }
    var shelf by rememberSaveable { mutableIntStateOf(0) }
    val query=x.query
    val direct="://" in query
    val formats=listOf("全部格式","PDF","EPUB")
    val languages=listOf("不限语言","中文","英文")
    val history=prefs[stringPreferencesKey("recentSearch")].orEmpty().lines().filter { it.isNotBlank() }
    fun submit() {
        val query=x.query
        val direct="://" in query
        if(!direct) vm.searchHistory(query)
        keyboard?.hide()
        if(x.smart && !direct && !isIsbn(query) && query.isNotBlank()) consent=true else x.prepare()
    }
    fun open(link:String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(link))) }
            .onFailure { vm.messages.tryEmit("没有可用的浏览器") }
    }
    val home=query.isBlank() && x.category==0
    val base=when {
        home -> when(shelf) {
            1 -> chinese("")
            2 -> literature("").filter { matchesLanguage(it,1) }
            3 -> literature("").filter { matchesLanguage(it,2) }
            else -> literature("")+chinese("")
        }
        query.isNotBlank() -> x.hits
        x.category==7 -> literature("")
        x.category==6 -> chinese("")
        else -> emptyList()
    }
    val visible=if(direct) base else filtered(base,free).filter {
        (format==0 || it.format==formats[format]) && matchesLanguage(it,language)
    }
    val groups=groupWorks(visible,x.terms,x.plan)
    val local=if(x.terms.isEmpty()) emptyList() else books.filter { book ->
        x.terms.any { canonical(it).isNotBlank() && canonical(it) in canonical(book.title) }
    }
    val order=listOf(0,7,6,1,2,3,4,5,8,9,10,11)
    fun source(id:Int)=if(id==0) "全部书源" else providers[id-1]
    val focus=LocalFocusManager.current
    var novels by rememberSaveable { mutableStateOf(false) }
    if(novels) {
        NovelSearch(vm) {novels=false}
        return
    }
    heading("搜索") {
        if(query.isBlank() && !x.busy) TextButton({novels=true}) { Text("网文") }
        if(x.busy) TextButton(x::stop) { Text("停止") }
        else if(query.isNotBlank()) TextButton({ x.clear(); x.query=""; x.category=0; focus.clearFocus() }) { Text("取消") }
        if(!direct && !x.busy) IsbnReader(vm) { x.clear(); x.query=it; x.category=0; submit() }
        if(!direct) action(Icons.Outlined.Tune,"筛选书源、语言与格式") { filters=true }
    }
    field(query,if(x.smart) "描述书名、作者或想读的主题" else "书名、作者、ISBN 或文件链接",
        {x.clear(); x.query=it.take(2048)},::submit)
    Row(Modifier.fillMaxWidth().padding(start=18.dp,end=12.dp,top=8.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        if(!direct) {
            FilterChip(x.smart,{ x.clear();x.smart=!x.smart },label={ Text("智能搜索") },
                leadingIcon={ Icon(Icons.Outlined.AutoAwesome,null,Modifier.size(16.dp)) })
            FilterChip(free,{vm.set("freeOnly",if(free) 0 else 1)},label={ Text("免费下载") })
        }
        Spacer(Modifier.weight(1f))
        Button(::submit,enabled=query.isNotBlank() && !x.busy) { Text(if(direct) "打开" else "搜索") }
    }
    if(!direct && x.category+format+language>0) {
        TextButton({filters=true},Modifier.padding(horizontal=12.dp)) {
            Text(listOf(source(x.category),languages[language],formats[format]).joinToString(" · ")+"  ›")
        }
    }
    if(filters) Panel("搜索筛选",{ filters=false }) {
        var lang by remember { mutableIntStateOf(language) }
        var fmt by remember { mutableIntStateOf(format) }
        var src by remember { mutableIntStateOf(x.category) }
        Text("语言",fontWeight=FontWeight.Bold)
        Segment(languages,lang) {lang=it}
        Text("格式",fontWeight=FontWeight.Bold)
        Segment(formats,fmt) {fmt=it}
        Text("书源",fontWeight=FontWeight.Bold)
        Group {
            order.chunked(2).forEach { pair ->
                Row {
                    pair.forEach { id ->
                        Row(Modifier.weight(1f).clickable { src=id }.padding(horizontal=10.dp,vertical=15.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Icon(if(id==src) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                null,Modifier.size(18.dp),tint=if(id==src) colors.primary else colors.onSurfaceVariant)
                            Text(source(id),Modifier.padding(start=6.dp),fontSize=14.sp)
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            TextButton({lang=0;fmt=0;src=0}) { Text("重置") }
            Button({
                language=lang;format=fmt;filters=false
                if(src!=x.category) {
                    x.clear(); x.category=src
                    if(query.isNotBlank()) submit()
                }
            },Modifier.weight(1f)) { Text("应用筛选") }
        }
    }
    if(query.isNotBlank() && x.status.isBlank() && !x.busy && x.draft==null) {
        Text(if(x.smart) "点搜索确认智能检索计划" else "点搜索或按键盘搜索键查看结果",
            Modifier.padding(horizontal=20.dp,vertical=8.dp),fontSize=13.sp,color=colors.onSurfaceVariant)
    }
    if(x.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    key(x.terms,x.category,language,format,free,shelf) {
        LazyColumn(contentPadding=PaddingValues(horizontal=20.dp,vertical=8.dp)) {
            if(query.isNotBlank() && x.status.isEmpty() && !x.busy && x.draft==null) {
                items(suggestions(query,history,books.map {it.title})) { q ->
                    Entry(Icons.Outlined.Search,q) { x.clear(); x.query=q; submit() }
                }
            }
            if(home) item {
                if(history.isNotEmpty()) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("最近搜索",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                        TextButton({ vm.searchHistory(null) }) { Text("清空") }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        history.forEach { q -> AssistChip({ x.clear(); x.query=q; submit() },{Text(q.take(32))}) }
                    }
                }
                if(x.smart) {
                    Text("试着这样问",fontWeight=FontWeight.Bold,fontSize=18.sp)
                    Entry(Icons.Outlined.AutoAwesome,"格雷厄姆写的《聪明的投资者》英文原著") {
                        x.clear();x.query="格雷厄姆写的《聪明的投资者》英文原著";submit()
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("探索书目",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=22.sp)
                    TextButton({filters=true}) { Text("${providers.size} 个书源 ›") }
                }
                Segment(listOf("精选","财经","国学","外文"),shelf) {shelf=it}
                if(shelf==0 && !free && format+language==0 && !x.smart && history.isEmpty()) {
                    Text("常用搜索",Modifier.padding(top=16.dp),fontWeight=FontWeight.SemiBold)
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        listOf("证券分析","聪明的投资者","穷查理宝典","Pride and Prejudice","红楼梦").forEach { q ->
                            AssistChip({x.clear();x.query=q;submit()},{Text(q)})
                        }
                    }
                }
                Text("可浏览 "+groups.size+" 项",Modifier.padding(top=16.dp,bottom=6.dp),
                    color=colors.onSurfaceVariant,fontSize=13.sp)
                if(groups.isEmpty()) TextButton({filters=true}) { Text("无匹配书目，调整筛选") }
            }
            if (x.status.isNotEmpty()) item {
                Text(x.status+"  ·  "+groups.size+" 组",color=colors.onSurfaceVariant,fontSize=13.sp)
                if(x.plan!=null) Text(x.terms.joinToString(" / "),color=colors.primary,fontSize=13.sp)
            }
            if (local.isNotEmpty()) items(local) { book ->
                TextButton({vm.open(book)}) { Text("已在书架  ·  "+book.title+"  →") }
            }
            if(!x.busy && groups.isEmpty() && x.status.isNotEmpty() && !direct) item {
                Text(if(free || format+language>0) "没有符合筛选条件的结果，可放宽条件。" else "未找到结果，试试原名或作者。",Modifier.padding(vertical=16.dp))
            }
            items(groups,key={it.first().url}) { group ->
                val h=group.first()
                val related=isDerivative(h,x.terms) || (x.terms.isNotEmpty() && relevance(h,x.terms,x.plan)<60)
                CatalogRow(h,group.size,related) {details=group}
            }
            if(x.failed.isNotEmpty()) item {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    x.failed.forEach { id -> TextButton({ x.load(id,true) },enabled=!x.busy) { Text(providers[id]+" · "+x.failures[id].orEmpty()+" 重试") } }
                }
            }
            if (!direct && !free && query.isNotBlank() && x.category in listOf(0,6,7)) item {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    domesticLinks(query.trim()).forEach { (name,url) -> TextButton({open(url)}) { Text("$name ↗") } }
                }
            }
            if(x.more.isNotEmpty()) item {
                Text("继续查找",Modifier.padding(top=20.dp),fontFamily=FontFamily.Serif,fontSize=18.sp)
                x.more.sorted().forEach { id ->
                    TextButton({x.load(id,false)},enabled=!x.busy) { Text(providers[id]+" · 加载下一页") }
                }
            }
        }
    }
    if(consent) AlertDialog(onDismissRequest={consent=false},title={Text("使用已配置的模型？")},
        text={Text("将发送当前搜索词。确认检索计划后，最多发送 12 条公开候选的标题和来源用于排序。两步各最多重试一次，可能计费。模型不可用时退回普通搜索。")},
        confirmButton={TextButton({consent=false;x.prepare()}) { Text("生成计划") }},
        dismissButton={TextButton({consent=false}) { Text("取消") }})
    x.draft?.let { plan ->
        AlertDialog(onDismissRequest={x.clear()},title={Text("确认检索计划")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("保留原始搜索词 · 作者与版本用于排序")
                @Composable fun edit(label:String,value:String,update:(String)->Plan) {
                    OutlinedTextField(value,{x.draft=update(it.take(100))},label={Text(label)},singleLine=true)
                }
                edit("主要检索词",plan.title){plan.copy(title=it)}
                edit("另一语言书名",plan.alias){plan.copy(alias=it)}
                edit("作者",plan.author){plan.copy(author=it)}
                edit("版本",plan.edition){plan.copy(edition=it)}
                choices(listOf("不限语言","中文","英文"),listOf("","zh","en").indexOf(plan.language)) {
                    x.draft=plan.copy(language=listOf("","zh","en")[it])
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(plan.original,{ x.draft=plan.copy(original=it) })
                    Text("优先原著")
                }
                val kinds=listOf("book","literature","paper","report")
                if(x.category==0) choices(listOf("图书","文学","论文","报告"),kinds.indexOf(plan.kind)) {
                    x.draft=plan.copy(kind=kinds[it])
                }
            }
        },confirmButton={TextButton({x.start(plan)},enabled=plan.title.isNotBlank() && "://" !in plan.title+plan.alias) { Text("开始检索") }},
            dismissButton={TextButton({x.clear()}){Text("取消")}})
    }
    details?.let { group ->
        Panel(group.first().title,{details=null}) {
                if(group.size>1) Text("同名条目可能来自不同版次，请核对作者和来源。")
                group.forEach { h ->
                    HorizontalDivider(color=colors.outlineVariant)
                    Text(h.title,Modifier.padding(top=12.dp),fontWeight=FontWeight.Bold)
                    Text(h.info)
                    Text(access(h),color=colors.primary,fontSize=13.sp)
                    if(h.author.isNotBlank()) TextButton({
                        details=null; x.clear(); x.query=h.author; x.category=0; submit()
                    }) { Text("搜索作者 · "+h.author) }
                    var check by remember(h.url) { mutableStateOf("") }
                    val scope=rememberCoroutineScope()
                    TextButton({
                        check="核验中…"
                        scope.launch { check=try { verifyResource(h) } catch (_:IllegalArgumentException) { "仅支持 HTTPS 链接" } }
                    },enabled=check!="核验中…") { Text(check.ifEmpty { "验证链接" }) }
                    Text(Uri.parse(h.url).host.orEmpty(),color=colors.onSurfaceVariant,fontSize=13.sp)
                    TextButton({if(h.format==null) open(h.url) else {details=null;download=h}}) {
                        Text(when(h.format){ null->"查看来源 ↗"; "下载"->"下载文件";else->"下载 "+h.format })
                    }
                }
        }
    }
    download?.let { hit ->
        AlertDialog(onDismissRequest={download=null},title={Text("下载并加入书架？")},
            text={Text(hit.title+"\n"+Uri.parse(hit.url).host+"\n大小未知 · 最大 256 MiB，请确认有权下载。")},
            confirmButton={TextButton({vm.download(hit);download=null},enabled=vm.status.isEmpty()){Text("下载")}},
            dismissButton={TextButton({download=null}){Text("取消")}})
    }
}
