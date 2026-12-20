package com.recursivemarmot.margin

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit
import java.io.File

internal val pens = listOf(0xffffc641,0xff4cc4a0,0xffed83a0,0xff739ff5,0xffce7252)
internal fun penColor(id:Int) = Color(pens.getOrElse(id){pens.first()})
internal fun markerStyle(id:Int) = if(id==4) SpanStyle(textDecoration=TextDecoration.Underline)
    else SpanStyle(background=penColor(id).copy(alpha=.4f))
internal fun markIndex(text:String,quote:String,start:Int) =
    if(start>=0 && text.startsWith(quote,start)) start else text.indexOf(quote)

@Composable
fun MarkColors(value:Int,choose:(Int)->Unit) {
    Row(horizontalArrangement=Arrangement.SpaceEvenly,modifier=Modifier.fillMaxWidth()) {
        pens.indices.forEach { i ->
            IconButton({choose(i)}) {
                val label=listOf("金黄","薄荷","玫瑰","蓝色","下划线")[i]
                Box(Modifier.size(32.dp).then(if(value==i) Modifier.border(2.dp,colors.onSurface,CircleShape) else Modifier),
                    contentAlignment=Alignment.Center) {
                    if(i==4) Icon(Icons.Outlined.FormatUnderlined,label)
                    else Icon(Icons.Outlined.Circle,label,tint=penColor(i),modifier=Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
fun ReadingDeviceControls(volume:Boolean,brightness:Float?,turn:(Int)->Unit) {
    val owner = LocalContext.current as MainActivity
    val latest by rememberUpdatedState(turn)
    DisposableEffect(owner,volume) {
        if(volume) owner.volumeTurn = { latest(it) }
        onDispose { owner.volumeTurn=null }
    }
    DisposableEffect(owner) {
        val original=owner.window.attributes.screenBrightness
        onDispose { owner.window.attributes=owner.window.attributes.apply { screenBrightness=original } }
    }
    LaunchedEffect(brightness) {
        owner.window.attributes=owner.window.attributes.apply { screenBrightness=brightness ?: -1f }
    }
}

@Composable
fun PagePreview(file:File,page:Int,total:Int) {
    val preview by produceState<ImageBitmap?>(null,file,page) {
        value=null
        delay(120)
        value=withContext(Dispatchers.IO) {
            rendering.withPermit { runCatching { render(file,page,300).asImageBitmap() }.getOrNull() }
        }
    }
    Surface(shape=RoundedCornerShape(18.dp),shadowElevation=8.dp) {
        Column(Modifier.padding(12.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Box(Modifier.size(120.dp,156.dp),contentAlignment=Alignment.Center) {
                preview?.let { Image(it,null,Modifier.fillMaxSize()) } ?: CircularProgressIndicator(Modifier.size(22.dp))
            }
            Text("第 "+(page+1)+" 页 · "+((page+1L)*100/total)+"%",fontSize=13.sp)
        }
    }
}

@Composable
internal fun Modifier.lightGesture(enabled:Boolean,brightness:Float?,update:(Float)->Unit): Modifier {
    val current by rememberUpdatedState(brightness)
    return if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            val first=awaitFirstDown(false,PointerEventPass.Initial)
            if(first.position.x>size.width*.09f) return@awaitEachGesture
            val base=current ?: .5f
            var active=false
            while(true) {
                val change=awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                if(!change.pressed) break
                val dy=first.position.y-change.position.y
                if(!active && change.uptimeMillis-first.uptimeMillis>=viewConfiguration.longPressTimeoutMillis) break
                if(kotlin.math.abs(dy)>viewConfiguration.touchSlop) active=true
                if(active) {
                    change.consume()
                    update((base+dy/size.height).coerceIn(.04f,1f))
                }
            }
        }
    }
}

// Keep Compose selection handles but use the reader's own action strip.
internal object ReaderToolbar : androidx.compose.ui.platform.TextToolbar {
    override val status = androidx.compose.ui.platform.TextToolbarStatus.Hidden
    override fun hide() = Unit
    override fun showMenu(rect:androidx.compose.ui.geometry.Rect, onCopyRequested:(()->Unit)?,
        onPasteRequested:(()->Unit)?, onCutRequested:(()->Unit)?, onSelectAllRequested:(()->Unit)?) = Unit
}
