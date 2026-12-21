package com.recursivemarmot.margin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.zip.ZipFile

private val covers=object:LruCache<String,Bitmap>(6*1024*1024) {
    override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
}

private fun epubThumbnail(file:File):Bitmap? = ZipFile(file).use { zip ->
    val entry=zip.epubCoverEntry() ?: return@use null
    val options=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    zip.getInputStream(entry).use { BitmapFactory.decodeStream(it,null,options) }
    if(options.outWidth<=0 || options.outHeight<=0) return@use null
    options.inJustDecodeBounds=false
    options.inSampleSize=1
    options.inPreferredConfig=Bitmap.Config.RGB_565
    while(options.outWidth/options.inSampleSize>640 || options.outHeight/options.inSampleSize>900)
        options.inSampleSize*=2
    zip.getInputStream(entry).use { BitmapFactory.decodeStream(it,null,options) }
}

private val shades=listOf(0xff812939,0xff1a395b,0xff266054,0xff6f5037,0xff445277)

@Composable
internal fun ShelfCover(id:String,title:String,type:String,file:File?,small:Boolean=false) {
    val thumbnail by key(id) { produceState(covers.get(id),id) {
        if(file!=null && value==null && type in listOf("PDF","EPUB")) {
            value=withContext(Dispatchers.IO) {
                rendering.withPermit {
                    covers.get(id) ?: try {
                        val bitmap=if(type=="PDF") render(file,0,320) else epubThumbnail(file)
                        bitmap?.also { covers.put(id,it) }
                    } catch(_:Exception){ null }
                }
            }
        }
    } }
    val modifier=Modifier.fillMaxWidth().aspectRatio(.7f).clip(RoundedCornerShape(3.dp))
    val image=thumbnail
    if(image!=null) {
        Image(image.asImageBitmap(),null,modifier.border(.5.dp,colors.onSurface.copy(alpha=.1f)),
            contentScale=ContentScale.Crop)
    } else {
        val shade=Color(shades[(id.hashCode() and Int.MAX_VALUE)%shades.size])
        BoxWithConstraints(modifier.background(Brush.horizontalGradient(
            listOf(shade,Color.Black.copy(alpha=.23f),shade),endX=20f)).background(shade)) {
            val size=(maxWidth.value*.145f).coerceIn(8f,21f)
            Column(Modifier.fillMaxSize().padding(maxWidth*.065f)
                .border(.5.dp,Color(0x60ffefd3)).padding(maxWidth*.07f)) {
                Text(title,Modifier.weight(1f),color=Color(0xfffff3df),fontFamily=FontFamily.Serif,
                    fontSize=size.sp,lineHeight=(size*1.35f).sp,maxLines=4,overflow=TextOverflow.Ellipsis)
                if(!small) Text(type,color=Color(0xffe5cba6),fontSize=10.sp,maxLines=1)
            }
        }
    }
}
