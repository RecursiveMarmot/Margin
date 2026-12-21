package com.recursivemarmot.margin

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    var volumeTurn: ((Int)->Unit)? = null
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val direction = when(event.keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> -1
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            else -> 0
        }
        val turn = volumeTurn
        if(direction!=0 && turn!=null) {
            if(event.action==android.view.KeyEvent.ACTION_DOWN && event.repeatCount==0) turn(direction)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(applicationContext)
        enableEdgeToEdge()
        setContent { Home(viewModel()) }
    }
}

val colors @Composable get() = MaterialTheme.colorScheme

@Composable
fun action(icon: ImageVector, label: String, click: () -> Unit) {
    IconButton(onClick = click) { Icon(icon, label) }
}

@Composable
fun heading(title: String, tools: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, top = 8.dp, end = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 32.sp, letterSpacing=(-.7).sp, fontWeight = FontWeight.Bold)
        tools()
    }
}

@Composable
fun field(value: String, hint: String, change: (String) -> Unit, submit: (() -> Unit)? = null) {
    TextField(value, change, Modifier.fillMaxWidth().padding(horizontal = 18.dp),
        singleLine = true, placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = { if (value.isNotEmpty()) action(Icons.Outlined.Close,"清空") { change("") } },
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent, focusedContainerColor = colors.surfaceVariant,
            unfocusedContainerColor = colors.surfaceVariant),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit?.invoke() }))
}

