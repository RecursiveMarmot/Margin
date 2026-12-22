package com.recursivemarmot.margin

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import java.io.*

@Composable
private fun rememberClockAndBattery():Pair<String,Int> {
    val context=LocalContext.current
    val format=remember { java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()) }
    fun battery():Int = runCatching {
        (context.getSystemService(android.content.Context.BATTERY_SERVICE) as android.os.BatteryManager)
            .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }.getOrDefault(-1)
    return produceState(format.format(java.util.Date()) to battery()) {
        while(true) {
            delay(15_000)
            value=format.format(java.util.Date()) to battery()
        }
    }.value
}

@Composable
fun Reader(vm: LibraryModel, book: Book, notes: List<Note>, night: Boolean, options: Preferences) {
    val file = remember(book.id) { vm.file(book.id) }
    val isPdf = book.type == "PDF"
    val reading = isPdf && options[intPreferencesKey("reflow:"+book.id)] == 1
    val original = isPdf && !reading
    val plain=options[intPreferencesKey("plain:"+book.id)]==1
    val repeated by produceState<Set<String>?>(null,book.id,reading) {
        if(reading) value=pageEdges(file,book.total)
    }
    var indexRows by remember(book.id) { mutableStateOf(emptyList<Chapter>()) }
    var indexing by remember { mutableStateOf(false) }
    var indexReady by remember { mutableStateOf(false) }
    LaunchedEffect(indexing) {
        if(indexing) try {
            chapters(file,book) { indexRows=it }
            indexReady=true
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { vm.messages.tryEmit("无法生成目录，请使用页码跳转") }
        finally { indexing=false }
    }
    var converting by rememberSaveable(book.id) { mutableStateOf(vm.convertOnOpen == book.id) }
    LaunchedEffect(book.id) { vm.convertOnOpen = null }
    var progress by remember(book.id) { mutableStateOf("") }
    LaunchedEffect(converting,book.id) {
        if (converting) {
            var missing = 0
            for (i in 0 until book.total) {
                ensureActive()
                progress = "识别中  ${i+1} / ${book.total}"
                try { if (!usable(PdfReading.page(file,i))) missing++ }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { missing++ }
            }
            progress = "已处理 ${book.total} 页 · 未识别 $missing 页"
            converting = false
            vm.messages.tryEmit(progress)
        }
    }
    var assistant by remember { mutableStateOf(false) }
    var select by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf<List<Glyph>>(emptyList()) }
    var rich by rememberSaveable { mutableStateOf(false) }
    val epub = book.type=="EPUB"
    val formatted = book.type in listOf("EPUB","DOCX")
    val indentMode = options[intPreferencesKey("readerIndent")] ?: 0
    var rawPages by remember { mutableStateOf<List<String>?>(null) }
    val pages = remember(rawPages,indentMode,isPdf) {
        val source = rawPages ?: return@remember null
        if(isPdf) source else applyReaderIndent(source,indentMode)
    }
    var error by remember { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(book.page) }
    var editor by remember { mutableStateOf<Note?>(null) }
    var selectedPage by remember { mutableIntStateOf(book.page) }
    var selected by remember { mutableStateOf("") }
    var settings by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableIntStateOf(MENU_NONE) }
    var details by remember { mutableStateOf(false) }
    var autoTurn by remember { mutableStateOf(false) }
    val sessionSeconds by produceState(0,book.id) {
        while(true) { delay(1000); value++ }
    }
    val noteExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if(uri!=null) vm.export(uri)
    }
    var zoom by remember { mutableStateOf(false) }
    var show by rememberSaveable { mutableStateOf(converting) }
    val tapMode = options[intPreferencesKey("tapMode")] ?: 0
    var resetSelection by remember { mutableIntStateOf(0) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    fun clearSelection() {
        selection = emptyList()
        selected = ""
        select = false
        resetSelection++
        focus.clearFocus()
    }
    if (original && !show) {
        val window = (LocalContext.current as android.app.Activity).window
        DisposableEffect(window) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            val previous = controller.systemBarsBehavior
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                controller.show(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior = previous
            }
        }
    }
    var brightness by rememberSaveable { mutableStateOf<Float?>(null) }
    val volume = options[intPreferencesKey("volumeTurn")] == 1
    val light = options[intPreferencesKey("swipeLight")] == 1
    val motion = (options[intPreferencesKey("motion")] ?: 0).coerceIn(0,if(reading) 2 else 1)
    var marker by remember { mutableIntStateOf(0) }
    var quoteStart by remember { mutableIntStateOf(-1) }
    var touchY by remember { mutableFloatStateOf(.45f) }
    val trim = options[intPreferencesKey("trimPdf")] != 0
    val modeKey = if (original) "pdfScroll" else if (reading) "readingScroll" else if(epub) "epubScroll" else "scroll"
    val scroll = continuousReading(options[intPreferencesKey(modeKey)])
    val size = options[intPreferencesKey("size")] ?: 19
    val paper = options[intPreferencesKey("paper")] ?: 0
    val darken = options[intPreferencesKey("dim")] == 1
    val bg = if(night) Color(0xff191918) else paperColor(paper)
    val fontIndex = options[intPreferencesKey("readerFont")] ?: 0
    val spacing = options[intPreferencesKey("readerLeading")] ?: 1
    val leading = listOf(1.45,1.72,2.0).getOrElse(spacing){1.72}
    val margin = options[intPreferencesKey("readerMargin")] ?: 1
    val gutter = listOf(12,20,32).getOrElse(margin){20}.dp
    val ink = if (night) Color(0xffd1cdc4) else Color(0xff242321)
    val scope = rememberCoroutineScope()
    val mark = notes.firstOrNull { it.page == page && it.bookmark }
    fun switchMode(toReading: Boolean) {
        select = false
        selection = emptyList()
        selected = ""
        zoom = false
        menu = MENU_NONE
        show = true
        vm.set("reflow:"+book.id, if (toReading) 1 else 0)
    }
    fun leave() {
        vm.position(book.id,page)
        vm.current = null
    }
    BackHandler {
        when {
            select || selected.isNotEmpty() -> clearSelection()
            show && !rich -> show = false
            else -> leave()
        }
    }
    LaunchedEffect(book.id) {
        if (!isPdf) try { rawPages = withContext(Dispatchers.IO) { readSectionsCached(file, book.type) } }
        catch (e: IOException) { error = true }
        catch (e: Exception) { if (isActive) error = true }
    }
    LaunchedEffect(page) {
        if(page!=selectedPage) selected = ""
        selection = emptyList()
        select = false
        zoom = false
        vm.position(book.id,page)
    }
    LaunchedEffect(pages,book.id) {
        val loaded=pages ?: return@LaunchedEffect
        if(isPdf) return@LaunchedEffect
        val found=withContext(Dispatchers.Default) { chaptersFromPages(loaded) }
        indexRows=found
        indexReady=true
    }
    val (clock,battery)=rememberClockAndBattery()
    val activeChapter=remember(indexRows,page) {
        indexRows.withIndex().filter { it.value.page<=page }
            .maxByOrNull { it.value.page.toLong()*100000+it.index }?.value
    }
    val chapterPercent=remember(indexRows,activeChapter,page,book.total) {
        val chapter=activeChapter
        val start=chapter?.page ?: 0
        val end=if(chapter==null) book.total else indexRows.dropWhile { it!==chapter }
            .drop(1).firstOrNull { it.page>chapter.page }?.page ?: book.total
        val span=(end-start).coerceAtLeast(1)
        (((page.coerceAtLeast(start)-start+1f)/span)*100).toInt().coerceIn(0,100)
    }
    Column(Modifier.fillMaxSize().background(bg)) {
        @Composable fun topStatus() {
            Row(Modifier.fillMaxWidth().background(bg).padding(horizontal=14.dp,vertical=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text("$chapterPercent%",Modifier.width(52.dp),fontSize=11.sp,color=ink.copy(alpha=.62f))
                Text(activeChapter?.title ?: book.title,Modifier.weight(1f),fontSize=12.sp,
                    color=ink.copy(alpha=.72f),textAlign=TextAlign.Center,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(clock,Modifier.width(52.dp),fontSize=11.sp,color=ink.copy(alpha=.62f),
                    textAlign=TextAlign.End)
            }
        }
        @Composable fun bottomStatus() {
            Box(Modifier.fillMaxWidth().background(bg).padding(horizontal=14.dp,vertical=4.dp)) {
                Text(book.title,Modifier.align(Alignment.Center).padding(horizontal=48.dp),
                    fontSize=11.sp,color=ink.copy(alpha=.68f),textAlign=TextAlign.Center,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(if(battery in 0..100) "$battery%" else "--",Modifier.align(Alignment.CenterEnd),
                    fontSize=11.sp,color=ink.copy(alpha=.62f))
            }
        }
        @Composable fun header() {
            Row(Modifier.fillMaxWidth().background(bg).padding(horizontal=6.dp,vertical=4.dp).pointerInput(Unit) {},
                verticalAlignment = Alignment.CenterVertically) {
                action(Icons.AutoMirrored.Outlined.ArrowBack,"返回",::leave)
                Text(book.title, Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis)
                if (formatted) TextButton({ rich = !rich }) { Text(if (rich) "文字" else "图文") }
                if (isPdf) TextButton({
                    if (select || selected.isNotEmpty()) clearSelection() else { switchMode(!reading); show=false }
                }) {
                    Text(if (select || selected.isNotEmpty()) "完成" else if (reading) "原版" else "重排")
                }
                action(if (night) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,"切换日夜") {
                    vm.set("theme", if (night) 1 else 2)
                }
                if (!rich) action(if (mark != null) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,"书签") {
                    if (mark == null) vm.save(Note(book = book.id,title = book.title,page = page,
                        quote = "",thought = "",bookmark = true)) else vm.delete(mark)
                }
                if (rich) action(Icons.Outlined.TextFields,"主题与排版") { settings = true }
            }
        }
        if (rich) { if (show) header() }
        else if (!isPdf && !show) topStatus()
        if (rich) RichView(file,book.type,night,size,paper,fontIndex,leading,gutter.value.toInt(),epub && !scroll,tapMode,indentMode) else key(scroll,reading) {
            val epubPaged = epub && !scroll
            val pagedText = (reading || epub) && !scroll
            val flow = remember(pages,epubPaged) { if(epubPaged) pages?.let(::EpubText) else null }
            val context=LocalContext.current
            val endToast=remember(context) {
                android.widget.Toast.makeText(context,"已经是最后一页了",android.widget.Toast.LENGTH_SHORT)
            }
            DisposableEffect(endToast) { onDispose { endToast.cancel() } }
            var epubLayout by remember { mutableStateOf<EpubPagination?>(null) }
            val savedPlace = options[longPreferencesKey("sheet:"+book.id)] ?: 0L
            var anchor by rememberSaveable { mutableIntStateOf(
                if (savedPlace.shr(32).toInt() == page) savedPlace.toInt() else 0) }
            var sheets by remember(page) { mutableStateOf(emptyList<Sheet>()) }
            val sheetIndex = sheets.indexOfLast { it.start <= anchor }.coerceAtLeast(0)
            val pager = rememberPagerState(initialPage = page) { book.total }
            val list = rememberLazyListState(initialFirstVisibleItemIndex = page)
            var previousPage by rememberSaveable { mutableIntStateOf(-1) }
            var previousOffset by rememberSaveable { mutableIntStateOf(0) }
            fun jump(target: Int, offset: Int = 0) {
                scope.launch {
                    val dest = target.coerceIn(0,book.total - 1)
                    if (pagedText) {
                        anchor = offset
                        page = dest
                        selected = ""
                    } else if (scroll) list.scrollToItem(dest) else if (motion==0 && kotlin.math.abs(dest-page)==1) pager.animateScrollToPage(dest) else pager.scrollToPage(dest)
                }
            }
            fun seek(target: Int) {
                if (target != page) {
                    previousPage = page
                    previousOffset = if(epubPaged) anchor else if (pagedText) sheets.getOrNull(sheetIndex)?.start ?: 0 else 0
                }
                if (isPdf) show = false
                jump(target)
            }
            fun turn(delta: Int) {
                if (isPdf) show = false
                if (!pagedText) { jump(page+delta); return }
                if(epubPaged) {
                    selected=""
                    // A turn is an event. Repeated directions can arrive before recomposition.
                    val layout=epubLayout ?: return
                    val place=layout.turn(page,anchor,delta)
                    if(place==null) {
                        if(delta>0) {
                            autoTurn=false
                            endToast.show()
                        }
                        return
                    }
                    endToast.cancel()
                    anchor=place.offset
                    page=place.section
                    return
                }
                val next = sheets.getOrNull(sheetIndex+delta)
                if (next != null) {
                    anchor = next.start
                } else if (page+delta in 0 until book.total) {
                    anchor = if (delta < 0) Int.MAX_VALUE else 0
                    page += delta
                } else return
                selected = ""
            }
            fun restoreLast() {
                if(previousPage !in 0 until book.total) return
                jump(previousPage,previousOffset)
                previousPage = -1
            }
            val autoTurnActive by rememberUpdatedState(autoTurn)
            val autoTurnStep by rememberUpdatedState<(Int) -> Unit> { turn(it) }
            LaunchedEffect(autoTurn) {
                while(autoTurn) {
                    delay(15000)
                    if(!autoTurnActive) break
                    autoTurnStep(1)
                }
            }
            fun tap(direction: Int) {
                when {
                    select || selected.isNotEmpty() -> clearSelection()
                    show -> show = false
                    direction == 0 || tapMode == 2 || scroll -> {
                        if(show) show = false
                        else { menu = MENU_NONE; show = true }
                    }
                    else -> {
                        if(!epub) show = false
                        turn(if (tapMode == 1) -direction else direction)
                    }
                }
            }
            ReadingDeviceControls(volume && !scroll && !(show && !rich) && !settings && !assistant &&
                editor==null && !select && selected.isEmpty(),brightness) { turn(it) }
            LaunchedEffect(scroll) {
                if (pagedText) return@LaunchedEffect
                snapshotFlow {
                    when {
                        !scroll -> pager.settledPage
                        !isPdf -> list.firstVisibleItemIndex
                        else -> {
                            val layout = list.layoutInfo
                            val visible = layout.visibleItemsInfo
                            when {
                                visible.isEmpty() -> page
                                !list.canScrollBackward -> 0
                                !list.canScrollForward -> visible.last().index
                                else -> visible.maxBy { item ->
                                    visibleHeight(item.offset, item.size,
                                        layout.viewportStartOffset, layout.viewportEndOffset)
                                }.index
                            }
                        }
                    }
                }
                    .collect { page = it }
            }
            var figureDown by remember { mutableStateOf(false) }
            @Composable fun content(i: Int) {
                if (original) PdfPage(file,i,night && darken, !scroll, trim, { direction ->
                    tap(direction)
                }, select && i == page,
                    notes.filter { it.page == i }, if (i == page) selection else emptyList(), { chosen ->
                        if (i == page) {
                            selection = chosen
                            select = chosen.isNotEmpty()
                            if(select) menu = MENU_NONE
                            show = true
                        }
                    }) {
                    if (i == page) zoom = it
                } else {
                    val doc=if(reading) {
                        val converted by produceState<Rebuilt?>(null,file,i,plain,repeated) {
                            val headers=repeated ?: return@produceState
                            value = try { rebuild(file,i,headers,plain) }
                            catch(e:CancellationException){ throw e }
                            catch(_:Exception){ Rebuilt("") }
                        }
                        if(converted?.text.isNullOrBlank()) {
                            Column(Modifier.fillMaxWidth().heightIn(min=if(scroll && converted==null) 480.dp else 0.dp)
                                .padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                Text(if(converted==null) "正在处理第 "+(i+1)+" 页…" else "未识别到可重排文字",color=ink)
                                TextButton({ switchMode(false) }) { Text("查看原页") }
                            }
                            return
                        }
                        converted!!
                    } else Rebuilt(pages?.getOrNull(i) ?: return)
                    val text=doc.text
                    if(epub && scroll && text.isBlank()) return
                    val annotated = remember(text,notes,i,reading,size) {
                        buildAnnotatedString {
                            append(if (reading) styledReading(text,size) else AnnotatedString(text))
                            notes.filter { it.page == i && it.quote.isNotBlank() }.forEach { n ->
                                val start = markIndex(text,n.quote,n.startOffset)
                                if (start >= 0) addStyle(markerStyle(n.marker), start, start+n.quote.length)
                            }
                        }
                    }
                    val style = TextStyle(color = ink, fontSize = size.sp,
                        lineHeight = (size*leading).sp, fontFamily = readingFont(fontIndex))
                    @Composable fun readable(value: AnnotatedString, modifier: Modifier, base:Int=0) {
                        var field by remember(value.text,resetSelection) { mutableStateOf(TextFieldValue(value.text)) }
                        CompositionLocalProvider(androidx.compose.ui.platform.LocalTextToolbar provides ReaderToolbar) {
                        BasicTextField(
                            value = field.copy(annotatedString = value),
                            onValueChange = {
                                field = it
                                if (!it.selection.collapsed) {
                                    val pos=flow?.position(base+it.selection.min)
                                    quoteStart = pos?.offset ?: (base+it.selection.min)
                                    selected = it.text.substring(it.selection.min, it.selection.max)
                                    menu = MENU_NONE
                                    show = true
                                    selectedPage=pos?.section ?: i
                                    if (i != page && !scroll) jump(i)
                                } else if (page == i) selected = ""
                            }, readOnly = true, textStyle = style, modifier = modifier)
                        }
                    }
                    if (!pagedText) Column {
                        for (piece in contentPieces(text)) {
                            val graphic=doc.figures[piece.start]
                            if(graphic!=null) FigureView(file,i,graphic,false) { figureDown=true }
                            else readable(annotated.subSequence(piece.start,piece.end),
                                Modifier.fillMaxWidth().padding(horizontal=gutter,vertical=10.dp),piece.start)
                        }
                    }
                    else {
                        val measurer = rememberTextMeasurer()
                        val turnNow by rememberUpdatedState<(Int) -> Unit> { turn(it) }
                        BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) {
                            var distance = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { distance = 0f },
                                onDragEnd = {
                                    if (kotlin.math.abs(distance) > 36.dp.toPx()) turnNow(if (distance < 0) 1 else -1)
                                }
                            ) { change, dx -> change.consume(); distance += dx }
                        }.padding(horizontal=gutter,vertical=10.dp)) {
                            val w = constraints.maxWidth
                            val h = constraints.maxHeight
                            if(flow!=null) {
                                if(flow.length==0) return@BoxWithConstraints
                                val pagination=remember(flow,measurer,style,w,h) {
                                    EpubPagination(flow,measurer,style,w,(h-4).coerceAtLeast(1))
                                }
                                val start=pagination.startAt(i,anchor)
                                val end=pagination.end(start)
                                val value=remember(start,end,notes,flow) { flow.highlighted(start,end,notes) }
                                LaunchedEffect(i,anchor) { vm.saveSheet(book.id,i,anchor) }
                                DisposableEffect(pagination) {
                                    epubLayout=pagination
                                    onDispose { if(epubLayout===pagination) epubLayout=null }
                                }
                                key(start) {
                                    val entrance=remember { androidx.compose.animation.core.Animatable(if(motion==0) 0f else 1f) }
                                    LaunchedEffect(Unit){ entrance.animateTo(1f,androidx.compose.animation.core.tween(140)) }
                                    readable(value,Modifier.fillMaxWidth().graphicsLayer {
                                        translationX=(1-entrance.value)*this.size.width*.08f
                                    },start)
                                }
                                return@BoxWithConstraints
                            }
                            val overhead=with(androidx.compose.ui.platform.LocalDensity.current) { 70.dp.roundToPx() }
                            val parts = remember(measurer,annotated,style,w,h,doc.figures,overhead) {
                                val pieces=contentPieces(text).flatMap { chunk ->
                                    if(chunk.start in doc.figures) listOf(chunk) else
                                        measureSheets(measurer,annotated.subSequence(chunk.start,chunk.end),style,w,h-4)
                                            .map { Sheet(it.start+chunk.start,it.end+chunk.start) }
                                }
                                val packed=mutableListOf<Sheet>()
                                for(piece in pieces) {
                                    val image=doc.figures[piece.start]
                                    val before=packed.lastOrNull()
                                    if (image!=null && before!=null && before.illustration==null && before.start !in doc.figures) {
                                        val textHeight=measurer.measure(annotated.subSequence(before.start,before.end),
                                            style,constraints=Constraints(maxWidth=w.coerceAtLeast(1))).size.height
                                        if(textHeight+w*image.ratio*(image.bottom-image.top)+overhead<h) {
                                            packed[packed.lastIndex]=before.copy(illustration=piece.start)
                                            continue
                                        }
                                    }
                                    packed+=piece
                                }
                                packed.toList()
                            }
                            val part = parts.lastOrNull { it.start <= anchor } ?: parts.first()
                            LaunchedEffect(parts,part,i) {
                                sheets = parts
                                if (anchor == Int.MAX_VALUE) anchor = part.start
                                vm.saveSheet(book.id,i,part.start)
                            }
                            val graphic=doc.figures[part.start]
                            if(graphic!=null) FigureView(file,i,graphic,true) { figureDown=true }
                            else key(i,part.start) {
                                val entrance = remember { androidx.compose.animation.core.Animatable(if(motion==1) 1f else 0f) }
                                LaunchedEffect(Unit) { entrance.animateTo(1f,androidx.compose.animation.core.tween(165)) }
                                Column {
                                readable(annotated.subSequence(part.start,part.end),Modifier.fillMaxWidth().graphicsLayer {
                                    alpha=entrance.value
                                    if(motion==0) translationX=(1-entrance.value)*this.size.width*.12f
                                },part.start)
                                part.illustration?.let { id ->
                                    Spacer(Modifier.height(10.dp))
                                    FigureView(file,i,doc.figures.getValue(id),false) { figureDown=true }
                                }
                                }
                            }
                        }
                    }
                }
            }
            val onTextTap by rememberUpdatedState<(Int) -> Unit> { tap(it) }
            @Composable fun body() {
                Box(Modifier.fillMaxSize().lightGesture(light && !zoom && !scroll,brightness) { brightness=it }
                    .pointerInput(Unit) { awaitEachGesture {
                        touchY=awaitFirstDown(false,PointerEventPass.Initial).position.y/this.size.height
                        figureDown=false
                    } }.then(if (!isPdf || reading || epubPaged) Modifier.pointerInput(scroll) {
                    observeReadingTaps { if(!figureDown) onTextTap(it) }
                } else Modifier)) {
                    when {
                        error -> Text("读取失败，请重新导入文档",Modifier.align(Alignment.Center))
                        !isPdf && pages == null -> Column(Modifier.align(Alignment.Center),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator()
                            Text("正在解析书籍内容…",fontSize=13.sp,color=ink.copy(alpha=.65f))
                        }
                        epubPaged -> content(page)
                        pagedText -> key(page) { content(page) }
                        scroll -> LazyColumn(Modifier.fillMaxSize(),state = list, userScrollEnabled = !zoom,
                            verticalArrangement = Arrangement.spacedBy(if (isPdf) 4.dp else 0.dp)) {
                            items(book.total) { content(it) }
                        }
                        else -> HorizontalPager(pager,Modifier.fillMaxSize(), userScrollEnabled = !zoom,
                            verticalAlignment = Alignment.Top) { index ->
                            if (original) content(index)
                            else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                content(index)
                            }
                        }
                    }
                }
            }
            if (assistant) Assistant(vm,book,page,if(original) selection.joinToString("") { it.text } else selected,
                selection.filter { it.w>0 }.joinToString(";") { it.box() },
                navigate={ ref -> assistant=false; seek(ref.page) },close={ assistant=false })
            val quote = if (original) selection.joinToString("") { it.text } else selected
            @Composable fun selectionBar() {
                val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                val note = Note(marker=marker,startOffset=if(original) -1 else quoteStart,book=book.id,title=book.title,
                    page=if(original) page else selectedPage,quote=quote,thought="",bookmark=false,
                    regions=selection.filter { it.w > 0 }.joinToString(";") { it.box() })
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart=24.dp,topEnd=24.dp))
                    .background(bg).padding(vertical=4.dp)) {
                    MarkColors(marker) { marker=it }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment=Alignment.CenterVertically) {
                        TextButton({ clip.setText(AnnotatedString(quote)); clearSelection(); if(isPdf) show=false }) { Text("复制") }
                        TextButton({ vm.save(note); clearSelection(); if(isPdf) show=false }) { Text("高亮") }
                        TextButton({ editor=note; clearSelection() }) { Text("批注") }
                        TextButton({ assistant=true }) { Text("翻译 / AI") }
                        TextButton({ clearSelection() }) { Text("取消") }
                    }
                }
            }
            val themeMode = options[intPreferencesKey("theme")] ?: 0
            @Composable fun menuOverlay() {
                CompositionLocalProvider(LocalReaderBackground provides bg,LocalReaderCollapse provides { show=false }) {
                Column(Modifier.fillMaxWidth().animateContentSize(tween(240,easing=FastOutSlowInEasing))) {
                    if (converting) Row(Modifier.fillMaxWidth().background(bg)
                        .padding(horizontal=16.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(progress,Modifier.weight(1f),fontSize=13.sp)
                        TextButton({ converting=false; progress="已停止 · 已识别内容保留" }) { Text("停止转换") }
                    }
                    AnimatedVisibility(visible=menu!=MENU_NONE,
                        enter=fadeIn(tween(180)),exit=fadeOut(tween(140))) {
                    Crossfade(targetState=menu,animationSpec=tween(190),label="readingPanel") { current ->
                        when(current) {
                            MENU_TOC -> DirectoryPanel(indexRows,page,book.total,notes,indexing,indexReady,
                                { indexing=true },
                                { target -> jump(target); show=false },
                                {
                                    if(mark==null) vm.save(Note(book=book.id,title=book.title,page=page,
                                        quote="",thought="",bookmark=true)) else vm.delete(mark)
                                }, mark!=null,
                                { show=false; editor=it }, previousPage, {
                                    restoreLast(); show=false
                                })
                            MENU_NOTES -> NotesPanel(book,file,notes,sessionSeconds/60,
                                { show=false; editor=it },
                                { show=false; editor=Note(book=book.id,title=book.title,page=page,quote="",thought="",bookmark=false) },
                                { show=false; assistant=true },
                                { noteExport.launch("Margin-笔记.md") },
                                rich,formatted,{ rich=true; menu=MENU_NONE; show=true },mark!=null,
                                {
                                    if(mark==null) vm.save(Note(book=book.id,title=book.title,page=page,
                                        quote="",thought="",bookmark=true)) else vm.delete(mark)
                                })
                            MENU_PROGRESS -> ProgressPanel(page,book.total,notes.size,sessionSeconds/60,
                                activeChapter?.title,chapterPercent,previousPage,autoTurn,
                                { target -> jump(target); show=false },
                                { restoreLast(); show=false },
                                { autoTurn=!autoTurn; if(autoTurn) show=false },
                                { details=true })
                            MENU_THEME -> ThemePanel(themeMode,night,paper,brightness,original,darken,trim,
                                { vm.set("theme",it) },
                                { vm.set("paper",it); if(night) vm.set("theme",1) },
                                { brightness=it },
                                { vm.set("dim",if(it) 1 else 0) },
                                { vm.set("trimPdf",if(it) 1 else 0) })
                            MENU_FORMAT -> FormatPanel(!original,size,{ vm.set("size",it) },
                                margin,{ vm.set("readerMargin",it) },
                                spacing,{ vm.set("readerLeading",it) },
                                fontIndex,{ vm.set("readerFont",it) },
                                indentMode,{ vm.set("readerIndent",it) },
                                {
                                    vm.set("size",19); vm.set("readerFont",0); vm.set("readerLeading",1)
                                    vm.set("readerMargin",1); vm.set("paper",0); vm.set("readerIndent",0)
                                },
                                header = {
                                    if(isPdf) Segment(listOf("原版","图文重排","纯文字"),
                                        if(!reading) 0 else if(plain) 2 else 1) {
                                        if(it!=0) vm.set("plain:"+book.id,if(it==2) 1 else 0)
                                        if((it!=0)!=reading) switchMode(it!=0)
                                    }
                                },
                                pageSettings = {
                                    if(!scroll && !rich) {
                                        Text("翻页效果")
                                        Segment(if(reading) listOf("平移","即时","淡入") else listOf("平移","即时"),motion) { vm.set("motion",it) }
                                    }
                                    Group {
                                        ToggleRow("音量键翻页",volume) { vm.set("volumeTurn",if(it) 1 else 0) }
                                        ToggleRow("左边缘滑动调亮度",light) { vm.set("swipeLight",if(it) 1 else 0) }
                                    }
                                    if(!rich || epub) {
                                        Text("翻页方式")
                                        Segment(listOf(if(original) "单页全屏" else "左右分页","上下滚动"),if(scroll) 1 else 0) {
                                            vm.set(modeKey,it)
                                        }
                                    }
                                    if((isPdf || epub) && !scroll) {
                                        Text("点按翻页")
                                        Segment(listOf("右侧下一页","左侧下一页","仅滑动"),tapMode) { vm.set("tapMode",it) }
                                    }
                                    if(isPdf) Group {
                                        Entry(Icons.Outlined.DocumentScanner,if(converting) "停止转换" else "转换全书为阅读文本",
                                            progress.ifEmpty { "本机识别，保留原件。退出本书后停止处理。" }) {
                                            if(!converting) switchMode(true) else progress="已停止 · 已识别内容保留"
                                            converting=!converting
                                        }
                                    }
                                })
                            else -> Unit
                        }
                    }
                    }
                    ReadingMenuBar(menu) { picked ->
                        if(picked==menu) show=false
                        else {
                            menu=picked
                            if(picked==MENU_TOC && !indexReady && isPdf) indexing=true
                        }
                    }
                }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                body()
                if(show && !rich && isPdf && quote.isEmpty()) header()
                androidx.compose.animation.AnimatedVisibility(
                    visible=show && !rich && quote.isNotEmpty(),
                    modifier=Modifier.align(if(isPdf && touchY>.50f) Alignment.TopCenter else Alignment.BottomCenter),
                    enter=if(isPdf) fadeIn(tween(160)) else
                        slideInVertically(tween(200,easing=FastOutSlowInEasing)) { it/2 } + fadeIn(tween(160)),
                    exit=if(isPdf) fadeOut(tween(120)) else
                        slideOutVertically(tween(180,easing=FastOutSlowInEasing)) { it/2 } + fadeOut(tween(120))
                ) {
                    if(isPdf) Surface(Modifier.padding(horizontal=12.dp,vertical=20.dp).widthIn(max=420.dp),
                        shape=RoundedCornerShape(20.dp),shadowElevation=9.dp) { selectionBar() }
                    else selectionBar()
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible=show && !rich && quote.isEmpty(),
                    modifier=Modifier.align(Alignment.BottomCenter),
                    enter=slideInVertically(tween(260,easing=FastOutSlowInEasing)) { it } + fadeIn(tween(180)),
                    exit=slideOutVertically(tween(220,easing=FastOutSlowInEasing)) { it } + fadeOut(tween(140))
                ) { menuOverlay() }
            }
            if (!isPdf && !show && !rich) bottomStatus()
        }
    }
    editor?.let { n -> NoteDialog(vm,n,notes.any { it.id==n.id }) { editor = null } }
    if (details) AlertDialog(onDismissRequest={ details=false },title={ Text("阅读明细") },
        text={ Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(book.title,fontWeight=FontWeight.SemiBold)
            activeChapter?.let { Text("当前章节：${it.title}",fontSize=14.sp) }
            Text("位置：第 ${page+1} / ${book.total} 页",fontSize=14.sp)
            Text("章节进度：$chapterPercent%",fontSize=14.sp)
            Text("本次阅读：${(sessionSeconds/60).coerceAtLeast(1)} 分钟",fontSize=14.sp)
            Text("笔记与书签：${notes.size} 条",fontSize=14.sp)
        } },
        confirmButton={ TextButton({ details=false }) { Text("关闭") } })
    if (settings) {
        var more by remember { mutableStateOf(false) }
        Panel(if(more) "翻页与文档" else "主题与排版",{
            settings=false
            if(isPdf && !converting) show=false
        }) {
            key(more) {
            if (more) {
                BackHandler { more=false }
                TextButton({ more=false }) { Text("‹  返回主题与排版") }
                if(!scroll && !rich) {
                    Text("翻页效果")
                    Segment(if(reading) listOf("平移","即时","淡入") else listOf("平移","即时"),motion) { vm.set("motion",it) }
                    Group {
                        ToggleRow("音量键翻页",volume) { vm.set("volumeTurn",if(it) 1 else 0) }
                        ToggleRow("左边缘滑动调亮度",light) { vm.set("swipeLight",if(it) 1 else 0) }
                    }
                }
                if (!rich || epub) {
                    Text("翻页方式")
                    Segment(listOf(if(original) "单页全屏" else "左右分页","上下滚动"),if(scroll) 1 else 0) {
                        vm.set(modeKey,it)
                    }
                }
                if((isPdf || epub) && !scroll) {
                    Text("点按翻页")
                    Segment(listOf("右侧下一页","左侧下一页","仅滑动"),tapMode) { vm.set("tapMode",it) }
                }
                if(isPdf) {
                    Group {
                        Entry(Icons.Outlined.DocumentScanner,if(converting) "停止转换" else "转换全书为阅读文本",
                            progress.ifEmpty { "本机识别，保留原件。退出本书后停止处理。" }) {
                            if(!converting) switchMode(true) else progress="已停止 · 已识别内容保留"
                            converting=!converting
                            settings=false
                        }
                    }
                }
            } else {
                if(isPdf) Segment(listOf("原版","图文重排","纯文字"),if(!reading) 0 else if(plain) 2 else 1) {
                    if(it!=0) vm.set("plain:"+book.id,if(it==2) 1 else 0)
                    if((it!=0)!=reading) switchMode(it!=0)
                }
                if(!rich) Row(verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Outlined.BrightnessLow,"亮度")
                    Slider(brightness ?: .5f,{brightness=it},Modifier.weight(1f),valueRange=.04f..1f)
                    TextButton({brightness=null}) { Text(if(brightness==null) "跟随系统" else "还原") }
                }
                if(!rich || epub) Group {
                    Entry(Icons.Outlined.Swipe,if(isPdf) "翻页与文档" else "翻页方式",
                        if(scroll) "上下滚动" else "左右翻页") { more=true }
                }
                if(original) {
                    Group {
                        ToggleRow("夜间模式",night) { vm.set("theme",if(it) 2 else 1) }
                        ToggleRow("夜间压暗原页",darken) { vm.set("dim",if(it) 1 else 0) }
                        if(!scroll) ToggleRow("自动收窄白边",trim) { vm.set("trimPdf",if(it) 1 else 0) }
                    }
                    Entry(Icons.Outlined.TextFields,"调整字号与纸色","切换至阅读模式，按屏幕宽度重新排版") { switchMode(true) }
                } else {
                    Column(Modifier.fillMaxWidth().background(bg,androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).padding(16.dp)) {
                        Text("阅读让我们看见更大的世界。",fontSize=size.sp,lineHeight=(size*leading).sp,
                            fontFamily=readingFont(fontIndex),color=ink,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            IconButton({vm.set("size",size-1)},enabled=size>14) { Text("A",fontSize=15.sp,color=ink) }
                            Slider(size.toFloat(),{vm.set("size",it.toInt())},Modifier.weight(1f),valueRange=14f..32f)
                            IconButton({vm.set("size",size+1)},enabled=size<32) { Text("A",fontSize=23.sp,color=ink) }
                            Text(size.toString(),color=ink,fontSize=14.sp)
                        }
                    }
                    Segment(listOf("跟随系统","日间","夜间"),options[intPreferencesKey("theme")] ?: 0) { vm.set("theme",it) }
                    PaperChooser(paper,night) {
                        vm.set("paper",it)
                        if(night) vm.set("theme",1)
                    }
                    Text("字体")
                    Segment(listOf("衬线","无衬线","等宽"),fontIndex) { vm.set("readerFont",it) }
                    Text("行距")
                    Segment(listOf("紧凑","标准","宽松"),spacing) { vm.set("readerLeading",it) }
                    Text("页边距")
                    Segment(listOf("窄","标准","宽"),margin) { vm.set("readerMargin",it) }
                }
                if (!original) TextButton({
                    vm.set("size",19); vm.set("readerFont",0); vm.set("readerLeading",1)
                    vm.set("readerMargin",1); vm.set("paper",0)
                }) { Text("恢复默认排版") }
            }
            }
        }
    }
}

