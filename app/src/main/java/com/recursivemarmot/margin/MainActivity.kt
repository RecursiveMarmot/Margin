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
import kotlinx.coroutines.sync.withPermit
import java.io.File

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

@Composable
fun Cover(book: Book, file: File) {
    val thumbnail by produceState<ImageBitmap?>(null, book.id) {
        if (book.type == "PDF") {
            value = withContext(Dispatchers.IO) {
                rendering.withPermit {
                    runCatching { render(file, 0, 256).asImageBitmap() }.getOrNull()
                }
            }
        }
    }
    val cover = thumbnail
    if (cover != null) {
        Image(cover, null, Modifier.fillMaxWidth().aspectRatio(.69f).clip(RoundedCornerShape(4.dp))
            .border(1.dp, colors.outlineVariant), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        return
    }
    val shades = listOf(0xff812939,0xff1a395b,0xff266054,0xff6f5037,0xff445277)
    val shade = Color(shades[(book.id.first().code % shades.size)])
    Box(Modifier.fillMaxWidth().aspectRatio(.69f).clip(RoundedCornerShape(4.dp))
        .background(Brush.horizontalGradient(listOf(shade,Color.Black.copy(alpha = .2f),shade),
            endX = 24f)).background(shade).padding(7.dp).border(.5.dp,Color(0x60ffefd3)).padding(8.dp)) {
        Text(book.title, Modifier.padding(top = 10.dp), color = Color(0xfffff3df), fontFamily = FontFamily.Serif,
            fontSize = 16.sp, lineHeight = 22.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Text(book.type, Modifier.align(Alignment.BottomCenter), color = Color(0xffe5cba6), fontSize = 10.sp)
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
    var list by rememberSaveable { mutableStateOf(false) }
    var ordering by rememberSaveable { mutableIntStateOf(0) }
    var arrange by remember { mutableStateOf(false) }
    val visible = remember(books,query,favorites,ordering) {
        val results = books.filter { (!favorites || it.favorite) &&
            (it.title.contains(query,true) || it.fileName.contains(query,true)) }
        when(ordering) {
            1 -> results.sortedBy { it.title }
            2 -> results.sortedBy { it.type }
            else -> results.sortedByDescending { it.opened }
        }
    }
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
    heading("书架") {
        action(Icons.Outlined.Search,"搜索书架") { filter=!filter; query="" }
        action(Icons.Outlined.MoreHoriz,"书架布局与排序") { arrange=true }
        FilledIconButton(pick) { Icon(Icons.Outlined.Add,"导入文件") }
    }
    if (filter) field(query,"搜索书名或文件名",{ query=it })
    if(arrange) Panel("显示与排序",{ arrange=false }) {
        Segment(listOf("封面","列表"),if(list) 1 else 0) { list=it==1 }
        Group {
            listOf("最近阅读","按书名","按格式").forEachIndexed { i,label ->
                Entry(if(i==ordering) Icons.Outlined.CheckCircle else Icons.Outlined.Circle,label) {
                    ordering=i; arrange=false
                }
            }
        }
    }
    LazyVerticalGrid(if(list) GridCells.Fixed(1) else GridCells.Adaptive(96.dp),
        contentPadding=PaddingValues(horizontal=18.dp,vertical=12.dp),
        horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        for(n in catalogs) if(!favorites && n.hit.title.contains(query,true)) item(span={GridItemSpan(maxLineSpan)}){
            TextButton({serial=n},Modifier.fillMaxWidth()){
                Text(n.hit.title,Modifier.weight(1f))
                Text(if(vm.transfers.running && vm.transfers.active?.hit?.url==n.hit.url)"下载中" else "网文 · ${n.rows.size} 章  ›")
            }
        }
        if (recent!=null) item(span={ GridItemSpan(maxLineSpan) }) {
            Surface(onClick={ vm.open(recent) },color=colors.surface,shape=RoundedCornerShape(22.dp)) {
                Row(Modifier.padding(17.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(18.dp)) {
                    Box(Modifier.width(86.dp)) { Cover(recent,vm.file(recent.id)) }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("继续阅读",color=colors.primary,fontSize=13.sp,fontWeight=FontWeight.Bold)
                        Text(recent.title,fontFamily=FontFamily.Serif,fontSize=20.sp,lineHeight=25.sp,
                            maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
                        val fraction=(recent.page+1f)/recent.total
                        LinearProgressIndicator(progress={ fraction }, modifier=Modifier.fillMaxWidth().height(4.dp),
                            trackColor=colors.surfaceVariant)
                        Text(recent.type+"   ·   已读 "+(fraction*100).toInt()+"%",fontSize=13.sp,color=colors.onSurfaceVariant)
                    }
                }
            }
        }
        if(books.isNotEmpty()) item(span={ GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(if(filter) "搜索结果" else if(favorites) "我的收藏" else "全部藏书",
                    fontWeight=FontWeight.Bold,fontSize=22.sp)
                Text("  "+visible.size,color=colors.onSurfaceVariant,modifier=Modifier.weight(1f))
                TextButton({ favorites=!favorites }) { Text(if(favorites) "显示全部" else "只看收藏") }
            }
        }
        if(visible.isEmpty() && (favorites || catalogs.none {it.hit.title.contains(query,true)})) item(span={ GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().padding(vertical=52.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.LibraryBooks,null,Modifier.size(48.dp),tint=colors.primary)
                Text(when { books.isEmpty()->"把第一本书放进 Margin"; favorites->"没有符合条件的收藏"; else->"没有找到这本书" },
                    Modifier.padding(14.dp),fontWeight=FontWeight.Bold,fontSize=19.sp)
                if(books.isEmpty()) Button(pick) { Text("导入书籍") }
                else TextButton({ favorites=false; query=""; filter=false }) { Text("查看全部藏书") }
            }
        }
        items(visible,key={ it.id }) { book ->
            val open = Modifier.combinedClickable(onClick={ vm.open(book) },onLongClick={ selected=book })
            val caption = (if(book.favorite) "★ " else "")+book.title
            if(list) Row(Modifier.clip(RoundedCornerShape(16.dp)).background(colors.surface).then(open).padding(12.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                Box(Modifier.width(48.dp)) { Cover(book,vm.file(book.id)) }
                Column(Modifier.weight(1f)) {
                    Text(caption,maxLines=2,fontWeight=FontWeight.SemiBold,overflow=TextOverflow.Ellipsis)
                    Text(book.type+"  ·  "+(book.page+1)+" / "+book.total,fontSize=13.sp,color=colors.onSurfaceVariant)
                }
                action(Icons.Outlined.MoreHoriz,"管理书籍") { selected=book }
            } else Column(open) {
                Cover(book,vm.file(book.id))
                Text(caption,Modifier.padding(top=8.dp),maxLines=2,overflow=TextOverflow.Ellipsis,
                    fontWeight=FontWeight.Medium,fontSize=14.sp,lineHeight=19.sp)
                Text(book.type+" · "+if(book.opened==0L) "未读" else ((book.page+1)*100/book.total).toString()+"%",
                    fontSize=12.sp,color=colors.onSurfaceVariant)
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
