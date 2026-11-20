package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume

/**
 * LX UserApi v2 compatibility bridge, driven by the protocol from the uploaded LX source.
 * JS runs in a non-navigable WebView; no filesystem, intent, Java reflection, or direct web
 * networking is exposed. A narrowly bounded HTTPS and crypto bridge is provided instead.
 * Note: unreviewed remote JS is still untrusted code and is NOT a full process sandbox.
 */
class UserApiEngine(private val context: Context, private val cloud: RemoteSources, private val user: UserData) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var web: WebView? = null
    private var initialization: CompletableDeferred<Set<String>>? = null
    private val pending = mutableMapOf<String, CompletableDeferred<String>>()
    private val bridge = Bridge()
    private var activeScript = ""
    private var supported = emptySet<String>()
    private val preferred = mutableMapOf<Platform, String>()
    private var closed = false
    // A cancelled request must finish disposing its JS WebView before another starts.
    private val resolveMutex = Mutex()

    /** Iterate every configured cloud script then the user's additional scripts; never show cloud URLs in UI. */
    suspend fun resolve(track: MusicTrack, quality: String, rejectedUrls: Set<String> = emptySet()): MusicTrack? = resolveMutex.withLock {
        withContext(Dispatchers.Main.immediate) {
        if (closed) return@withContext null
        val links = (cloud.sourceUrls + user.customScriptUrls).distinct()
            .filter(RemoteSources::isValidJsUrl)
        if (links.isEmpty()) throw IOException("暂无可用音源：${cloud.lastRefreshIssue.ifBlank { "云端 yinyuan.md 没有可用链接" }}，也没有有效的用户自定义源")
        var lastFailure = "当前音源不支持该平台"
        val ordered = (listOfNotNull(preferred[track.platform]) + links).distinct()
        for (link in ordered) {
            try {
                // Bound both script download and JS init, not only the inited event.
                if (activeScript != link || web == null) withTimeout(18_000) { initialize(link) }
                if (track.platform.key !in supported) continue
                val id = "music-${System.nanoTime()}"
                val deferred = CompletableDeferred<String>()
                pending[id] = deferred
                try {
                    val payload = JSONObject().put("key", id).put("source", track.platform.key)
                        .put("info", track.toLxInfo()).put("quality", quality)
                    evaluate("__nailongMusicUrl(${JSONObject.quote(id)}, ${JSONObject.quote(track.platform.key)}, ${payload.getJSONObject("info")}, ${JSONObject.quote(quality)});")
                    val uri = withTimeout(18_000) { deferred.await() }
                    if (!SafeNet.validHttps(uri)) throw IOException("音源返回了非 HTTPS 地址")
                    if (uri in rejectedUrls) throw IOException("音源返回了刚刚播放失败的旧链接")
                    preferred[track.platform] = link
                    return@withContext track.copy(playableUri = uri)
                } finally { pending.remove(id) }
            } catch (timeout: TimeoutCancellationException) {
                // withTimeout is CancellationException too: handle a *source* timeout as
                // an ordinary failed source, not as cancellation of the whole playlist.
                lastFailure = "音源初始化或解析超时"
                if (preferred[track.platform] == link) preferred.remove(track.platform)
                disposeWebView()
            } catch (cancel: CancellationException) {
                disposeWebView()
                throw cancel
            } catch (e: Exception) {
                lastFailure = e.message.orEmpty().take(110)
                if (preferred[track.platform] == link) preferred.remove(track.platform)
                // A failed initialization or timed-out source must not leak a WebView,
                // stale handlers, or responses into the next source's request.
                disposeWebView()
            }
        }
        throw IOException("所有已配置音源均未返回可播放链接：$lastFailure")
        }
    }

    private suspend fun initialize(link: String) {
        disposeWebView()
        val js = withContext(Dispatchers.IO) { SafeNet.read(link, 1024 * 1024).toString(Charsets.UTF_8) }
        val w = WebView(context)
        web = w
        activeScript = link
        initialization = CompletableDeferred()
        supported = emptySet()
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            blockNetworkLoads = true
        }
        w.addJavascriptInterface(bridge, "NailongJsBridge")
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
        }
        withTimeout(8_000) { suspendCancellableCoroutine<Unit> { continuation ->
            w.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (continuation.isActive) continuation.resume(Unit)
                }
            }
            w.loadDataWithBaseURL("https://nailong.invalid/", "<html><body></body></html>",
                "text/html", "UTF-8", null)
        } }
        val bootstrap = context.assets.open("lx-user-api-bridge.js").bufferedReader().use { it.readText() }
        evaluate(bootstrap)
        // JS source is executed explicitly as a script, not as an external URL/page.
        evaluate("(0,eval)(${JSONObject.quote(js)}); ")
        supported = withTimeout(8_000) { initialization!!.await() }
        if (supported.isEmpty()) throw IOException("音源初始化未声明可用的平台")
    }

    private fun evaluate(script: String) { web?.evaluateJavascript(script, null) }

    private fun disposeWebView() {
        initialization?.cancel()
        initialization = null
        pending.values.forEach { it.cancel() }
        pending.clear()
        web?.apply { stopLoading(); removeJavascriptInterface("NailongJsBridge"); destroy() }
        web = null
        activeScript = ""
        supported = emptySet()
    }

    fun close() {
        closed = true
        scope.cancel()
        disposeWebView()
    }

    private inner class Bridge {
        @JavascriptInterface
        fun post(action: String, raw: String) {
            if (raw.length > 2_000_000 || action.length > 32) return
            scope.launch {
                when (action) {
                    "inited" -> {
                        val info = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
                        val sources = info.optJSONObject("sources") ?: JSONObject()
                        val enabled = Platform.entries.filter { platform ->
                            val desc = sources.optJSONObject(platform.key)
                            desc?.optString("type") == "music" &&
                                (desc.optJSONArray("actions") ?: JSONArray()).toString().contains("musicUrl")
                        }.map { it.key }.toSet()
                        if (info.optBoolean("status", false)) initialization?.complete(enabled)
                        else initialization?.completeExceptionally(IOException("音源初始化失败"))
                    }
                    "musicUrl", "error" -> {
                        val json = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
                        pending[json.optString("key")]?.let { call ->
                            if (action == "musicUrl") call.complete(json.optString("url"))
                            else call.completeExceptionally(IOException(json.optString("message", "解析失败")))
                        }
                    }
                    "http" -> {
                        val request = runCatching { JSONObject(raw) }.getOrNull() ?: return@launch
                        // In-flight HTTP from an old source must never be delivered into
                        // a new WebView after cancellation or a source switch.
                        val requestOwner = web
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { fetchScriptRequest(request) }
                            val key = request.optString("requestKey")
                            if (key.isNotBlank() && requestOwner != null && web === requestOwner)
                                requestOwner.evaluateJavascript("__nailongHttpResponse(${JSONObject.quote(key)}, $result);", null)
                        }
                    }
                    "cancel" -> Unit // Request key is ignored after script switches; bounded timeouts remain.
                    "scriptError" -> Unit // A later request delivers the actionable source failure.
                }
            }
        }

        @JavascriptInterface
        fun md5(data: String): String = runCatching {
            MessageDigest.getInstance("MD5").digest(data.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }.getOrDefault("")

        @JavascriptInterface
        fun aesEncrypt(input: String, mode: String, key: String, iv: String): String = runCatching {
            val algorithm = when (mode) {
                "aes-128-cbc" -> "AES/CBC/PKCS5Padding"
                "aes-128-ecb" -> "AES/ECB/NoPadding"
                else -> throw IOException("不支持的 AES 模式")
            }
            val bytes = Base64.getDecoder().decode(input)
            val secret = Base64.getDecoder().decode(key)
            if (bytes.size > 1_000_000 || secret.size != 16) throw IOException("AES 参数无效")
            val cipher = Cipher.getInstance(algorithm)
            if (mode == "aes-128-cbc") cipher.init(Cipher.ENCRYPT_MODE,
                SecretKeySpec(secret, "AES"), IvParameterSpec(Base64.getDecoder().decode(iv)))
            else cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret, "AES"))
            Base64.getEncoder().encodeToString(cipher.doFinal(bytes))
        }.getOrDefault("")

        @JavascriptInterface
        fun rsaEncrypt(input: String, publicKey: String): String = runCatching {
            val bytes = Base64.getDecoder().decode(input)
            val clean = publicKey.replace(Regex("-----[^-]+-----|\\s"), "")
            val rsa = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(clean)))
            val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, rsa)
            Base64.getEncoder().encodeToString(cipher.doFinal(bytes))
        }.getOrDefault("")
    }

    /** Script-facing HTTP is capped, HTTPS-only and limited to JSON/text responses (LX request shape). */
    private fun fetchScriptRequest(request: JSONObject): JSONObject {
        val result = JSONObject()
        try {
            val url = request.optString("url")
            if (!SafeNet.validHttps(url)) throw IOException("音源请求必须使用公网 HTTPS")
            val options = request.optJSONObject("options") ?: JSONObject()
            val verb = options.optString("method", "GET").uppercase()
            if (verb !in setOf("GET", "POST")) throw IOException("仅支持 GET / POST")
            val headerJson = options.optJSONObject("headers") ?: JSONObject()
            val headers = mutableMapOf<String, String>()
            headerJson.keys().forEach { name ->
                if (name.matches(Regex("[A-Za-z0-9-]{1,60}")) &&
                    name.lowercase() !in setOf("host", "connection", "content-length"))
                    headers[name] = headerJson.optString(name).take(1024)
            }
            var body: ByteArray? = null
            if (verb == "POST") {
                val form = options.optJSONObject("form")
                if (form != null) {
                    val encoded = form.keys().asSequence().joinToString("&") { key ->
                        "${URLEncoder.encode(key, "UTF-8") }=${URLEncoder.encode(form.optString(key), "UTF-8")}"
                    }
                    body = encoded.toByteArray(Charsets.UTF_8)
                    headers.putIfAbsent("Content-Type", "application/x-www-form-urlencoded")
                } else if (options.has("body") && !options.isNull("body")) {
                    val obj = options.get("body")
                    body = (if (obj is String) obj else obj.toString()).toByteArray(Charsets.UTF_8)
                    headers.putIfAbsent("Content-Type", "application/json")
                }
            }
            if ((body?.size ?: 0) > 256 * 1024) throw IOException("音源请求体超限")
            var target = url
            var connection: HttpURLConnection? = null
            try {
                for (redirect in 0..4) {
                    if (!SafeNet.validHttps(target)) throw IOException("无效的 HTTPS 重定向")
                    val c = (URL(target).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000; readTimeout = 12000
                        instanceFollowRedirects = false
                        requestMethod = verb
                        headers.forEach { (k, v) -> setRequestProperty(k, v) }
                        if (body != null) {
                            doOutput = true
                            outputStream.use { it.write(body) }
                        }
                    }
                    val code = c.responseCode
                    if (code in setOf(301, 302, 303, 307, 308) && redirect < 4) {
                        target = URL(URL(target), c.getHeaderField("Location") ?: "").toString()
                        c.disconnect()
                    } else { connection = c; break }
                }
                val c = connection ?: throw IOException("重定向过多")
                result.put("statusCode", c.responseCode)
                result.put("statusMessage", c.responseMessage.orEmpty())
                val bytes = (if (c.responseCode in 200..299) c.inputStream else c.errorStream)
                    ?.use { it.readNBytes(2 * 1024 * 1024 + 1) } ?: byteArrayOf()
                if (bytes.size > 2 * 1024 * 1024) throw IOException("音源响应过大")
                val text = bytes.toString(Charsets.UTF_8)
                val json = runCatching { JSONObject(text) }.getOrNull()
                    ?: runCatching { JSONArray(text) }.getOrNull()
                result.put("body", json ?: text)
                result.put("headers", JSONObject().put("content-type", c.contentType.orEmpty()))
            } finally { connection?.disconnect() }
        } catch (e: Exception) { result.put("error", e.message.orEmpty().take(180)) }
        return result
    }
}

/** Metadata keeps LX protocol fields, including kg hash/tx songmid, not only a display name. */
private fun MusicTrack.toLxInfo(): JSONObject {
    val fields = runCatching { JSONObject(extra) }.getOrDefault(JSONObject())
    fields.put("songmid", fields.optString("songmid", id))
    fields.put("songId", fields.optString("songId", id))
    fields.put("name", title)
    fields.put("singer", artist)
    fields.put("source", platform.key)
    fields.put("img", cover)
    fields.put("albumName", fields.optString("albumName", ""))
    // Do not erase LX metadata quality entries or per-quality hashes. Some providers
    // require _types[quality].hash instead of the top-level song ID.
    if (!fields.has("types")) fields.put("types", JSONArray()
        .put(JSONObject().put("type", "128k")))
    if (!fields.has("_types")) fields.put("_types", JSONObject().put("128k", JSONObject()))
    if (!fields.has("typeUrl")) fields.put("typeUrl", JSONObject())
    return fields
}