@Composable
fun choices(labels: List<String>, value: Int, choose: (Int) -> Unit) {
    if (labels.size <= 4 && labels.all { it.length <= 6 }) {
        Box(Modifier.padding(horizontal=16.dp,vertical=8.dp)) { Segment(labels,value,choose) }
    } else {
        LazyRow(contentPadding=PaddingValues(horizontal=18.dp,vertical=10.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            items(labels.size) { i ->
                val active = i==value
                Surface(onClick={ choose(i) },shape=RoundedCornerShape(24.dp),
                    color=if(active) colors.onSurface else colors.surfaceVariant,
                    contentColor=if(active) colors.surface else colors.onSurface) {
                    Text(labels[i],Modifier.padding(horizontal=16.dp,vertical=10.dp),fontSize=14.sp)
                }
            }
        }
    }
}

@Composable
fun Home(vm: LibraryModel) {
    val options by vm.options.collectAsState()
    val mode = options[intPreferencesKey("theme")] ?: 0
    val night = if (mode == 0) isSystemInDarkTheme() else mode == 2
    val activity = LocalContext.current as ComponentActivity
    SideEffect {
        val window = activity.window
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }
    val bg = if (night) Color(0xff111113) else Color(0xfff6f5f3)
    val palette = if (night) darkColorScheme(background=bg,surface=Color(0xff222125),
        primary=Color(0xffffb495),onPrimary=Color(0xff44192a),onSurface=Color(0xfff5f2ee),
        onBackground=Color(0xfff5f2ee),surfaceVariant=Color(0xff302f34),onSurfaceVariant=Color(0xffbbb7bf),
        outlineVariant=Color(0xff403e44),primaryContainer=Color(0xff543044),onPrimaryContainer=Color(0xffffd8c9))
    else lightColorScheme(background=bg,surface=Color.White,primary=Color(0xff913950),
        onPrimary=Color.White,onSurface=Color(0xff201e21),onBackground=Color(0xff201e21),
        surfaceVariant=Color(0xffeae8e8),onSurfaceVariant=Color(0xff69656a),outlineVariant=Color(0xffdedbdc),
        primaryContainer=Color(0xffffe2d5),onPrimaryContainer=Color(0xff571e34))
    MaterialTheme(colorScheme=palette,shapes=Shapes(small=RoundedCornerShape(12.dp),
        medium=RoundedCornerShape(16.dp),large=RoundedCornerShape(22.dp),extraLarge=RoundedCornerShape(28.dp))) {
        DomainPrompt(vm.siteAccess)
        val bar = remember { SnackbarHostState() }
        LaunchedEffect(vm) { vm.messages.collect { bar.showSnackbar(it) } }
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val tabs = listOf("书架","搜索","设置")
        val icons = listOf(Icons.Outlined.LibraryBooks, Icons.Outlined.Search, Icons.Outlined.Settings)
        val books by vm.books.collectAsState()
        val notes by vm.notes.collectAsState()
        val current = vm.current
        val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { vm.importFiles(it) }
        val convertPicker = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
        ) { uri -> if (uri != null) vm.importFiles(listOf(uri),convert = true) }
        var importing by rememberSaveable { mutableStateOf(false) }
        if (importing) Panel("导入书籍",{ importing=false }) {
            Group {
                Entry(Icons.Outlined.FolderOpen,"从设备导入","PDF、EPUB、Word、TXT · 支持多选") {
                    importing=false
                    picker.launch(arrayOf("*/*"))
                }
                HorizontalDivider(color=colors.outlineVariant)
                Entry(Icons.Outlined.DocumentScanner,"导入并转换 PDF","保留原件，在本机识别文字并重新分页") {
                    importing=false
                    convertPicker.launch(arrayOf("application/pdf"))
                }
            }
        }
        BackHandler(current == null && tab != 0) { tab = 0 }
        val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        Scaffold(snackbarHost = { SnackbarHost(bar) }, bottomBar = {
            Column {
                if (vm.status.isNotEmpty()) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(vm.status, Modifier.padding(12.dp))
                }
                if (current == null) {
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(Modifier.fillMaxWidth().background(colors.surface).navigationBarsPadding()) {
                        tabs.forEachIndexed { i, name ->
                            val tint = if (tab == i) colors.primary else colors.onSurfaceVariant
                            Column(Modifier.weight(1f).clickable { tab = i }.padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(icons[i], null, modifier=Modifier.size(25.dp), tint = tint)
                                Text(name, color = tint, fontSize = 12.sp,fontWeight=if(tab==i) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).navigationBarsPadding().imePadding()) {
                if (current != null) key(current.id) {
                    Reader(vm, current, notes.filter { it.book == current.id }, night, options)
                } else holder.SaveableStateProvider(tab) {
                    when (tab) {
                        0 -> Shelf(vm, books) { importing = true }
                        1 -> Discover(vm)
                        else -> Settings(vm, mode)
                    }
                }
            }
        }
    }
}

internal fun shelfColumns(value:Int?)=value?.takeIf { it in 1..4 } ?: 3

private val sortLabels=listOf("最近","新入","进度","书名","格式")

private data class ShelfItem(val book:Book?=null,val novel:TxtNovel?=null) {
    val id=book?.id ?: "novel:"+novel!!.hit.url
    val title=book?.title ?: novel!!.hit.title
    val type=book?.type ?: "网文"
    val progress=if(book==null || book.opened==0L) 0f else book.fraction()
}

private fun Book.fraction()=((page+1f)/total.coerceAtLeast(1)).coerceIn(0f,1f)

@Composable
private fun ContinueBook(book:Book,vm:LibraryModel) {
    val fraction=book.fraction()
    Surface(onClick={vm.open(book)},color=colors.surface,shape=RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Box(Modifier.width(34.dp)){ShelfCover(book.id,book.title,book.type,vm.file(book.id),true)}
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(book.title,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    Text("继续阅读",fontSize=12.sp,lineHeight=16.sp,color=colors.primary)
                    LinearProgressIndicator(progress={fraction},modifier=Modifier.weight(1f).height(3.dp),
                        trackColor=colors.outlineVariant)
                    Text("${(fraction*100).toInt()}%",fontSize=12.sp,lineHeight=16.sp,color=colors.onSurfaceVariant)
                }
            }
            Icon(Icons.Outlined.ChevronRight,null,Modifier.size(19.dp),tint=colors.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Shelf(vm: LibraryModel, books: List<Book>, pick: () -> Unit) {
    var exportId by rememberSaveable { mutableStateOf("") }
    val txtPicker=rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        if(uri!=null) books.firstOrNull {it.id==exportId}?.let {vm.exportTxt(it,uri)}
    }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(false) }
    var favorites by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Book?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val options by vm.options.collectAsState()
    val columns=shelfColumns(options[intPreferencesKey("shelfColumns")])
    val ordering=options[intPreferencesKey("shelfOrder")]?.takeIf { it in sortLabels.indices } ?: 0
    var arrange by remember { mutableStateOf(false) }
    val recent = books.maxByOrNull { it.opened }?.takeIf { it.opened>0 && !filter && !favorites }
    BackHandler(filter || favorites) {
        if(filter) { filter=false; query="" } else favorites=false
    }
    var serial by remember {mutableStateOf<TxtNovel?>(null)}
    serial?.let {
        BackHandler {serial=null}
        TxtSelection(vm,it){serial=null}
        return
    }
    val catalogs by produceState(emptyList<TxtNovel>(),serial==null,vm.transfers.running){
        value=withContext(Dispatchers.IO){readCatalogs(vm.transfers.folder)}
    }
    val visible=remember(books,catalogs,query,favorites,ordering) {
        val rows=buildList {
            books.filter { (!favorites || it.favorite) && (it.title.contains(query,true) ||
                it.fileName.contains(query,true)) }.forEach { add(ShelfItem(book=it)) }
            if(!favorites) catalogs.distinctBy { it.hit.url }.filter { it.hit.title.contains(query,true) }
                .forEach { add(ShelfItem(novel=it)) }
        }
        when(ordering){
            1 -> rows.sortedByDescending { it.book?.added ?: 0L }
            2 -> rows.sortedByDescending { it.progress }
            3 -> rows.sortedBy { it.title.lowercase() }
            4 -> rows.sortedBy { it.type }
            else -> rows.sortedByDescending { it.book?.opened ?: 0L }
        }
    }
    val grid=rememberLazyGridState()
    val empty=books.isEmpty() && catalogs.isEmpty()
    Row(Modifier.fillMaxWidth().padding(start=18.dp,end=6.dp,top=4.dp,bottom=4.dp),
        verticalAlignment=Alignment.CenterVertically){
        Text("书架",fontSize=26.sp,fontWeight=FontWeight.Bold)
        Text("  "+visible.size,Modifier.weight(1f),color=colors.onSurfaceVariant,fontSize=14.sp)
        action(if(filter) Icons.Outlined.Close else Icons.Outlined.Search,"搜索书架") { filter=!filter; query="" }
        TextButton({arrange=true},contentPadding=PaddingValues(horizontal=6.dp)) {
            Icon(if(columns==1) Icons.Outlined.ViewList else Icons.Outlined.GridView,"书架布局",Modifier.size(19.dp))
            Text(" ${columns}列",fontSize=14.sp)
        }
        TextButton(pick,contentPadding=PaddingValues(horizontal=8.dp)){
            Icon(Icons.Outlined.Add,null,Modifier.size(20.dp))
            Text("导入",fontSize=14.sp)
        }
    }
    if(filter) field(query,"搜索书名或文件名",{query=it})
    if(arrange) Panel("书架布局",{arrange=false}){
        Segment(listOf("1列","2列","3列","4列"),columns-1){
            vm.set("shelfColumns",it+1)
            arrange=false
        }
        Text("一列显示详细列表，二至四列显示封面。",fontSize=13.sp,color=colors.onSurfaceVariant)
    }
    if(!empty) Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),
        verticalAlignment=Alignment.CenterVertically){
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())){
            sortLabels.forEachIndexed { i,label ->
                val active=i==ordering
                Column(Modifier.selectable(active,onClick={ vm.set("shelfOrder",i) })
                    .widthIn(min=50.dp).heightIn(min=44.dp).padding(horizontal=10.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    Text(label,fontSize=15.sp,fontWeight=if(active) FontWeight.Bold else FontWeight.Normal,
                        color=if(active) colors.primary else colors.onSurfaceVariant)
                    Spacer(Modifier.padding(top=4.dp).size(16.dp,2.dp)
                        .background(if(active) colors.primary else Color.Transparent,RoundedCornerShape(2.dp)))
                }
            }
        }
        IconToggleButton(favorites,{favorites=it}){
            Icon(if(favorites) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                if(favorites) "显示全部" else "只看收藏")
        }
    }
    // Keep the user's scroll anchor across layout switches and opening the reader.
    var previousSort by rememberSaveable {mutableIntStateOf(ordering)}
    LaunchedEffect(ordering,query,favorites){
        if(previousSort!=ordering || query.isNotEmpty() || favorites) grid.scrollToItem(0)
        previousSort=ordering
    }
    LazyVerticalGrid(GridCells.Fixed(columns),state=grid,
        contentPadding=PaddingValues(start=18.dp,end=18.dp,top=6.dp,bottom=20.dp),
        horizontalArrangement=Arrangement.spacedBy(if(columns==4) 10.dp else 16.dp),
        verticalArrangement=Arrangement.spacedBy(if(columns==1) 8.dp else 18.dp)){
        if(recent!=null) item(key="continue",span={GridItemSpan(maxLineSpan)}){ContinueBook(recent,vm)}
        if(visible.isEmpty()) item(span={GridItemSpan(maxLineSpan)}){
            Column(Modifier.fillMaxWidth().padding(vertical=52.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Icon(Icons.Outlined.LibraryBooks,null,Modifier.size(48.dp),tint=colors.primary)
                Text(when {empty->"把第一本书放进 Margin";favorites->"没有符合条件的收藏";else->"没有找到这本书"},
                    Modifier.padding(14.dp),fontWeight=FontWeight.Bold,fontSize=19.sp)
                if(empty) Button(pick){Text("导入书籍")}
                else TextButton({favorites=false;query="";filter=false}){Text("查看全部藏书")}
            }
        }
        items(visible,key={it.id}) { entry ->
            val book=entry.book
            val click:()->Unit={if(book!=null) vm.open(book) else serial=entry.novel}
            val open=if(book==null) Modifier.clickable(onClick=click)
                else Modifier.combinedClickable(onClick=click,onLongClick={selected=book})
            val caption=(if(book?.favorite==true) "★ " else "")+entry.title
            val downloading=book==null && vm.transfers.running && vm.transfers.active?.hit?.url==entry.novel?.hit?.url
            val detail=when{
                downloading -> "下载中"
                book==null -> "网文 · ${entry.novel!!.rows.size} 章"
                book.opened==0L -> "${book.type} · 未读"
                else -> "${book.type} · 已读 ${(entry.progress*100).toInt()}%"
            }
            if(columns==1) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(colors.surface).then(open).padding(10.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                Box(Modifier.width(48.dp)){ShelfCover(entry.id,entry.title,entry.type,book?.let {vm.file(it.id)},true)}
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    Text(caption,maxLines=2,fontWeight=FontWeight.SemiBold,overflow=TextOverflow.Ellipsis)
                    Text(detail,fontSize=13.sp,color=colors.onSurfaceVariant)
                }
                if(book!=null) action(Icons.Outlined.MoreHoriz,"管理书籍"){selected=book}
                else Icon(Icons.Outlined.ChevronRight,null)
            } else Column(open){
                ShelfCover(entry.id,entry.title,entry.type,book?.let {vm.file(it.id)})
                Text(if(downloading)"下载中 · $caption" else caption,Modifier.padding(top=7.dp),
                    maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium,
                    fontSize=if(columns==4) 12.sp else 14.sp,lineHeight=18.sp)
            }
        }
    }
    selected?.let { book ->
        val close = { selected = null; confirm = false }
        if (!confirm) Panel(book.title,close) {
            Group {
                if(book.type=="TXT") TextButton({exportId=book.id;txtPicker.launch(book.fileName);close()}){Text("另存 TXT 到手机")}
                Entry(Icons.Outlined.PlayArrow,"打开书籍") { close(); vm.open(book) }
                Entry(Icons.Outlined.Star,if(book.favorite) "取消收藏" else "加入收藏") { vm.star(book); close() }
                Entry(Icons.Outlined.DeleteOutline,"移出书架") { confirm=true }
            }
        } else AlertDialog(onDismissRequest=close,title={ Text("移出书架？") },
            text={ Text("将移除本机副本和识别缓存，保留笔记与外部原件。") },
            confirmButton={ TextButton({ vm.remove(book); close() }) { Text("确认移除",color=colors.error) } },
            dismissButton={ TextButton(close) { Text("取消") } })
    }
}

@Composable
fun Settings(vm: LibraryModel, mode: Int) {
    var detail by rememberSaveable { mutableIntStateOf(0) }
    val export = rememberLauncherForActivityResult(CreateDocument("text/markdown")) { it?.let(vm::export) }
    val prefs by vm.options.collectAsState()
    fun number(key:String,default:Int=0) = prefs[intPreferencesKey(key)] ?: default
    heading("设置")
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=8.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("外观",fontWeight=FontWeight.SemiBold,fontSize=19.sp)
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            listOf("跟随系统","日间","夜间").forEachIndexed { i,label ->
                Surface(onClick={vm.set("theme",i)},modifier=Modifier.weight(1f),shape=RoundedCornerShape(18.dp),
                    border=BorderStroke(if(mode==i) 2.dp else .5.dp,if(mode==i) colors.primary else colors.outlineVariant)) {
                    Column(Modifier.padding(10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(68.dp).clip(RoundedCornerShape(10.dp))) {
                            Row {
                                val halves=if(i==0) listOf(false,true) else listOf(i==2)
                                halves.forEach { dark ->
                                    Box(Modifier.weight(1f).fillMaxHeight().background(if(dark) Color(0xff252327) else Color(0xfff6efe1)))
                                }
                            }
                            Text("Aa",Modifier.align(Alignment.Center),fontSize=27.sp,fontFamily=FontFamily.Serif,
                                color=if(i==2) Color.White else if(i==1) Color(0xff292429) else Color(0xffd17252))
                        }
                        Text(label,Modifier.padding(top=8.dp),fontSize=13.sp,fontWeight=FontWeight.Medium)
                        Icon(if(mode==i) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            null,Modifier.padding(top=4.dp).size(18.dp),tint=if(mode==i) colors.primary else colors.outlineVariant)
                    }
                }
            }
        }
        Text("阅读",Modifier.padding(top=6.dp),fontWeight=FontWeight.SemiBold,fontSize=19.sp)
        Group {
            Entry(Icons.Outlined.TextFields,"文字与纸张",paperNames.getOrElse(number("paper")){"暖纸"}+
                " · "+number("size",19)+" 号") { detail=4 }
            HorizontalDivider(Modifier.padding(start=50.dp),color=colors.outlineVariant)
            Entry(Icons.Outlined.TouchApp,"翻页与手势") { detail=2 }
        }
        Text("搜索与助手",Modifier.padding(top=6.dp),fontWeight=FontWeight.SemiBold,fontSize=19.sp)
        Group {
            ToggleRow("仅显示免费下载",number("freeOnly")==1) { vm.set("freeOnly",if(it) 1 else 0) }
            HorizontalDivider(Modifier.padding(start=16.dp),color=colors.outlineVariant)
            Entry(Icons.Outlined.AutoAwesome,"AI 与模型服务","模型、API Key 与连接测试") { detail=1 }
        }
        Text("数据",Modifier.padding(top=6.dp),fontWeight=FontWeight.SemiBold,fontSize=19.sp)
        Group {
            Entry(Icons.Outlined.FileDownload,"导出笔记与书签","保存为 Markdown 文件") { export.launch("Margin笔记.md") }
            HorizontalDivider(Modifier.padding(start=50.dp),color=colors.outlineVariant)
            Entry(Icons.Outlined.Lock,"存储与隐私") { detail=3 }
        }
        Row(Modifier.padding(vertical=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Image(androidx.compose.ui.res.painterResource(R.drawable.margin_art),null,
                Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)))
            Column {
                Text("Margin",fontFamily=FontFamily.Serif,fontSize=21.sp)
                Text("版本 "+LocalContext.current.let { it.packageManager.getPackageInfo(it.packageName,0).versionName },
                    color=colors.onSurfaceVariant,fontSize=13.sp)
            }
        }
    }
    if (detail!=0) Panel(listOf("","模型服务","翻页与手势","存储与隐私","文字与纸张")[detail],{ detail=0 }) {
        when(detail) {
            1 -> ModelSettings()
            2 -> {
                Text("PDF 点按翻页")
                Segment(listOf("右侧下一页","左侧下一页","仅滑动"),number("tapMode")) { vm.set("tapMode",it) }
                Group {
                    ToggleRow("原版 PDF 上下滚动",number("pdfScroll")==1) { vm.set("pdfScroll",if(it) 1 else 0) }
                    ToggleRow("重排 PDF 上下滚动",number("readingScroll")==1) { vm.set("readingScroll",if(it) 1 else 0) }
                    ToggleRow("其他文字上下滚动",number("scroll")==1) { vm.set("scroll",if(it) 1 else 0) }
                }
                Text("轻点 PDF 中央开关菜单。长按正文后拖动选字，点页码可跳转或查看书签与批注。普通模式下双指缩放，双击还原。",color=colors.onSurfaceVariant)
            }
            4 -> {
                val size=number("size",19)
                Text("正文字号   "+size,fontSize=size.sp,fontFamily=readingFont(number("readerFont")))
                Slider(size.toFloat(),{vm.set("size",it.toInt())},valueRange=14f..32f)
                Segment(listOf("衬线","无衬线","等宽"),number("readerFont")) { vm.set("readerFont",it) }
                val dark=mode==2 || mode==0 && isSystemInDarkTheme()
                PaperChooser(number("paper"),dark) {
                    vm.set("paper",it)
                    if(dark) vm.set("theme",1)
                }
                Text("适用于重排 PDF、EPUB、Word 和纯文本。原版 PDF 保留文件的页面颜色。",color=colors.onSurfaceVariant)
            }
            else -> Text("文件副本、进度与笔记保存在本机。卸载前请导出笔记。\n\n普通搜索向所选书源提交搜索词。智能搜索经确认后向模型发送搜索词和候选信息。阅读助手会先展示待发送的材料。\n\nPDF 识别在本机完成，数字和图表请对照原件。")
        }
    }
}
