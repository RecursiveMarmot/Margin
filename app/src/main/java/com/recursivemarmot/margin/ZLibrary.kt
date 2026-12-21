package com.recursivemarmot.margin

import android.webkit.*
import kotlinx.coroutines.*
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

// Match DNS labels, never arbitrary suffixes. No URLs or signed query strings are persisted.
internal fun externalHost(raw:String):String? {
    val u=raw.toHttpUrlOrNull() ?: return null
    if(!u.isHttps || u.port!=443 || u.username.isNotEmpty() || u.password.isNotEmpty()) return null
    if(u.host.endsWith(".") || u.host.endsWith(".local") || u.host.endsWith(".localhost") ||
        u.topPrivateDomain()==null) return null
    return u.host
}

internal fun matchesDomain(host:String,base:String)=host==base || host.endsWith("."+base)

internal class DomainRequest(val host:String,val download:Boolean){
    val answer=CompletableDeferred<Boolean>()
}

internal class SiteAccess {
    private val allowed=mutableSetOf<String>()
    var pending by mutableStateOf<DomainRequest?>(null)
        private set

    fun allows(raw:String):Boolean {
        if(isZLink(raw)) return true
        val host=externalHost(raw) ?: return false
        return allowed.any { matchesDomain(host,it) }
    }

    suspend fun approve(raw:String,download:Boolean):Boolean=withContext(Dispatchers.Main.immediate){
        if(allows(raw)) return@withContext true
        val host=externalHost(raw) ?: return@withContext false
        if(pending!=null) return@withContext false
        val request=DomainRequest(host,download)
        pending=request
        try {
            val ok=request.answer.await()
            if(ok) allowed.add(host)
            ok
        } finally { pending=null }
    }
}

@Composable
internal fun DomainPrompt(access:SiteAccess){
    val request=access.pending ?: return
    val decline:()->Unit={ request.answer.complete(false) }
    AlertDialog(onDismissRequest=decline,
        title={Text(if(request.download) "允许从新域名下载？" else "允许访问新域名？")},
        text={Column {
            Text(request.host,color=MaterialTheme.colorScheme.primary,fontSize=18.sp)
            Spacer(Modifier.height(12.dp))
            Text("本次使用 Margin 期间，允许访问此域名及其子域名。请核对网址，勿在第三方页面输入图书馆账号密码。")
        }},
        confirmButton={TextButton({request.answer.complete(true)}){Text("允许")}},
        dismissButton={TextButton(decline){Text("取消")}})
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
    val access=vm.siteAccess
    val scope=rememberCoroutineScope()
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
                    val target=r.url.toString()
                    if(access.allows(target)) return false
                    loading=false
                    if(externalHost(target)==null || r.method!="GET"){
                        message="仅支持标准 HTTPS 网页和文件链接"
                        return true
                    }
                    scope.launch {
                        if(access.approve(target,false)) v.loadUrl(target)
                        else message="已取消访问 "+r.url.host
                    }
                    return true
                }
                override fun onPageStarted(v:WebView,url:String,icon:android.graphics.Bitmap?){
                    loading=true
                    message=""
                    if(!access.allows(url)){
                        v.stopLoading()
                        loading=false
                        message="未授权的地址，已停止加载"
                        return
                    }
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
                    !isZLink(url) && externalHost(url)==null->"仅支持标准 HTTPS 下载地址"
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
        Text(host,Modifier.weight(1f).padding(vertical=13.dp),fontSize=13.sp)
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
