package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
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
 * networking is exposed. A bounded public HTTP(S) and crypto bridge is provided instead.
 * Note: unreviewed remote JS is still untrusted code and is NOT a full process sandbox.
 */
class UserApiEngine(private val context: Context, private val cloud: RemoteSources, private val user: UserData) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var web: WebView? = null
    private var initialization: CompletableDeferred<Map<String, Set<String>>>? = null
    private val pending = mutableMapOf<String, CompletableDeferred<String>>()
    private class ScriptRequestControl {
        private val cancelled = AtomicBoolean(false)
        private val connection = AtomicReference<HttpURLConnection?>(null)
        fun check() {
            if (cancelled.get() || Thread.currentThread().isInterrupted) throw IOException("音源请求已取消")
        }
        fun attach(value: HttpURLConnection) {
            check()
            connection.set(value)
            if (cancelled.get()) {
                connection.getAndSet(null)?.disconnect()
                throw IOException("音源请求已取消")
            }
        }
        fun detach(value: HttpURLConnection) {
            connection.compareAndSet(value, null)
            value.disconnect()
        }
        fun cancel() {
            cancelled.set(true)
            val active = connection.getAndSet(null)
            if (active != null) cancellationExecutor.execute { runCatching { active.disconnect() } }
        }
        companion object {
            private val cancellationExecutor = java.util.concurrent.Executors.newFixedThreadPool(2) { task ->
                Thread(task, "Nailong-HTTP-cancel").apply { isDaemon = true }
            }
        }
    }
    private data class ScriptHttpTask(val control: ScriptRequestControl, val job: Job)
    private val httpTasks = mutableMapOf<String, ScriptHttpTask>()
    private val failureCooldown = mutableMapOf<String, Long>()
    private var activeScript = ""
    private var supported = emptyMap<String, Set<String>>()
    private var explicitlyDeclared = emptySet<String>()
    private val preferred = mutableMapOf<Platform, String>()
    private var closed = false
    // A cancelled request must finish disposing its JS WebView before another starts.
    private val resolveMutex = Mutex()

    /** Try user-configured scripts first, then cached cloud scripts; cloud URLs remain hidden in UI. */
    suspend fun resolve(track: MusicTrack, quality: String, rejectedUrls: Set<String> = emptySet(),
                        downloadOnly: Boolean = false): MusicTrack? = resolveMutex.withLock {
        withContext(Dispatchers.Main.immediate) {
        if (closed) return@withContext null
        // A user-configured source must not sit behind dozens of stale cloud URLs.
        // Both groups remain available, but user choice takes priority.
        val links = (user.customScriptUrls + cloud.sourceUrls).distinct()
            .filter(RemoteSources::isValidJsUrl)
        if (links.isEmpty()) throw IOException("暂无可用音源：${cloud.lastRefreshIssue.ifBlank { "云端 yinyuan.md 没有可用链接" }}，也没有有效的用户自定义源")
        var lastFailure = "当前音源不支持${track.platform.title}或所选音质"
        val now = android.os.SystemClock.elapsedRealtime()
        val priority = listOfNotNull(preferred[track.platform]?.takeIf { it in links })
        failureCooldown.entries.removeAll { it.key !in links || it.value <= now }
        val ordered = (priority + links).distinct().sortedBy { if (failureCooldown.containsKey(it)) 1 else 0 }
        // A failing script cannot monopolize a quality request. The runtime also enforces an
        // overall deadline across quality and platform fallback attempts.
        // Download is an independent action: do not retry another provider or degrade quality.
        val candidates = if (downloadOnly) listOfNotNull(
            activeScript.takeIf { it in ordered } ?: priority.firstOrNull() ?: ordered.firstOrNull()
        ) else ordered.take(12)
        for (link in candidates) {
            currentCoroutineContext().ensureActive()
            try {
                // Bound both script download and JS init, not only the inited event.
                if (activeScript != link || web == null) withTimeout(18_000) { initialize(link) }
                val availableQualities = supported[track.platform.key]
                val requested = if (downloadOnly && quality == "flac24bit" &&
                    availableQualities?.contains("flac24bit") != true && availableQualities?.contains("hires") == true)
                    "hires" else quality
                if (availableQualities == null || requested.lowercase() !in availableQualities ||
                    (downloadOnly && track.platform.key !in explicitlyDeclared)) {
                    lastFailure = "音源不支持${track.platform.title}的 $quality 音质"
                    continue
                }
                val id = "music-${System.nanoTime()}"
                val deferred = CompletableDeferred<String>()
                pending[id] = deferred
                try {
                    val payload = JSONObject().put("key", id).put("source", track.platform.key)
                        .put("info", track.toLxInfo()).put("quality", requested)
                    evaluate("__nailongMusicUrl(${JSONObject.quote(id)}, ${JSONObject.quote(track.platform.key)}, ${payload.getJSONObject("info")}, ${JSONObject.quote(requested)});")
                    val uri = withTimeout(18_000) { deferred.await() }
                    if (!SafeNet.validAudio(uri)) throw IOException("音源返回了无效或非公网 HTTP/HTTPS 播放地址")
                    runInterruptible(Dispatchers.IO) { SafeNet.requirePublicHost(uri) }
                    if (uri in rejectedUrls) throw IOException("音源返回了刚刚播放失败的旧链接")
                    preferred[track.platform] = link
                    failureCooldown.remove(link)
                    return@withContext track.copy(playableUri = uri)
                } finally { pending.remove(id) }
            } catch (timeout: TimeoutCancellationException) {
                // withTimeout is CancellationException too: handle a *source* timeout as
                // an ordinary failed source, not as cancellation of the whole playlist.
                disposeWebView()
                currentCoroutineContext().ensureActive()
                failureCooldown[link] = android.os.SystemClock.elapsedRealtime() + 60_000L
                lastFailure = "音源初始化或解析超时"
                if (preferred[track.platform] == link) preferred.remove(track.platform)
            } catch (cancel: CancellationException) {
                disposeWebView()
                throw cancel
            } catch (e: Exception) {
                failureCooldown[link] = android.os.SystemClock.elapsedRealtime() + 60_000L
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
        supported = emptyMap()
        explicitlyDeclared = emptySet()
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            blockNetworkLoads = true
        }
        w.addJavascriptInterface(Bridge(w), "NailongJsBridge")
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
        if (supported.isEmpty()) throw IOException("音源初始化未声明受支持的音乐平台及音质")
    }

    private fun evaluate(script: String) { web?.evaluateJavascript(script, null) }

    private fun disposeWebView() {
        initialization?.cancel()
        initialization = null
        pending.values.forEach { it.cancel() }
        pending.clear()
        httpTasks.values.forEach { it.control.cancel(); it.job.cancel() }
        httpTasks.clear()
        web?.apply { stopLoading(); removeJavascriptInterface("NailongJsBridge"); destroy() }
        web = null
        activeScript = ""
        supported = emptyMap()
    }

    fun close() {
        closed = true
        scope.cancel()
        disposeWebView()
    }

    private inner class Bridge(private val owner: WebView) {
        @JavascriptInterface
        fun post(action: String, raw: String) {
            if (raw.length > 2_000_000 || action.length > 32) return
            scope.launch {
                if (web !== owner || closed) return@launch
                when (action) {
                    "inited" -> {
                        val info = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
                        val sources = info.optJSONObject("sources") ?: JSONObject()
                        // LX Mobile v2 sends { sources: { kw: {type,actions,qualitys}, ... } }.
                        // The standard event has NO 'status' field; rejecting its absence
                        // made every standards-compliant source fail before URL resolution.
                        explicitlyDeclared = Platform.entries.filter {
                            sources.optJSONObject(it.key)?.optJSONArray("qualitys") != null
                        }.map { it.key }.toSet()
                        val enabled = Platform.entries.mapNotNull { platform ->
                            val desc = sources.optJSONObject(platform.key) ?: return@mapNotNull null
                            if (desc.optString("type") != "music") return@mapNotNull null
                            val actions = desc.optJSONArray("actions") ?: return@mapNotNull null
                            if ((0 until actions.length()).none { actions.optString(it) == "musicUrl" })
                                return@mapNotNull null
                            val qualitys = desc.optJSONArray("qualitys")
                            // Older scripts omitted qualitys; keep compatibility with their
                            // declared musicUrl support, but honor explicit restrictions.
                            val offered = if (qualitys == null)
                                setOf("128k", "320k", "flac", "flac24bit")
                            else (0 until qualitys.length()).map { qualitys.optString(it).lowercase() }
                                .filter { it in setOf("128k", "320k", "flac", "flac24bit", "hires", "atmos", "atmos_plus", "master") }.toSet()
                            if (offered.isEmpty()) null else platform.key to offered
                        }.toMap()
                        if (!info.has("status") || info.optBoolean("status", true))
                            initialization?.complete(enabled)
                        else initialization?.completeExceptionally(IOException("音源显式报告初始化失败"))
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
                        val key = request.optString("requestKey")
                        if (key.isBlank() || key.length > 128 || httpTasks.containsKey(key)) return@launch
                        if (httpTasks.size >= 6) {
                            owner.evaluateJavascript("__nailongHttpResponse(${JSONObject.quote(key)}, {error:'Too many pending requests'});", null)
                            return@launch
                        }
                        val control = ScriptRequestControl()
                        val job = scope.launch(start = CoroutineStart.LAZY) {
                            try {
                                val result = runInterruptible(Dispatchers.IO) { fetchScriptRequest(request, control) }
                                if (web === owner && httpTasks[key]?.control === control)
                                    owner.evaluateJavascript("__nailongHttpResponse(${JSONObject.quote(key)}, $result);", null)
                            } finally {
                                if (httpTasks[key]?.control === control) httpTasks.remove(key)
                            }
                        }
                        httpTasks[key] = ScriptHttpTask(control, job)
                        job.start()
                    }
                    "cancel" -> httpTasks.remove(raw)?.let { task ->
                        task.control.cancel()
                        task.job.cancel()
                    }
                    "scriptError" -> {
                        if (initialization?.isCompleted == false)
                            initialization?.completeExceptionally(
                                IOException("音源脚本执行失败：${raw.take(160)}"))
                    }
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

    /** Source requests follow LX UserApi v2: public HTTP(S), JSON/form/multipart and bounded binary responses. */
    private fun fetchScriptRequest(request: JSONObject, control: ScriptRequestControl): JSONObject {
        val result = JSONObject()
        try {
            val url = request.optString("url")
            control.check()
            if (!SafeNet.validAudio(url)) throw IOException("音源请求必须使用公网 HTTP/HTTPS")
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
                val formData = options.optJSONObject("formData")
                if (formData != null) {
                    // LX supports multipart formData. A source script's field values are
                    // capped as text; no arbitrary local file paths can be referenced.
                    val boundary = "NailongMusic" + System.nanoTime().toString(16)
                    val stream = java.io.ByteArrayOutputStream()
                    formData.keys().forEach { field ->
                        if (!field.matches(Regex("[A-Za-z0-9_.-]{1,80}")))
                            throw IOException("音源 multipart 字段名非法")
                        val value = formData.opt(field)
                        if (value !is String && value !is Number && value !is Boolean)
                            throw IOException("音源 multipart 只支持文本字段")
                        val part = "--$boundary\r\nContent-Disposition: form-data; name=\"$field\"\r\n\r\n$value\r\n"
                        stream.write(part.toByteArray(Charsets.UTF_8))
                    }
                    stream.write("--$boundary--\r\n".toByteArray(Charsets.UTF_8))
                    body = stream.toByteArray()
                    headers.putIfAbsent("Content-Type", "multipart/form-data; boundary=$boundary")
                } else if (form != null) {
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
            var currentMethod = verb
            var currentBody = body
            var connection: HttpURLConnection? = null
            try {
                for (redirect in 0..4) {
                    control.check()
                    if (!SafeNet.validAudio(target)) throw IOException("音源请求重定向到了无效地址")
                    SafeNet.requirePublicHost(target)
                    InteractionNetworkGate.awaitIdleOnWorker()
                    val c = URL(target).openConnection() as HttpURLConnection
                    connection = c
                    control.attach(c)
                    c.apply {
                        val timeout = options.optInt("timeout", 13_000).coerceIn(1_000, 60_000)
                        connectTimeout = minOf(timeout, 10_000); readTimeout = timeout
                        instanceFollowRedirects = false
                        requestMethod = currentMethod
                        headers.forEach { (k, v) -> setRequestProperty(k, v) }
                        val payload = currentBody
                        if (payload != null) {
                            doOutput = true
                            outputStream.use { destination ->
                                var offset = 0
                                while (offset < payload.size) {
                                    control.check()
                                    InteractionNetworkGate.awaitIdleOnWorker()
                                    val length = minOf(8192, payload.size - offset)
                                    destination.write(payload, offset, length)
                                    offset += length
                                }
                            }
                        }
                    }
                    val code = c.responseCode
                    if (code in setOf(301, 302, 303, 307, 308) && redirect < 4) {
                        val redirectLocation = c.getHeaderField("Location")
                            ?: throw IOException("音源请求重定向缺少 Location")
                        val destination = URL(URL(target), redirectLocation).toString()
                        if (!SafeNet.validAudio(destination)) throw IOException("音源请求重定向到非公网地址")
                        // Preserve method/body on 307/308, but follow conventional
                        // POST-to-GET semantics for 301/302/303 redirects.
                        if (code in setOf(301, 302, 303) && currentMethod == "POST") {
                            currentMethod = "GET"
                            currentBody = null
                        }
                        // Do not forward credentials/cookies to a different origin or downgrade HTTPS.
                        val from = URL(target); val to = URL(destination)
                        if (from.protocol == "https" && to.protocol != "https") throw IOException("拒绝 HTTPS 降级")
                        if (from.host != to.host || from.port != to.port || from.protocol != to.protocol)
                            headers.keys.removeAll { it.equals("Authorization", true) || it.equals("Cookie", true) }
                        target = destination
                        control.detach(c)
                        connection = null
                    } else { connection = c; break }
                }
                val c = connection ?: throw IOException("重定向过多")
                result.put("statusCode", c.responseCode)
                result.put("statusMessage", c.responseMessage.orEmpty())
                val bytes = (if (c.responseCode in 200..299) c.inputStream else c.errorStream)
                    ?.use { InteractionNetworkGate.readLimited(it, 2 * 1024 * 1024) } ?: byteArrayOf()
                if (bytes.size > 2 * 1024 * 1024) throw IOException("音源响应过大")
                if (options.optBoolean("binary", false)) {
                    // JSON cannot encode Uint8Array. JS rebuilds its byte array from
                    // the bounded base64 field before invoking the LX callback.
                    result.put("binaryBase64", Base64.getEncoder().encodeToString(bytes))
                } else {
                    val text = bytes.toString(Charsets.UTF_8)
                    val json = runCatching { JSONObject(text) }.getOrNull()
                        ?: runCatching { JSONArray(text) }.getOrNull()
                    result.put("body", json ?: text)
                }
                val responseHeaders = JSONObject()
                c.headerFields.forEach { (name, values) ->
                    if (name != null && values != null && name.length <= 80 && values.isNotEmpty())
                        responseHeaders.put(name.lowercase(), values.first().take(1024))
                }
                result.put("headers", responseHeaders)
            } finally { connection?.let(control::detach) }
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
    // Some LX sources compute signed requests from the LX interval string.
    if (!fields.has("interval") && duration > 0) {
        val totalSeconds = duration / 1000
        fields.put("interval", "%02d:%02d".format(java.util.Locale.ROOT,
            totalSeconds / 60, totalSeconds % 60))
    }
    if (!fields.has("_interval") && duration > 0)
        fields.put("_interval", duration / 1000)
    // Do not erase LX metadata quality entries or per-quality hashes. Some providers
    // require _types[quality].hash instead of the top-level song ID.
    if (!fields.has("types")) fields.put("types", JSONArray()
        .put(JSONObject().put("type", "128k")))
    if (!fields.has("_types")) fields.put("_types", JSONObject().put("128k", JSONObject()))
    if (!fields.has("typeUrl")) fields.put("typeUrl", JSONObject())
    return fields
}
