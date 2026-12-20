package com.recursivemarmot.margin

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
internal fun CatalogRow(hit:Hit,count:Int,related:Boolean,open:()->Unit) {
    val title=hit.title.substringBefore(" · ")
    val palette=listOf(0xff794638,0xff305655,0xff485069,0xff704152,0xff665336)
    val ink=Color(palette[(title.hashCode() and Int.MAX_VALUE)%palette.size])
    Row(Modifier.fillMaxWidth().clickable(onClick=open).padding(vertical=14.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Surface(Modifier.size(60.dp,84.dp),shape=RoundedCornerShape(3.dp),color=ink,shadowElevation=2.dp) {
            Row {
                Spacer(Modifier.fillMaxHeight().width(5.dp).background(Color.Black.copy(alpha=.16f)))
                Column(Modifier.fillMaxSize().padding(horizontal=6.dp,vertical=8.dp)) {
                    HorizontalDivider(color=Color.White.copy(alpha=.6f))
                    Text(title.take(12),Modifier.padding(top=5.dp).weight(1f),fontFamily=FontFamily.Serif,
                        fontSize=11.sp,lineHeight=14.sp,color=Color.White,maxLines=3,overflow=TextOverflow.Ellipsis)
                    Text(hit.format ?: "Margin",fontSize=9.sp,lineHeight=10.sp,color=Color.White.copy(alpha=.8f))
                }
            }
        }
        Column(Modifier.weight(1f).padding(start=14.dp)) {
            Text(hit.title,fontFamily=FontFamily.Serif,fontSize=17.sp,lineHeight=22.sp,
                fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(hit.info,Modifier.padding(vertical=4.dp),fontSize=13.sp,lineHeight=18.sp,
                color=colors.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text((if(related) "相关资料 · " else "")+access(hit)+(if(count>1) "  ·  $count 个来源与版本" else ""),
                color=colors.primary,fontSize=12.sp,lineHeight=17.sp)
        }
    }
    HorizontalDivider(color=colors.outlineVariant.copy(alpha=.55f))
}
