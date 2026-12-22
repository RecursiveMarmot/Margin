package com.recursivemarmot.margin

import android.app.*
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONArray
import java.io.File
import java.util.UUID

class ChapterService:Service(){
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        val channel="chapters"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel,"网文下载",NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        startForeground(17,Notification.Builder(this,channel).setContentTitle("Margin 正在下载章节")
            .setContentText("返回书架查看进度").setContentIntent(open)
            .setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).build())
        return START_NOT_STICKY
    }
    override fun onTimeout(startId:Int,fgsType:Int){stopSelf()}
}

internal fun catalogFile(dir:File,n:TxtNovel)=File(dir,UUID.nameUUIDFromBytes(n.hit.url.toByteArray()).toString()+".json")

internal fun saveCatalog(dir:File,n:TxtNovel){
    dir.mkdirs()
    val rows=JSONArray()
    for(ch in n.rows){
        require(!ch.locked)
        rows.put(JSONArray().put(ch.title).put(ch.url).put(ch.body))
    }
    val tmp=File.createTempFile("toc",".tmp",dir)
    try {
        tmp.writeText(JSONArray().put(n.hit.title).put(n.hit.url).put(n.hit.info).put(n.source).put(rows).toString())
        java.nio.file.Files.move(tmp.toPath(),catalogFile(dir,n).toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    } finally {tmp.delete()}
}

internal fun readCatalogs(dir:File)=dir.listFiles {f->f.extension=="json"}.orEmpty().mapNotNull { file->
    runCatching {
        val a=JSONArray(file.readText())
        val rows=a.getJSONArray(4)
        TxtNovel(Hit(a.getString(0),a.getString(2),a.getString(1)),List(rows.length()){
            val r=rows.getJSONArray(it)
            Episode(r.getString(0),r.getString(1),r.getString(2))
        },a.getString(3))
    }.getOrNull()
}

@Composable
internal fun ChapterPreview(n:TxtNovel,t:NovelTransfer,i:Int,go:(Int)->Unit,back:()->Unit){
    BackHandler(onBack=back)
    key(i){
        var retry by remember {mutableIntStateOf(0)}
        val ch=n.rows[i]
        val body by produceState<String?>(null,retry){
            value=null
            value=withContext(Dispatchers.IO){
                runCatching {
                    val f=t.part(n,i)
                    if(f.isFile) f.readText().removePrefix(ch.title.trim()).trim()
                    else checkedBody(ch)
                }.getOrDefault("")
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal=18.dp)){
            Row {
                TextButton(back){Text("目录")}
                Text(ch.title,Modifier.weight(1f).padding(vertical=12.dp),maxLines=2)
                val local by produceState(false,t.revision){
                    value=withContext(Dispatchers.IO){t.part(n,i).exists()}
                }
                TextButton({t.launchDownload(n,i..i,false)},enabled=!local && !t.running){
                    Text(if(local)"已下载" else "下载")
                }
            }
            Box(Modifier.weight(1f)){
                when(body){
                    null->Column(horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator()
                        Text("正在获取章节正文…",fontSize=13.sp,color=colors.onSurfaceVariant)
                    }
                    ""->TextButton({retry++}){Text("正文加载失败，点击重试")}
                    else->Text(body.orEmpty(),Modifier.verticalScroll(rememberScrollState()),fontSize=19.sp,lineHeight=33.sp)
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton({go(i-1)},enabled=i>0){Text("上一章")}
                Text("${i+1} / ${n.rows.size}",Modifier.padding(top=12.dp))
                TextButton({go(i+1)},enabled=i<n.rows.lastIndex){Text("下一章")}
            }
        }
    }
}
