package com.recursivemarmot.margin

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.barcode.*
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.*
import com.google.android.gms.tasks.Tasks

@Composable
fun IsbnReader(vm:LibraryModel, found:(String)->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val latest by rememberUpdatedState(found)
    var choose by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun scan(input:()->InputImage) {
        busy=true
        scope.launch {
            try {
                val isbn=withContext(Dispatchers.IO) {
                    val options=BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13).build()
                    val scanner=BarcodeScanning.getClient(options)
                    try {
                        Tasks.await(scanner.process(input())).mapNotNull { it.rawValue }
                            .firstOrNull { (it.startsWith("978") || it.startsWith("979")) && isIsbn(it) }
                    } finally { scanner.close() }
                }
                if(isbn==null) vm.messages.tryEmit("未识别到 ISBN，请靠近条码重新拍摄") else latest(isbn)
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { vm.messages.tryEmit("无法读取条码，请手动输入 ISBN") }
            finally { busy=false }
        }
    }
    val gallery=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null) scan { InputImage.fromFilePath(context,uri) }
    }
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if(bitmap!=null) scan { InputImage.fromBitmap(bitmap,0) }
    }
    if(!busy) action(Icons.Outlined.QrCodeScanner,"识别 ISBN") { choose=true }
    else Text("识别中")
    if(choose) AlertDialog(onDismissRequest={choose=false},title={Text("识别 ISBN")},
        text={Text("将书背条码横向填满画面。仅在本机识别，识别成功后用 ISBN 搜索。")},
        confirmButton={TextButton({
            choose=false
            runCatching { camera.launch(null) }.onFailure { vm.messages.tryEmit("无法启动相机，请选择图片") }
        }) { Text("拍摄条码") }},
        dismissButton={TextButton({
            choose=false
            runCatching { gallery.launch("image/*") }.onFailure { vm.messages.tryEmit("无法打开相册") }
        }) { Text("选择图片") }})
}
