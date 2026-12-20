package com.recursivemarmot.margin

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

private const val alias = "margin.agent.v1"
private const val deep = "https://api.deepseek.com"
private val services = listOf("DeepSeek","自定义")

internal fun endpoint(base:String):String {
    val url=base.trim().toHttpUrl()
    require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
        url.query == null && url.fragment == null)
    return url.toString().trimEnd('/') + "/chat/completions"
}

internal class Profile(val type:Int,val base:String,val model:String,val token:String)

class AiGateway(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences("agent_config",Context.MODE_PRIVATE)
    private val cache=context.applicationContext.getSharedPreferences("ai_results",Context.MODE_PRIVATE)
    internal fun clearCache() { cache.edit().clear().apply() }
    private val http=client.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).build()

    private fun key():SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }

    internal fun save(p:Profile) {
        endpoint(p.base)
        require(p.type in services.indices && (p.type!=0 || p.base==deep))
        require(p.model.isNotBlank() && p.token.isNotBlank() && p.token.all { it.code in 33..126 })
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        val json=JSONArray().put(p.type).put(p.base).put(p.model).put(p.token)
        val data=cipher.iv + cipher.doFinal(json.toString().toByteArray())
        clearCache()
        check(prefs.edit().putString("active",Base64.encodeToString(data,Base64.NO_WRAP)).commit())
    }

    internal fun active():Profile? {
        val data=Base64.decode(prefs.getString("active",null) ?: return null,Base64.NO_WRAP)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,data,0,12))
        val json=JSONArray(String(cipher.doFinal(data,12,data.size-12),Charsets.UTF_8))
        return Profile(json.getInt(0),json.getString(1),json.getString(2),json.getString(3))
    }

    internal fun clear() { clearCache(); check(prefs.edit().remove("active").commit()) }

    suspend fun chat(prompt:String,limit:Int=800):String = withContext(Dispatchers.IO) {
        request(checkNotNull(active()),prompt,limit,null)
    }

    internal suspend fun <T> structured(prompt:String,limit:Int,preview:((String)->Unit)?=null,
        parse:(String)->T):T = withContext(Dispatchers.IO) {
        val profile=checkNotNull(active())
        val digest=java.security.MessageDigest.getInstance("SHA-256")
        val id=Base64.encodeToString(digest.digest(listOf(profile.base,profile.model,profile.token,limit,prompt)
            .joinToString("\u0000").toByteArray()),Base64.NO_WRAP)
        cache.getString(id,null)?.let { encoded ->
            try {
                val data=Base64.decode(encoded,Base64.NO_WRAP)
                val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,data,0,12))
                cipher.updateAAD(id.toByteArray())
                return@withContext parse(String(cipher.doFinal(data,12,data.size-12),Charsets.UTF_8))
            } catch(_:Exception) { cache.edit().remove(id).apply() }
        }
        retryModel { attempt ->
            preview?.invoke("")
            val raw=try {
                request(profile,prompt,limit,if(attempt==0) preview else null)
            } catch(e:ModelError) {
                if(attempt==0 && preview!=null && profile.type!=0 && e.status in listOf(400,422))
                    throw IllegalArgumentException("Streaming request rejected",e)
                throw e
            }
            val parsed=parse(raw)
            ensureActive()
            if(raw.length<=24000 && active()?.token==profile.token) runCatching {
                val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE,key())
                cipher.updateAAD(id.toByteArray())
                val encrypted=Base64.encodeToString(cipher.iv+cipher.doFinal(raw.toByteArray()),Base64.NO_WRAP)
                val edit=cache.edit()
                if(cache.all.size>=40) cache.all.keys.firstOrNull()?.let {edit.remove(it)}
                edit.putString(id,encrypted).apply()
            }
            parsed
        }
    }

    private suspend fun request(p:Profile,prompt:String,limit:Int,preview:((String)->Unit)?):String {
        val messages=JSONArray().put(JSONObject().put("role","user").put("content",prompt))
        val body=JSONObject().put("model",p.model).put("messages",messages).put("max_tokens",limit)
        if(preview!=null) body.put("stream",true)
        if(p.type==0) body.put("thinking",JSONObject().put("type","disabled"))
        val request=Request.Builder().url(endpoint(p.base)).header("Authorization","Bearer "+p.token)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return suspendCancellableCoroutine { continuation ->
            val call=http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object:okhttp3.Callback {
                override fun onFailure(call:okhttp3.Call,e:java.io.IOException) {
                    continuation.resumeWith(Result.failure(e))
                }
                override fun onResponse(call:okhttp3.Call,response:okhttp3.Response) {
                    continuation.resumeWith(runCatching {
                        response.use { res ->
                            if(!res.isSuccessful) throw ModelError(res.code)
                            val src=res.body!!.source()
                            if(res.header("Content-Type").orEmpty().contains("text/event-stream",true)) {
                                val raw=StringBuilder()
                                var bytes=0L
                                var last=0L
                                while(continuation.isActive && !src.exhausted()) {
                                    val line=src.readUtf8LineStrict(256000)
                                    bytes+=line.length+1
                                    require(bytes<=2_000_000)
                                    if(!line.startsWith("data:")) continue
                                    val data=line.removePrefix("data:").trim()
                                    if(data=="[DONE]") break
                                    val delta=JSONObject(data).optJSONArray("choices")?.optJSONObject(0)
                                        ?.optJSONObject("delta")?.opt("content") as? String ?: continue
                                    raw.append(delta)
                                    val now=System.nanoTime()
                                    if(now-last>60000000L) {
                                        preview?.invoke(partialText(raw.toString()))
                                        last=now
                                    }
                                }
                                raw.toString().also { require(it.isNotBlank()) }
                            } else {
                                require(!src.request(2_000_000))
                                JSONObject(src.readUtf8()).getJSONArray("choices").getJSONObject(0)
                                    .getJSONObject("message").getString("content").also { require(it.isNotBlank()) }
                            }
                        }
                    })
                }
            })
        }
    }
}

