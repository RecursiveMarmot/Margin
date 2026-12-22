package com.recursivemarmot.margin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
internal fun ZAccounts(vm:LibraryModel,close:()->Unit) {
    val pool=vm.zPool
    var login by rememberSaveable { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<ZSlot?>(null) }
    var remove by remember { mutableStateOf<ZSlot?>(null) }
    var error by remember { mutableStateOf("") }
    val today=zToday()
    val idle=vm.status.isEmpty()
    val account=pool.slots.find { it.id==login }
    BackHandler(onBack=close)
    if(account!=null) {
        ZLibrary(vm,zHome,account.id,true){ login=null }
        return
    }
    val ready=pool.slots.filter { it.ready && (pool.supported || it.id==DEFAULT_Z) }
    val colors=MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(close){ Text("返回") }
                Text("账号额度池",Modifier.weight(1f),fontSize=22.sp,fontWeight=FontWeight.Bold)
                TextButton({edit=ZSlot("","")},enabled=pool.supported && idle){Text("添加账号")}
            }
        }
        item {
            Card(colors=CardDefaults.cardColors(containerColor=colors.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Text("Z-Library · 今日预计剩余")
                    Text("${ready.sumOf { it.remaining(today) }} / ${ready.size*DAILY_Z} 本",fontSize=30.sp,fontWeight=FontWeight.Bold)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("用完后切换已确认账号",Modifier.weight(1f))
                        Switch(pool.auto && pool.supported,{pool.automatic(it)},enabled=pool.supported && idle)
                    }
                    Text("按每账号每天 10 本估算，手机零点重置。仅统计本机成功新增的书，重复导入和失败不计。实际额度以站点为准，可在编辑中校准。",fontSize=13.sp)
                }
            }
        }
        item {
            Text("首次请在站内登录，再点「确认已登录」。每个账号使用独立会话，过期后需重新登录。请勿重复添加同一账号。",fontSize=14.sp,color=colors.onSurfaceVariant)
            if(!pool.supported) Text("当前 WebView 不支持多账号，请更新系统 WebView。",color=colors.error)
            if(!idle) Text(vm.status)
            if(error.isNotEmpty()) Text(error,color=colors.error)
        }
        items(pool.slots,key={it.id}) { slot ->
            val usable=idle && (slot.id==DEFAULT_Z || pool.supported)
            Surface(shape=MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(slot.label+if(slot.id==pool.active) " · 当前" else "",fontWeight=FontWeight.Bold)
                    Text(if(slot.ready) "预计剩余 ${slot.remaining(today)} / 10 本" else "未确认登录 · 未计入总额",
                        color=colors.onSurfaceVariant,fontSize=14.sp)
                    Row {
                        TextButton({login=slot.id},enabled=usable){Text("登录")}
                        TextButton({pool.select(slot.id)},enabled=usable && slot.id!=pool.active){Text("切换")}
                        TextButton({edit=slot},enabled=idle){Text("编辑")}
                        if(slot.id!=DEFAULT_Z) TextButton({remove=slot},enabled=usable){Text("移除",color=colors.error)}
                    }
                }
            }
        }
    }
    edit?.let { slot ->
        var name by remember { mutableStateOf(slot.label) }
        var left by remember { mutableStateOf(slot.remaining(today).toString()) }
        var readyFlag by remember { mutableStateOf(slot.ready) }
        val valid=name.isNotBlank() && pool.slots.none { it.id!=slot.id && it.label.equals(name.trim(),true) }
        AlertDialog(onDismissRequest={edit=null},title={Text(if(slot.id.isEmpty()) "添加账号" else "编辑账号")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedTextField(name,{name=it.take(24)},label={Text("账号别名（不可重复）")},singleLine=true)
                if(slot.id.isNotEmpty()) {
                    OutlinedTextField(left,{left=it.filter(Char::isDigit).take(2)},label={Text("今日剩余 0–10")},singleLine=true)
                    if(slot.ready) Row(verticalAlignment=Alignment.CenterVertically){
                        Checkbox(readyFlag,{readyFlag=it}); Text("已确认登录")
                    }
                } else Text("仅保存别名。密码请在站内输入。")
            }},confirmButton={TextButton({
                if(slot.id.isEmpty()) login=pool.add(name.trim())
                else {
                    pool.configure(slot.id,name.trim(),left.toInt(),readyFlag)
                    pool.rotate()
                }
                edit=null
            },enabled=valid && (left.toIntOrNull() ?: -1) in 0..DAILY_Z){Text(if(slot.id.isEmpty()) "去登录" else "保存")}},
            dismissButton={TextButton({edit=null}){Text("取消")}})
    }
    remove?.let { slot ->
        AlertDialog(onDismissRequest={remove=null},title={Text("移除 ${slot.label}？")},
            text={Text("清除本机该账号的网页会话和额度记录，保留已导入的书籍。")},
            confirmButton={TextButton({
                error=if(pool.remove(slot.id)) "" else "会话仍在使用，请重启 Margin 后直接移除。"
                remove=null
            }){Text("移除")}},dismissButton={TextButton({remove=null}){Text("取消")}})
    }
}
