package com.recursivemarmot.margin

import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal const val zHome="https://zh.z-library.sk/"
internal fun isZLink(raw:String):Boolean {
    val u=raw.toHttpUrlOrNull() ?: return false
    return u.isHttps && u.port==443 && u.username.isEmpty() && u.password.isEmpty() &&
        listOf("z-lib.sk","z-library.sk","z-lib.fm").any {u.host==it || u.host.endsWith("."+it)}
}

internal fun isBookResponse(type:String?,start:ByteArray):Boolean {
    val mime=type.orEmpty().substringBefore(';').trim().lowercase()
    val text=start.decodeToString().trimStart().lowercase()
    return mime !in setOf("text/html","application/json","application/xhtml+xml") &&
        !text.startsWith("<") && !text.startsWith("{") &&
        (text.startsWith("pk") || text.startsWith("%pdf-") || mime=="text/plain")
}

@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ZLibrary(vm:LibraryModel,initial:String,close:()->Unit){
    val context=LocalContext.current
    var host by remember {mutableStateOf("Z-Library")}
    var message by remember {mutableStateOf("")}
    var loading by remember {mutableStateOf(true)}
    var query by remember {mutableStateOf("")}
    val web=remember {
        WebView(context).apply {
            settings.javaScriptEnabled=true
            settings.domStorageEnabled=true
            settings.allowFileAccess=false
            settings.allowContentAccess=false
            settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
            CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
            webViewClient=object:WebViewClient(){
                override fun shouldOverrideUrlLoading(v:WebView,r:WebResourceRequest):Boolean {
                    if(!r.isForMainFrame) return false
                    if(isZLink(r.url.toString())) return false
                    message="已阻止站外跳转"
                    return true
                }
                override fun onPageStarted(v:WebView,url:String,icon:android.graphics.Bitmap?){
                    loading=true
                    message=""
                    if(!isZLink(url)){v.stopLoading();message="不支持该地址";loading=false;return}
                    host=android.net.Uri.parse(url).host.orEmpty()
                }
                override fun onPageFinished(v:WebView,url:String){
                    loading=false
                    // Some WebViews resolve the site's absolute modal height to zero.
                    if(isZLink(url)) v.evaluateJavascript("""
                        (function(){
                            if(window.marginLayout) return;
                            function fit(){
                                const modal=document.getElementById('zlibrary-modal-auth');
                                if(!modal || !modal.classList.contains('in')) return;
                                const set=(node,key,value)=>node.style.setProperty(key,value,'important');
                                set(modal,'position','fixed');
                                set(modal,'top','0');
                                set(modal,'left','0');
                                set(modal,'height',innerHeight+'px');
                                set(modal,'min-height',innerHeight+'px');
                                set(modal,'overflow-y','auto');
                                set(modal,'z-index','10502');
                                const box=modal.querySelector('.modal-dialog');
                                if(box){
                                    set(box,'position','absolute');
                                    set(box,'top','12px');
                                    set(box,'left','4%');
                                    set(box,'width','92%');
                                    set(box,'margin','0');
                                    set(box,'transform','none');
                                }
                            }
                            window.marginLayout=new MutationObserver(fit);
                            window.marginLayout.observe(document.body,{subtree:true,childList:true,attributes:true,attributeFilter:['class']});
                            window.addEventListener('resize',fit);
                            fit();
                        })()
                    """,null)
                    CookieManager.getInstance().flush()
                }
                override fun onReceivedError(v:WebView,r:WebResourceRequest,e:WebResourceError){
                    if(r.isForMainFrame){loading=false;message="页面加载失败，请检查网络后刷新"}
                }
            }
            setDownloadListener {url,agent,disposition,mime,size->
                loading=false
                message=when {
                    !isZLink(url)->"此下载地址暂不支持"
                    size>256L*1024*1024->"文件超出 256 MB 上限"
                    vm.status.isNotEmpty()->"请等待当前导入完成"
                    else->{vm.downloadZ(url,agent ?: settings.userAgentString,disposition,mime);""}
                }
            }
            if(isZLink(initial)) loadUrl(initial) else loadUrl(zHome)
        }
    }
    DisposableEffect(web){onDispose{web.stopLoading();web.destroy()}}
    BackHandler {if(web.canGoBack()) web.goBack() else close()}
    Row(Modifier.fillMaxWidth()){
        TextButton(close){Text("关闭")}
        Text(host,Modifier.weight(1f).padding(vertical=13.dp),maxLines=1,fontSize=13.sp)
        TextButton({web.loadUrl(zHome)}){Text("首页")}
        TextButton({web.reload()}){Text("刷新")}
    }
    field(query,"Z-Library 搜索",{query=it.take(200)}){
        if(query.isNotBlank()) web.loadUrl(zSearch(query.trim()))
    }
    if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(message.isNotBlank()) Text(message,Modifier.padding(8.dp))
    AndroidView(factory={web},modifier=Modifier.fillMaxSize())
}