internal class ModelError(val status:Int):Exception()

@Composable
fun ModelSettings() {
    val context=LocalContext.current
    val gateway=remember { AiGateway(context) }
    val scope=rememberCoroutineScope()
    var type by remember { mutableIntStateOf(0) }
    var base by remember { mutableStateOf(deep) }
    var model by remember { mutableStateOf("deepseek-flash") }
    var token by remember { mutableStateOf("") }
    var current by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    fun runTask(block:suspend ()->Unit) {
        busy=true
        scope.launch {
            try { block() }
            catch(e:CancellationException) { throw e }
            catch(e:ModelError) { info=when(e.status) {
                401,403 -> "密钥或访问权限无效"
                429 -> "调用频率或配额受限"
                else -> "服务返回 HTTP "+e.status
            } }
            catch(_:Exception) { info="操作失败，请检查 HTTPS 地址、模型、密钥和网络" }
            finally { busy=false }
        }
    }
    fun label(p:Profile)=services[p.type]+" · "+p.model+"\n"+p.base
    LaunchedEffect(Unit) {
        runTask {
            val p=withContext(Dispatchers.IO) { gateway.active() }
            if(p!=null) { type=p.type; base=p.base; model=p.model; current=label(p) }
        }
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Text(if(current.isEmpty()) "尚未配置" else "当前使用 · $current",color=colors.onSurfaceVariant)
        Segment(services,type) { i ->
            if(!busy && i!=type) {
                type=i; base=if(i==0) deep else ""; model=if(i==0) "deepseek-flash" else ""
                token=""; info=""
            }
        }
        if(type==1) {
            Text("支持 OpenAI Chat Completions 兼容接口。仅填写可信服务，路径会追加 /chat/completions。")
            OutlinedTextField(base,{base=it;token=""},Modifier.fillMaxWidth(),enabled=!busy,
                label={Text("HTTPS 基础地址，例如 https://example.org/v1")},singleLine=true)
        }
        OutlinedTextField(model,{model=it},Modifier.fillMaxWidth(),enabled=!busy,label={Text("模型 ID")},singleLine=true)
        OutlinedTextField(token,{token=it},Modifier.fillMaxWidth(),enabled=!busy,label={Text("API Key")},
            singleLine=true,visualTransformation=PasswordVisualTransformation())
        Text("仅保留一套配置。保存会加密替换旧配置，测试使用已保存的密钥发送一句问候，可能产生少量费用。",
            style=MaterialTheme.typography.bodySmall)
        Row {
            Button({
                val p=Profile(type,base.trim(),model.trim(),token.trim())
                runTask {
                    withContext(Dispatchers.IO) { gateway.save(p) }
                    token="";current=label(p);info="已保存，可测试连接"
                }
            },enabled=!busy && token.isNotBlank() && model.isNotBlank() && base.isNotBlank()) { Text("保存") }
            TextButton({ runTask {
                info="正在测试…"
                gateway.chat("Hello. Reply only OK.",64)
                info="已收到模型回复"
            } },enabled=!busy && current.isNotEmpty()) { Text("测试连接") }
            TextButton({confirm=true},enabled=!busy) { Text("删除") }
        }
        TextButton({ gateway.clearCache();info="已清空本机 AI 缓存" },enabled=!busy) { Text("清空 AI 缓存") }
        if(info.isNotEmpty()) Text(info)
    }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text("删除本机模型配置？")},
        text={Text("不会撤销服务商端的密钥。")},
        confirmButton={TextButton({
            confirm=false
            runTask {
                withContext(Dispatchers.IO) { gateway.clear() }
                token="";current="";info="已删除";type=0;base=deep;model="deepseek-flash"
            }
        }) { Text("删除") }},dismissButton={TextButton({confirm=false}) { Text("取消") }})
}
