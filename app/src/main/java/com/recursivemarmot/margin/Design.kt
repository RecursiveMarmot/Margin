package com.recursivemarmot.margin

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Panel(title:String,close:()->Unit,content:@Composable ColumnScope.()->Unit) {
    ModalBottomSheet(onDismissRequest=close, sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=colors.background,contentColor=colors.onBackground,
        shape=RoundedCornerShape(topStart=28.dp,topEnd=28.dp),
        dragHandle={ Box(Modifier.statusBarsPadding().padding(top=10.dp,bottom=6.dp).size(38.dp,5.dp)
            .background(colors.onSurface.copy(alpha=.18f),CircleShape)) }) {
        Row(Modifier.fillMaxWidth().padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(title,Modifier.weight(1f),fontSize=21.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
            IconButton(close) { Icon(Icons.Outlined.Close,"关闭",Modifier.background(colors.surfaceVariant,CircleShape).padding(6.dp).size(19.dp)) }
        }
        Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState())
            .padding(start=18.dp,end=18.dp,top=10.dp,bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}

@Composable
fun Group(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surface),content=content)
}

@Composable
fun Entry(icon:ImageVector,title:String,detail:String="",click:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(horizontal=16.dp,vertical=14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Icon(icon,null,tint=colors.primary,modifier=Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title,fontWeight=FontWeight.Medium)
            if(detail.isNotEmpty()) Text(detail,fontSize=13.sp,lineHeight=18.sp,color=colors.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight,null,tint=colors.onSurfaceVariant,modifier=Modifier.size(18.dp))
    }
}

@Composable
fun ToggleRow(title:String,checked:Boolean,set:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clickable { set(!checked) }.padding(horizontal=16.dp,vertical=4.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f))
        Switch(checked,set)
    }
}

@Composable
fun Segment(labels:List<String>,value:Int,choose:(Int)->Unit) {
    Row(Modifier.fillMaxWidth().background(colors.surfaceVariant,RoundedCornerShape(14.dp)).padding(4.dp)) {
        labels.forEachIndexed { i,label ->
            val active = i==value
            Surface(onClick={ choose(i) },modifier=Modifier.weight(1f),shape=RoundedCornerShape(11.dp),
                color=if(active) colors.surface else Color.Transparent,shadowElevation=if(active) 2.dp else 0.dp) {
                Box(Modifier.heightIn(min=42.dp).padding(3.dp),contentAlignment=Alignment.Center) {
                    Text(label,color=if(active) colors.onSurface else colors.onSurfaceVariant,
                        fontWeight=if(active) FontWeight.SemiBold else FontWeight.Normal,fontSize=14.sp)
                }
            }
        }
    }
}

internal val papers = listOf(0xfffcf6e8,0xffffffff,0xffe1ebdf,0xffebe8f4,0xffe1ebf1,0xffdfcdb4)
internal val paperNames = listOf("暖纸","纯白","松绿","雾紫","浅蓝","羊皮")
internal fun paperColor(index:Int) = Color(papers.getOrElse(index){papers.first()})
internal fun readingFont(index:Int) = when(index) {
    1 -> FontFamily.SansSerif
    2 -> FontFamily.Monospace
    else -> FontFamily.Serif
}

@Composable
fun PaperChooser(paper:Int,night:Boolean,choose:(Int)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        repeat(2) { row ->
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                repeat(3) { col ->
                    val id=row*3+col
                    val active=id==paper
                    val shape=RoundedCornerShape(15.dp)
                    Column(Modifier.weight(1f).clip(shape).background(paperColor(id))
                        .border(if(active) 2.dp else .5.dp,if(active) colors.primary else colors.outlineVariant,shape)
                        .clickable { choose(id) }.padding(12.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("Aa",fontSize=24.sp,fontFamily=FontFamily.Serif,color=Color(0xff302927),modifier=Modifier.weight(1f))
                            if(active) Icon(Icons.Outlined.CheckCircle,null,Modifier.size(17.dp),tint=Color(0xff843651))
                        }
                        Text(paperNames[id],fontSize=13.sp,color=Color(0xff554b45))
                    }
                }
            }
        }
        if(night) Text("选择纸色会切换到日间模式",fontSize=13.sp,color=colors.onSurfaceVariant)
    }
}

@Composable
fun Tool(icon:ImageVector,label:String,click:()->Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick=click).widthIn(min=56.dp)
        .padding(vertical=7.dp,horizontal=5.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Icon(icon,null,Modifier.size(23.dp))
        Text(label,fontSize=12.sp,lineHeight=18.sp)
    }
}
