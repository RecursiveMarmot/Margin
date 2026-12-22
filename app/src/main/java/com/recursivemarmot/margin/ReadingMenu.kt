package com.recursivemarmot.margin

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.io.File

internal const val MENU_NONE=-1
internal const val MENU_TOC=0
internal const val MENU_NOTES=1
internal const val MENU_PROGRESS=2
internal const val MENU_THEME=3
internal const val MENU_FORMAT=4

internal val LocalReaderBackground=staticCompositionLocalOf { Color.Unspecified }
internal val LocalReaderCollapse=staticCompositionLocalOf<()->Unit> { {} }

@Composable
private fun menuBackground():Color {
    val value=LocalReaderBackground.current
    return if(value==Color.Unspecified) colors.surface else value
}

private fun Modifier.collapseDrag(onCollapse:()->Unit)=pointerInput(Unit) {
    val threshold=36.dp.toPx()
    var total=0f
    detectVerticalDragGestures(
        onDragStart={ total=0f },
        onVerticalDrag={ change,amount -> change.consume(); total+=amount },
        onDragEnd={ if(total>threshold) onCollapse() },
        onDragCancel={ total=0f }
    )
}

@Composable
internal fun ReadingMenuBar(active:Int,onSelect:(Int)->Unit) {
    val collapse=LocalReaderCollapse.current
    val icons=listOf<ImageVector>(Icons.Outlined.Menu,Icons.Outlined.Edit,
        Icons.Outlined.RadioButtonUnchecked,Icons.Outlined.LightMode,Icons.Outlined.TextFields)
    val labels=listOf("目录","笔记","进度","主题","排版")
    Column(Modifier.fillMaxWidth().background(menuBackground()).collapseDrag(collapse)) {
        HorizontalDivider(color=colors.outlineVariant.copy(alpha=.65f))
        Row(Modifier.fillMaxWidth().height(54.dp),verticalAlignment=Alignment.CenterVertically) {
            icons.forEachIndexed { i,icon ->
                val selected=i==active
                val tint by animateColorAsState(if(selected) colors.primary else colors.onSurfaceVariant,
                    tween(180),label="menuIconTint")
                val pill by animateColorAsState(if(selected) colors.primary.copy(alpha=.15f) else Color.Transparent,
                    tween(180),label="menuIconPill")
                val mark by animateColorAsState(if(selected) colors.primary else Color.Transparent,
                    tween(180),label="menuIconMark")
                val scale by animateFloatAsState(if(selected) 1.06f else 1f,tween(180),label="menuIconScale")
                Column(Modifier.weight(1f).fillMaxHeight().clickable { onSelect(i) },
                    horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.Center) {
                    Box(Modifier.size(46.dp,27.dp).graphicsLayer { scaleX=scale; scaleY=scale }
                        .clip(RoundedCornerShape(14.dp)).background(pill),contentAlignment=Alignment.Center) {
                        Icon(icon,labels[i],Modifier.size(23.dp),tint=tint)
                    }
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.width(14.dp).height(3.dp).clip(CircleShape).background(mark))
                }
            }
        }
    }
}

@Composable
private fun MenuSheet(content:@Composable ColumnScope.()->Unit) {
    val collapse=LocalReaderCollapse.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart=24.dp,topEnd=24.dp)).background(menuBackground())) {
        Box(Modifier.fillMaxWidth().height(28.dp).collapseDrag(collapse),contentAlignment=Alignment.Center) {
            Box(Modifier.size(36.dp,4.dp).background(colors.onSurface.copy(alpha=.18f),CircleShape))
        }
        content()
    }
}