// Serialize rasterization and limit pixel dimensions independently of source page size.
internal val rendering = kotlinx.coroutines.sync.Semaphore(1)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PdfPage(file: File, index: Int, dim: Boolean, single: Boolean, trim: Boolean, tap: (Int) -> Unit, select:Boolean, notes:List<Note>, selection:List<Glyph>,
            change:(List<Glyph>)->Unit, onZoom: (Boolean) -> Unit) {
    var image by remember(file,index) { mutableStateOf<ImageBitmap?>(null) }
    var inset by remember(file,index) { mutableIntStateOf(0) }
    var failed by remember(file,index) { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val zoomChanged by rememberUpdatedState(onZoom)
    LaunchedEffect(file,index) {
        rendering.acquire()
        try {
            val result = withContext(Dispatchers.IO) {
                val page = render(file,index,if (single) 1440 else 1080)
                val margin = if (single) whiteMargin(page.width, page.height) { y, row ->
                    page.getPixels(row,0,page.width,0,y,page.width,1)
                } else 0
                page.asImageBitmap() to margin
            }
            inset = result.second
            image = result.first
        }
        catch (e: Exception) { if (isActive) failed = true }
        finally { rendering.release() }
    }
    val bitmap = image
    if (bitmap == null) {
        Box((if (single) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(.71f)).clickable { tap(0) },contentAlignment = Alignment.Center) {
            if (failed) Text("无法显示本页") else CircularProgressIndicator()
        }
        return
    }
    val saved = remember(notes) { notes.map { it.marker to boxes(it.regions) } }
    var chars by remember(file,index) { mutableStateOf<List<Glyph>?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Offset?>(null) }
    var endPoint by remember { mutableStateOf(Offset.Zero) }
    var pressing by remember { mutableStateOf(false) }
    val changeNow by rememberUpdatedState(change)
    LaunchedEffect(anchor != null) {
        if (anchor != null && chars == null) {
            unavailable = false
            chars = try { PdfReading.page(file,index) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { unavailable = true; emptyList() }
        }
    }
    val preview = remember(chars,anchor,endPoint) {
        val start = anchor
        val glyphs = chars
        if (start == null || glyphs == null || glyphs.none { it.w > 0 }) emptyList()
        else wordAt(glyphs,nearest(glyphs,start.x,start.y),nearest(glyphs,endPoint.x,endPoint.y))
    }
    LaunchedEffect(pressing,anchor,chars) {
        if (!pressing && anchor != null && chars != null) {
            if (preview.isNotEmpty()) changeNow(preview)
            else { delay(1800); chars = null }
            anchor = null
        }
    }
    val state = rememberTransformableState { factor, delta, _ ->
        scale = (scale * factor).coerceIn(1f,4f)
        offset = if (scale == 1f) Offset.Zero else offset + delta
        zoomChanged(scale > 1f)
    }
    val frame = if (single) Modifier.fillMaxSize().background(if (dim) Color(0xff919190) else Color.White)
        else Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat()/bitmap.height)
    val onTap by rememberUpdatedState(tap)
    Box(frame.clipToBounds()
        .transformable(state = state, canPan = { scale > 1f }, enabled = !select)
        .pointerInput(select, single) {
            if (select) detectTapGestures { onTap(0) } else detectTapGestures(onTap = {
                onTap(when {
                    !single || scale > 1f -> 0
                    else -> tapZone(it.x, size.width)
                })
            },onDoubleTap = {
                scale = 1f; offset = Offset.Zero; zoomChanged(false)
            })
        }) {
        Box(Modifier.layout { measurable, constraints ->
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val (pw, ph) = if (single) pageSize(bitmap.width, bitmap.height, w, h, if (trim) inset else 0)
                else w to h
            val child = measurable.measure(Constraints.fixed(pw, ph))
            layout(w,h) { child.place((w-pw)/2, (h-ph)/2) }
        }.graphicsLayer {
            scaleX = scale
            scaleY = scale
            val x = size.width*(scale-1)/2
            val y = size.height*(scale-1)/2
            translationX = offset.x.coerceIn(-x,x)
            translationY = offset.y.coerceIn(-y,y)
            }) {
            Image(bitmap, "第 " + (index+1) + " 页",Modifier.fillMaxSize().alpha(if(dim) .52f else 1f))
            val currentSelection by rememberUpdatedState(selection)
            Canvas(Modifier.fillMaxSize().pointerInput(file,index) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val handles=currentSelection.filter { it.w>0 }
                    val available=chars
                    if(handles.isNotEmpty() && available!=null) {
                        val start=handles.first()
                        val end=handles.last()
                        val a=Offset(start.x*size.width,start.y*size.height)
                        val b=Offset((end.x+end.w)*size.width,(end.y+end.h)*size.height)
                        val left=(down.position-a).getDistance()
                        val right=(down.position-b).getDistance()
                        if(minOf(left,right)<28.dp.toPx()) {
                            val fixed=available.indexOf(if(left<right) end else start)
                            if(fixed>=0) {
                                down.consume()
                                drag(down.id) { event ->
                                    event.consume()
                                    val moving=nearest(available,event.position.x/size.width,event.position.y/size.height)
                                    changeNow(available.subList(minOf(fixed,moving),maxOf(fixed,moving)+1).toList())
                                }
                                currentEvent.changes.forEach { it.consume() }
                                return@awaitEachGesture
                            }
                        }
                    }
                    val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    fun normalized(p: Offset) = Offset(p.x/size.width,p.y/size.height)
                    pressing = true
                    anchor = normalized(held.position)
                    endPoint = normalized(held.position)
                    val complete = drag(held.id) { event ->
                        event.consume()
                        endPoint = normalized(event.position)
                    }
                    if (complete) currentEvent.changes.forEach { it.consume() }
                    else anchor = null
                    pressing = false
                }
            }) {
                fun paint(g:Glyph,c:Color) {
                    if (g.w > 0) drawRect(c,Offset(g.x*size.width,g.y*size.height),
                        androidx.compose.ui.geometry.Size(g.w*size.width,g.h*size.height))
                }
                saved.forEach { (id,glyphs) -> glyphs.forEach { g ->
                    if(id==4) drawLine(penColor(id),Offset(g.x*size.width,(g.y+g.h)*size.height),
                        Offset((g.x+g.w)*size.width,(g.y+g.h)*size.height),1.dp.toPx())
                    else paint(g,penColor(id).copy(alpha=.48f))
                } }
                selection.firstOrNull()?.let { drawCircle(Color(0xff993351),5.dp.toPx(),Offset(it.x*size.width,it.y*size.height)) }
                selection.lastOrNull()?.let { drawCircle(Color(0xff993351),5.dp.toPx(),Offset((it.x+it.w)*size.width,(it.y+it.h)*size.height)) }
                (preview.ifEmpty { selection }).forEach { paint(it,Color(0x662486ff)) }
            }
        }
        if (anchor != null && preview.isEmpty()) Text(when {
            chars == null -> "正在提取文字…"
            unavailable -> "文字解析失败"
            chars!!.none { it.w > 0 } -> "未识别到可选文字"
            else -> "拖动选择文字"
        }, Modifier.align(Alignment.BottomCenter).background(colors.surface).padding(5.dp),fontSize=12.sp)
    }
}

