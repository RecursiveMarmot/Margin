package com.recursivemarmot.margin

import java.io.File
import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit

@Composable
internal fun FigureView(file:File,page:Int,graphic:Graphic,full:Boolean,engage:()->Unit) {
    var large by remember { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(null,file,page,graphic) {
        value=withContext(Dispatchers.IO) {
            rendering.withPermit {
                val bitmap=try {render(file,page,1440)} catch (_:Exception) {return@withPermit null}
                val top=(bitmap.height*graphic.top).toInt().coerceIn(0,bitmap.height-1)
                val bottom=(bitmap.height*graphic.bottom).toInt().coerceIn(top+1,bitmap.height)
                val cut=Bitmap.createBitmap(bitmap,0,top,bitmap.width,bottom-top)
                if(cut!==bitmap) bitmap.recycle()
                cut.asImageBitmap()
            }
        }
    }
    val target=Modifier.pointerInput(Unit) { awaitEachGesture {
        awaitFirstDown(false,PointerEventPass.Initial)
        engage()
    } }
    Column(if(full) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),verticalArrangement=Arrangement.Center,
        horizontalAlignment=Alignment.CenterHorizontally) {
        image?.let { img ->
            Image(img,"原页图表",Modifier.fillMaxWidth().then(if(full) Modifier.weight(1f,fill=false)
                else Modifier.aspectRatio(img.width.toFloat()/img.height)).then(target).clickable { large=true })
            TextButton({large=true},target) { Text("放大查看原图") }
            if(large) Dialog(onDismissRequest={large=false},properties=DialogProperties(usePlatformDefaultWidth=false)) {
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                Box(Modifier.fillMaxSize().background(Color.Black).transformable(rememberTransformableState { factor,delta,_ ->
                    scale=(scale*factor).coerceIn(1f,6f)
                    offset=if(scale==1f) Offset.Zero else offset+delta
                })) {
                    Image(img,"图表细节",Modifier.fillMaxSize().graphicsLayer {
                        scaleX=scale;scaleY=scale
                        val dx=size.width*(scale-1)/2
                        val dy=size.height*(scale-1)/2
                        translationX=offset.x.coerceIn(-dx,dx);translationY=offset.y.coerceIn(-dy,dy)
                    })
                    TextButton({large=false},Modifier.align(Alignment.TopEnd).statusBarsPadding()) { Text("关闭",color=Color.White) }
                }
            }
        } ?: Text("图表加载中，亦可切回原版核对")
    }
}