@Composable
private fun PillButton(text:String,onClick:()->Unit,modifier:Modifier=Modifier) {
    Surface(onClick=onClick,modifier=modifier,shape=RoundedCornerShape(15.dp),
        color=colors.surfaceVariant.copy(alpha=.55f)) {
        Box(Modifier.heightIn(min=44.dp).padding(horizontal=12.dp),contentAlignment=Alignment.Center) {
            Text(text,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FormatButton(text:String,onClick:()->Unit,modifier:Modifier=Modifier) {
    Surface(onClick=onClick,modifier=modifier,shape=RoundedCornerShape(15.dp),
        color=colors.surfaceVariant.copy(alpha=.55f)) {
        Row(Modifier.heightIn(min=42.dp).padding(horizontal=10.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
            Text(text,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,fill=false))
            Icon(Icons.Outlined.ChevronRight,null,Modifier.size(16.dp),tint=colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CardAction(icon:ImageVector,label:String,onClick:()->Unit,modifier:Modifier=Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick=onClick).padding(vertical=8.dp,horizontal=4.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Icon(icon,null,Modifier.size(23.dp),tint=colors.onSurfaceVariant)
        Text(label,fontSize=12.sp,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
internal fun DirectoryPanel(
    chapters:List<Chapter>,currentPage:Int,total:Int,notes:List<Note>,
    busy:Boolean,ready:Boolean,onBuild:()->Unit,
    onOpen:(Int)->Unit,onBookmark:()->Unit,hasBookmark:Boolean,onEdit:(Note)->Unit,
    previous:Int,onRestore:()->Unit
) {
    var kind by remember { mutableStateOf(0) }
    MenuSheet {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Segment(listOf("目录","书签","批注"),kind) { kind=it }
            Crossfade(targetState=kind,animationSpec=tween(180),label="directoryTab") { tab ->
                when(tab) {
                    0 -> Column(Modifier.fillMaxWidth()) {
                        DirectoryList(chapters,currentPage,total,notes,busy,ready,onBuild,onOpen,onBookmark,hasBookmark,previous,onRestore)
                    }
                    1,2 -> MarkList(notes.filter { if(tab==1) it.bookmark else !it.bookmark },onOpen,onEdit)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.DirectoryList(
    chapters:List<Chapter>,currentPage:Int,total:Int,notes:List<Note>,
    busy:Boolean,ready:Boolean,onBuild:()->Unit,
    onOpen:(Int)->Unit,onBookmark:()->Unit,hasBookmark:Boolean,
    previous:Int,onRestore:()->Unit
) {
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(chapters.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(vertical=28.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Text(if(ready) "未发现章节标题，可通过进度条跳转" else "正在准备目录",color=colors.onSurfaceVariant)
            if(!ready && !busy) TextButton(onBuild) { Text("生成目录") }
        }
        return
    }
    val branches=remember(chapters) {
        chapters.indices.filter { (chapters.getOrNull(it+1)?.depth ?: 0)>chapters[it].depth }.toSet()
    }
    var closed by remember { mutableStateOf(emptySet<Int>()) }
    val visible=remember(chapters,closed) { visibleRows(chapters,closed) }
    val active=remember(chapters,currentPage) {
        chapters.indices.filter { chapters[it].page<=currentPage }
            .maxByOrNull { chapters[it].page.toLong()*100000+it }
    }
    if(branches.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
        Text("共 ${chapters.size} 项",Modifier.weight(1f),fontSize=13.sp,color=colors.onSurfaceVariant)
        TextButton({ closed=branches }) { Text("全部折叠",fontSize=13.sp) }
        TextButton({ closed=emptySet() }) { Text("全部展开",fontSize=13.sp) }
    }
    // Keep the toolbar and footer outside the scrollable chapter viewport.
    LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false).heightIn(max=360.dp)) {
        items(visible,key={it}) { i ->
            val chapter=chapters[i]
            val isActive=i==active
            Column {
                Row(Modifier.fillMaxWidth()
                    .background(if(isActive) colors.primary.copy(alpha=.07f) else Color.Transparent,RoundedCornerShape(10.dp))
                    .clickable { onOpen(chapter.page) }
                    .padding(start=(chapter.depth.coerceAtMost(5)*14).dp,end=14.dp)
                    .heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(i in branches) IconButton({ closed=if(i in closed) closed-i else closed+i }) {
                        Icon(if(i in closed) Icons.Outlined.ChevronRight else Icons.Outlined.ExpandMore,
                            if(i in closed) "展开" else "折叠",Modifier.size(20.dp))
                    } else Spacer(Modifier.width(if(branches.isEmpty()) 4.dp else 40.dp))
                    Column(Modifier.weight(1f).padding(vertical=8.dp).padding(end=8.dp)) {
                        if(isActive) {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                Icon(Icons.Outlined.MenuBook,null,Modifier.size(17.dp),tint=colors.primary)
                                Text("当前读到",fontSize=12.sp,color=colors.primary,fontWeight=FontWeight.Medium)
                            }
                            Text(chapter.title,Modifier.padding(top=3.dp),fontSize=14.sp,fontWeight=FontWeight.SemiBold,
                                maxLines=2,overflow=TextOverflow.Ellipsis)
                            TextButton({ onBookmark() },contentPadding=PaddingValues(0.dp)) {
                                Text(if(hasBookmark) "移除书签" else "添加书签",fontSize=12.sp)
                            }
                        } else {
                            Text(chapter.title,fontSize=15.sp,lineHeight=20.sp,
                                color=if(i in branches) colors.onSurface else colors.onSurface.copy(alpha=.9f),
                                fontWeight=if(i in branches) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    Text((chapter.page+1).toString(),fontSize=13.sp,color=colors.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(horizontal=8.dp),color=colors.outlineVariant.copy(alpha=.45f))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(bottom=4.dp),verticalAlignment=Alignment.CenterVertically) {
        if(previous in 0 until total && previous!=currentPage)
            TextButton(onRestore) { Text("回到上次位置 · 第 ${previous+1} 页",fontSize=12.sp) }
        Spacer(Modifier.weight(1f))
        TextButton({ onOpen(total-1) }) { Text("去底部",fontSize=12.sp) }
    }
}

@Composable
private fun MarkList(marks:List<Note>,onOpen:(Int)->Unit,onEdit:(Note)->Unit) {
    if(marks.isEmpty()) {
        Box(Modifier.fillMaxWidth().heightIn(min=150.dp),contentAlignment=Alignment.Center) {
            Text("这里还没有记录",color=colors.onSurfaceVariant)
        }
        return
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max=360.dp)) {
        items(marks.sortedBy { it.page },key={it.id}) { mark ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(mark.page) }.padding(start=4.dp,end=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical=11.dp)) {
                    Text("第 ${mark.page+1} 页",color=colors.primary,fontSize=12.sp)
                    Text(mark.thought.ifBlank { mark.quote }.ifBlank { if(mark.bookmark) "书签" else "笔记" },
                        Modifier.padding(top=2.dp),maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=15.sp)
                }
                IconButton({ onEdit(mark) }) { Icon(Icons.Outlined.Edit,"编辑记录",Modifier.size(19.dp)) }
            }
            HorizontalDivider(color=colors.outlineVariant.copy(alpha=.45f))
        }
    }
}

@Composable
internal fun NotesPanel(
    book:Book,file:File?,notes:List<Note>,minutes:Int,
    onOpen:(Note)->Unit,onNew:()->Unit,onAssistant:()->Unit,onExport:()->Unit,
    rich:Boolean,formatted:Boolean,onToggleRich:()->Unit,hasBookmark:Boolean,onBookmark:()->Unit
) {
    var kind by remember { mutableStateOf(0) }
    MenuSheet {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Segment(listOf("笔记","书签"),kind) { kind=it }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(colors.surfaceVariant.copy(alpha=.45f))) {
                Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(book.title,fontSize=19.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text("时长 ${minutes.coerceAtLeast(1)} 分",fontSize=13.sp,color=colors.onSurfaceVariant)
                    }
                    Box(Modifier.width(54.dp).height(74.dp)) { ShelfCover(book.id,book.title,book.type,file,true) }
                }
                HorizontalDivider(Modifier.padding(horizontal=14.dp),color=colors.outlineVariant.copy(alpha=.5f))
                Row(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=2.dp)) {
                    CardAction(Icons.Outlined.Edit,"写笔记",onNew,Modifier.weight(1f))
                    CardAction(Icons.Outlined.AutoAwesome,"AI 助手",onAssistant,Modifier.weight(1f))
                    CardAction(Icons.Outlined.Share,"导出笔记",onExport,Modifier.weight(1f))
                    if(formatted) CardAction(Icons.Outlined.Image,if(rich) "文字模式" else "图文模式",onToggleRich,Modifier.weight(1f))
                    else CardAction(if(hasBookmark) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                        if(hasBookmark) "移除书签" else "添加书签",onBookmark,Modifier.weight(1f))
                }
            }
            Crossfade(targetState=kind,animationSpec=tween(180),label="notesTab") { tab ->
                val visible=notes.filter { if(tab==0) !it.bookmark else it.bookmark }.sortedBy { it.page }
                if(visible.isEmpty()) {
                    Column(Modifier.fillMaxWidth().heightIn(min=150.dp).padding(vertical=22.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        Text("你可以在这里记录本书的想法、划线、书签",fontSize=15.sp,lineHeight=23.sp,
                            color=colors.onSurfaceVariant,textAlign=TextAlign.Center)
                        TextButton(onNew) { Text("写一条笔记") }
                    }
                } else LazyColumn(Modifier.fillMaxWidth().heightIn(max=280.dp)) {
                    items(visible,key={it.id}) { note ->
                        Row(Modifier.fillMaxWidth().clickable { onOpen(note) }.padding(vertical=11.dp),
                            verticalAlignment=Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                if(note.quote.isNotBlank())
                                    Text(note.quote,maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=14.sp,
                                        color=colors.onSurfaceVariant)
                                if(note.thought.isNotBlank())
                                    Text(note.thought,Modifier.padding(top=3.dp),maxLines=2,overflow=TextOverflow.Ellipsis,
                                        fontSize=15.sp)
                                Text("第 ${note.page+1} 页",Modifier.padding(top=3.dp),fontSize=12.sp,color=colors.primary)
                            }
                            Icon(Icons.Outlined.ChevronRight,null,Modifier.size(18.dp),tint=colors.onSurfaceVariant)
                        }
                        HorizontalDivider(color=colors.outlineVariant.copy(alpha=.45f))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProgressPanel(
    page:Int,total:Int,noteCount:Int,minutes:Int,chapterTitle:String?,chapterPercent:Int,
    previous:Int,autoTurn:Boolean,
    onSeek:(Int)->Unit,onRestore:()->Unit,onAutoTurn:()->Unit,onDetails:()->Unit
) {
    var drag by remember { mutableFloatStateOf(-1f) }
    val value=if(drag>=0) drag else page.toFloat()
    val percent=((page+1)*100/total.coerceAtLeast(1)).coerceIn(0,100)
    MenuSheet {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth().padding(top=4.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("$percent%",fontSize=22.sp,fontWeight=FontWeight.Bold)
                    Text("共 $total 页",fontSize=12.sp,color=colors.onSurfaceVariant)
                }
                Box(Modifier.width(1.dp).height(36.dp).background(colors.outlineVariant))
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("${minutes.coerceAtLeast(1)}分钟",fontSize=22.sp,fontWeight=FontWeight.Bold)
                    Text("阅读时长",fontSize=12.sp,color=colors.onSurfaceVariant)
                }
                Box(Modifier.width(1.dp).height(36.dp).background(colors.outlineVariant))
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("${noteCount}条",fontSize=22.sp,fontWeight=FontWeight.Bold)
                    Text("笔记",fontSize=12.sp,color=colors.onSurfaceVariant)
                }
            }
            Slider(value=value,onValueChange={ drag=it },valueRange=0f..(total-1).coerceAtLeast(1).toFloat(),
                onValueChangeFinished={ if(drag>=0) onSeek(drag.toInt()); drag=-1f },
                modifier=Modifier.fillMaxWidth(),
                colors=SliderDefaults.colors(inactiveTrackColor=colors.surfaceVariant))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("第 ${if(drag>=0) drag.toInt()+1 else page+1} / $total 页",fontSize=13.sp)
                    chapterTitle?.let {
                        Text("$it · 章节 $chapterPercent%",fontSize=12.sp,color=colors.onSurfaceVariant,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                if(previous in 0 until total && previous!=page)
                    TextButton(onRestore) { Text("上次读到这里",fontSize=12.sp) }
            }
            Row(Modifier.fillMaxWidth().padding(bottom=6.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                PillButton("阅读明细",onDetails,Modifier.weight(1f))
                PillButton(if(autoTurn) "停止自动翻页" else "开启自动翻页",onAutoTurn,Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun ThemePanel(
    theme:Int,night:Boolean,paper:Int,brightness:Float?,
    originalPdf:Boolean,darken:Boolean,trim:Boolean,
    onTheme:(Int)->Unit,onPaper:(Int)->Unit,onBrightness:(Float?)->Unit,
    onDarken:(Boolean)->Unit,onTrim:(Boolean)->Unit
) {
    MenuSheet {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(bottom=8.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Outlined.BrightnessLow,"亮度",Modifier.size(22.dp))
                Slider(brightness ?: .5f,{ onBrightness(it) },Modifier.weight(1f),valueRange=.04f..1f)
                TextButton({ onBrightness(null) }) { Text(if(brightness==null) "跟随系统" else "还原") }
            }
            Segment(listOf("跟随系统","日间","夜间"),theme,onTheme)
            PaperChooser(paper,night,onPaper)
            if(originalPdf) Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
                ToggleRow("夜间压暗原页",darken) { onDarken(it) }
                ToggleRow("自动收窄白边",trim) { onTrim(it) }
            }
        }
    }
}

@Composable
internal fun FormatPanel(
    showTextOptions:Boolean,
    size:Int,onSize:(Int)->Unit,
    margin:Int,onMargin:(Int)->Unit,
    spacing:Int,onSpacing:(Int)->Unit,
    fontIndex:Int,onFont:(Int)->Unit,
    indent:Int,onIndent:(Int)->Unit,
    onReset:()->Unit,
    header:@Composable ColumnScope.()->Unit = {},
    pageSettings:@Composable ColumnScope.()->Unit
) {
    var expanded by remember { mutableStateOf(-1) }
    val fontName=listOf("衬线体","无衬线","等宽").getOrElse(fontIndex){"衬线体"}
    MenuSheet {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp).padding(bottom=8.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            header()
            if(showTextOptions) {
                Row(Modifier.fillMaxWidth().padding(top=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("A",fontSize=14.sp,color=colors.onSurfaceVariant)
                    Slider(size.toFloat(),{ onSize(it.toInt()) },Modifier.weight(1f),valueRange=14f..32f)
                    Text("A",fontSize=24.sp,color=colors.onSurfaceVariant)
                    Surface(shape=CircleShape,color=colors.surfaceVariant.copy(alpha=.75f),
                        modifier=Modifier.padding(start=4.dp)) {
                        Text("$size",Modifier.padding(horizontal=9.dp,vertical=4.dp),fontSize=13.sp,
                            fontWeight=FontWeight.SemiBold)
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    PillSegment(listOf("小","标准","大"),margin,onMargin,Modifier.weight(1f))
                    PillSegment(listOf("紧","标准","松"),spacing,onSpacing,Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    FormatButton(fontName,{ expanded=if(expanded==0) -1 else 0 },Modifier.weight(1f))
                    FormatButton("首行缩进",{ expanded=if(expanded==1) -1 else 1 },Modifier.weight(1f))
                    FormatButton("翻页方式",{ expanded=if(expanded==2) -1 else 2 },Modifier.weight(1f))
                }
                AnimatedVisibility(expanded==0,enter=expandVertically(tween(180))+fadeIn(tween(150)),
                    exit=shrinkVertically(tween(150))+fadeOut(tween(100))) {
                    Segment(listOf("衬线","无衬线","等宽"),fontIndex,onFont)
                }
                AnimatedVisibility(expanded==1,enter=expandVertically(tween(180))+fadeIn(tween(150)),
                    exit=shrinkVertically(tween(150))+fadeOut(tween(100))) {
                    Column {
                        Segment(listOf("保留原文","首行缩进","无缩进"),indent,onIndent)
                        Text("首行缩进仅调整阅读排版，不修改原文件。",fontSize=12.sp,color=colors.onSurfaceVariant)
                    }
                }
                AnimatedVisibility(expanded==2,enter=expandVertically(tween(180))+fadeIn(tween(150)),
                    exit=shrinkVertically(tween(150))+fadeOut(tween(100))) {
                    Column { pageSettings() }
                }
                TextButton(onReset) { Text("恢复默认排版",fontSize=13.sp) }
            } else {
                pageSettings()
            }
        }
    }
}

@Composable
private fun PillSegment(labels:List<String>,value:Int,choose:(Int)->Unit,modifier:Modifier=Modifier) {
    Row(modifier.background(colors.surfaceVariant,CircleShape).padding(4.dp)) {
        labels.forEachIndexed { i,label ->
            val active=i==value
            Surface(onClick={ choose(i) },modifier=Modifier.weight(1f),shape=CircleShape,
                color=if(active) colors.surface else Color.Transparent,
                shadowElevation=if(active) 1.dp else 0.dp) {
                Box(Modifier.heightIn(min=38.dp).padding(horizontal=4.dp),contentAlignment=Alignment.Center) {
                    Text(label,color=if(active) colors.onSurface else colors.onSurfaceVariant,
                        fontWeight=if(active) FontWeight.SemiBold else FontWeight.Normal,fontSize=13.sp,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}