internal fun continuousReading(mode: Int?) = mode == 1

internal fun visibleHeight(offset: Int, height: Int, start: Int, end: Int) =
    (minOf(offset + height, end) - maxOf(offset, start)).coerceAtLeast(0)

// Only remove symmetric blank margins. Keep the full page height and a small gutter.
internal fun whiteMargin(width: Int, height: Int, read: (Int, IntArray) -> Unit): Int {
    val row = IntArray(width)
    var margin = width / 6
    var ink = false
    for (y in 0 until height) {
        read(y,row)
        for (x in row.indices) {
            val pixel = row[x]
            if ((pixel and 255) < 248 || ((pixel shr 8) and 255) < 248 || ((pixel shr 16) and 255) < 248) {
                ink = true
                margin = minOf(margin, x, width-1-x)
                if (margin == 0) return 0
            }
        }
    }
    return if (ink) (margin - width/50).coerceAtLeast(0) else 0
}

internal fun pageSize(width: Int, height: Int, screenW: Int, screenH: Int, margin: Int): Pair<Int,Int> {
    val ratio = minOf(screenW.toDouble() / (width - 2*margin), screenH.toDouble() / height)
    return (width*ratio).toInt().coerceAtLeast(1) to (height*ratio).toInt().coerceAtLeast(1)
}
