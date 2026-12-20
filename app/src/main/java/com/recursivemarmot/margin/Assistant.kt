package com.recursivemarmot.margin

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

private fun failure(e:Exception)=when(e) {
    is RangeTooLong -> "范围超过 8 万字，请缩小范围"
    is ModelError -> when(e.status) {
        401,403 -> "请在设置中检查模型密钥与权限"
        402,429 -> "模型余额或配额不足，稍后重试"
        else -> "模型服务返回 HTTP "+e.status
    }
    is java.io.IOException -> "连接或读取失败，请检查网络和文件"
    is org.json.JSONException -> "未能解析模型回复，请重试"
    else -> "操作失败，请检查文件、模型配置或重试"
}

@Composable
fun Assistant(vm:LibraryModel,book:Book,page:Int,selection:String,regions:String,
              navigate:(Passage)->Unit,close:()->Unit) {
    val tasks=listOf(Task.TRANSLATE,Task.EXPLAIN,Task.ASK,Task.SUMMARY)
    var task by remember { mutableStateOf(if(selection.isBlank()) Task.ASK else Task.TRANSLATE) }
    var question by remember { mutableStateOf("") }
    var start by remember { mutableStateOf((page+1).toString()) }
    var end by remember { mutableStateOf((page+1).toString()) }
    var whole by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf(emptyList<Passage>()) }
    var parts by remember { mutableStateOf(emptyList<Answer>()) }
    var preview by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope=rememberCoroutineScope()
    val unit=if(book.type=="PDF") "页" else "位置"
    fun reset() {
        rows=emptyList();parts=emptyList();preview=false;info="";saved=false
    }
    fun startJob(block:suspend ()->Unit) {
        busy=true
        job=scope.launch {
            try { block() }
            catch(e:CancellationException){ info="已停止，已完成的结果已保留";throw e }
            catch(e:Exception){ info=failure(e) }
            finally { busy=false;draft="" }
        }
    }
    fun prepare() {
        reset()
        val a=start.toIntOrNull() ?: 0
        val z=end.toIntOrNull() ?: 0
        if(task==Task.SUMMARY && (a<1 || z<a || z>book.total || z-a>=100)) {
            info="请选择有效范围，一次最多 100 个位置";return
        }
        if(task==Task.ASK && question.isBlank()) { info="请先输入问题";return }
        if(task in listOf(Task.TRANSLATE,Task.EXPLAIN) && selection.isBlank()) {
            info="请先在正文选中需要处理的词句";return
        }
        startJob {
            info="正在本机准备材料…"
            val material=when {
                task==Task.TRANSLATE || task==Task.EXPLAIN -> listOf(Passage(book.id,book.title,page,selection))
                task==Task.ASK && whole -> withContext(Dispatchers.IO) {
                    var matches=emptyList<Passage>()
                    visitPages(vm.file(book.id),book,0 until book.total) { i,text ->
                        if(text.isNotBlank()) {
                            val candidates=text.chunked(1800).map { Passage(book.id,book.title,i,it) }
                            matches=relevant(matches+candidates,question,5)
                        }
                    }
                    matches
                }
                else -> withContext(Dispatchers.IO) {
                    val data=mutableListOf<Passage>()
                    val range=if(task==Task.SUMMARY) (a-1)..(z-1) else page..page
                    var length=0
                    visitPages(vm.file(book.id),book,range) { i,text ->
                        length+=text.length
                        if(length>80000) throw RangeTooLong()
                        if(text.isNotBlank()) data+=Passage(book.id,book.title,i,text)
                    }
                    data
                }
            }
            val prepared=material
            when {
                prepared.isEmpty() -> info="未找到相关文字。请换用书中关键词，扫描件需要 OCR。"
                task!=Task.SUMMARY && prepared.sumOf { it.text.length }>16000 -> info="材料过长，请缩小选区或减少笔记"
                else -> {
                    rows=prepared
                    preview=true
                    info=if(task==Task.SUMMARY && material.size<z-a+1) "已跳过无文字的位置，请核对范围" else ""
                }
            }
        }
    }
    fun batches()=if(task==Task.SUMMARY) summaryBatches(rows) else listOf(rows)
    fun send() {
        startJob {
            if(withContext(Dispatchers.IO) { vm.gateway.active()==null }) {
                info="请先在设置中保存模型与密钥";return@startJob
            }
            val groups=batches()
            for(i in parts.size until groups.size) {
                info="正在生成 "+(i+1)+" / "+groups.size
                val input=groups[i]
                val prompt=promptFor(task,if(task==Task.ASK) question else "",input)
                val answer=vm.gateway.structured(prompt,2400,{draft=it}) { raw ->
                    val result=parseAnswer(task,raw,input)
                    if(task==Task.TRANSLATE) require(validTranslation(selection,result.body))
                    if(task==Task.ASK || task==Task.SUMMARY) {
                        val claims=org.json.JSONObject(raw.substringAfter('{').let {"{"+it.substringBeforeLast('}')+"}"}).getJSONArray("claims")
                        require(claims.length()==0 || result.sources.isNotEmpty())
                    }
                    result
                }
                draft=""
                parts=parts+answer
            }
            info="已完成 · AI 生成，请核对原文"
        }
    }
    Panel("阅读助手",{job?.cancel();close()}) {
        if(!preview && !busy) {
            Segment(tasks.map { it.label },tasks.indexOf(task)) { task=tasks[it];reset() }
            Text(book.title+" · "+unit+" "+(page+1),color=colors.primary)
            when(task) {
                Task.ASK -> {
                    Segment(listOf("当前位置","全书"),if(whole) 1 else 0){whole=it==1}
                    OutlinedTextField(question,{question=it.take(600)},label={Text("想了解什么？")},maxLines=4)
                    Text("用书中关键词提问。发送前可核对引用范围。",color=colors.onSurfaceVariant)
                }
                Task.SUMMARY -> {
                    Text("章节总结 · 请按章节起止$unit 手选范围，共 "+book.total+" 个位置。长章节按段汇总。")
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(start,{start=it.filter(Char::isDigit).take(7)},Modifier.weight(1f),label={Text("起始")})
                        OutlinedTextField(end,{end=it.filter(Char::isDigit).take(7)},Modifier.weight(1f),label={Text("结束")})
                    }
                }
                else -> Text(selection.ifBlank { "请先长按正文选取文字。" })
            }
            Button(::prepare) { Text("预览发送内容") }
        }
        if(info.isNotBlank()) Text(info,color=colors.primary)
        if(busy) {
            if(draft.isNotBlank()) Text("生成中 · 尚未核验\n"+draft,lineHeight=26.sp)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton({job?.cancel()}){Text("停止")}
        }
        if(preview && !busy && parts.size<batches().size) {
            val groups=batches()
            val sendRows=groups.drop(parts.size).flatten()
            Text("将发送至设置中的模型 · "+sendRows.sumOf { it.text.length }+" 字 · 剩余 "+(groups.size-parts.size)+" 次请求。异常时每次最多重试一次，可能计费。结果加密缓存在本机。")
            if(task==Task.ASK) Text(question)
            Row {
                Button(::send) { Text(if(parts.isEmpty()) "确认发送" else "继续生成") }
                TextButton(::reset) { Text("重新选择") }
            }
            sendRows.forEach { row ->
                Text(row.label,color=colors.primary)
                Text(row.text)
            }
        }
        val displayed=remember(parts,task) {
            if(task==Task.SUMMARY && parts.size>1) listOf(mergeSummaries(parts)) else parts
        }
        if(task==Task.SUMMARY && parts.size>1) Text("章节摘要 · 已合并 "+parts.size+" 段")
        displayed.forEachIndexed { i,a ->
            if(displayed.size>1) Text("第 "+(i+1)+" 部分",color=colors.primary)
            SelectionContainer { Text(a.body,lineHeight=26.sp) }
            if(task==Task.TRANSLATE && numberWarning(selection,a.body)) Text("译文数字或单位可能有变化，请对照原文。",color=colors.error)
            a.sources.forEachIndexed { j,ref ->
                Column(Modifier.fillMaxWidth().clickable { navigate(ref) }.padding(vertical=6.dp)) {
                    Text("["+(j+1)+"] "+ref.label+" ↗",color=colors.primary)
                    Text(ref.text,color=colors.onSurfaceVariant)
                }
            }
        }
        if(preview && !busy && parts.size==batches().size) {
            if(parts.any { it.sources.isNotEmpty() }) {
                Button({
                    val refs=displayed.flatMap { it.sources }
                    val first=refs.first()
                    val text=displayed.joinToString("\n\n") { a ->
                        a.body+"\n"+a.sources.mapIndexed { j,r -> "["+(j+1)+"] "+r.label }.joinToString("\n")
                    }
                    vm.save(Note(book=first.book,title=first.title,page=first.page,quote=first.text,
                        thought="AI · "+task.label+"\n"+(if(task==Task.ASK) question+"\n" else "")+text,
                        bookmark=false,citations=encodeRefs(refs),regions=if(first.text==selection) regions else ""))
                    saved=true
                },enabled=!saved) { Text(if(saved) "已保存到笔记" else "保存到笔记") }
            }
            TextButton(::reset) { Text("继续使用助手") }
        }
    }
}

class RangeTooLong:Exception()
fun summaryBatches(rows:List<Passage>):List<List<Passage>> {
    val result=mutableListOf<List<Passage>>()
    var current=mutableListOf<Passage>()
    var length=0
    for(row in rows) for(piece in row.text.chunked(6000)) {
        if(length+piece.length>6000) {
            result+=current;current=mutableListOf();length=0
        }
        current+=row.copy(text=piece);length+=piece.length
    }
    if(current.isNotEmpty()) result+=current
    return result
}
