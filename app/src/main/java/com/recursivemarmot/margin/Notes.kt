package com.recursivemarmot.margin

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.unit.*

@Composable
fun NoteDialog(vm: LibraryModel, note: Note, existing: Boolean, close: () -> Unit) {
    var text by rememberSaveable(note.id) { mutableStateOf(note.thought) }
    var quote by rememberSaveable(note.id) { mutableStateOf(note.quote) }
    var marker by rememberSaveable(note.id) { mutableIntStateOf(note.marker) }
    var confirm by remember { mutableStateOf(false) }
    Panel(if(note.bookmark) "书签" else "阅读笔记",close) {
        Text(note.title+" · 第 "+(note.page+1)+" 页",color=colors.onSurfaceVariant)
        if(!note.bookmark) MarkColors(marker) { marker=it }
        if(!note.bookmark) OutlinedTextField(quote,{quote=it},Modifier.fillMaxWidth(),label={ Text("摘录") },maxLines=4)
        OutlinedTextField(text,{text=it},Modifier.fillMaxWidth(),label={ Text("我的想法") },minLines=3,maxLines=6)
        Row(verticalAlignment=Alignment.CenterVertically) {
            if(existing) TextButton({confirm=true}) { Text("删除",color=colors.error) }
            Spacer(Modifier.weight(1f))
            Button({vm.save(note.copy(marker=marker,thought=text,quote=quote,date=System.currentTimeMillis()));close()},
                enabled=note.bookmark || text.isNotBlank() || quote.isNotBlank()) { Text("保存") }
        }
    }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={ Text("删除这条记录？") },
        confirmButton={ TextButton({vm.delete(note);close()}) { Text("删除",color=colors.error) } },
        dismissButton={ TextButton({confirm=false}) { Text("取消") } })
}
