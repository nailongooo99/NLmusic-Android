package com.apple.android.music

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import okhttp3.Dns
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** LX bridge, media and download transport. The DNS result returned here is the one
 * used by OkHttp to connect; no separate DNS preflight/second-resolution race.
 * Android-configured HTTP/SOCKS proxy resolution and VPN routing are trusted boundaries.
 * Only the benchmark/Fake-IP range may pass local DNS when a VPN is active. */
internal object SourceTransport {
    const val MEDIA_USER_AGENT = "Mozilla/5.0 (Linux; Android 10; Pixel 3) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/79.0.3945.79 Mobile Safari/537.36"
    private fun trustedVpn(): Boolean = runCatching {
        val cm = MusicRuntime.appContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val network = cm?.activeNetwork ?: return@runCatching false
        cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }.getOrDefault(false)

    private fun create(): OkHttpClient = OkHttpClient.Builder()
        .eventListenerFactory {
            val route = "系统网络"
            object : okhttp3.EventListener() {
                private var started = 0L
                override fun callStart(call: Call) { started = android.os.SystemClock.elapsedRealtime(); SourceRouteDiagnostics.record(route, "请求开始") }
                override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<java.net.InetAddress>) {
                    SourceRouteDiagnostics.record(route, "DNS ${inetAddressList.size} 个地址")
                }
                override fun connectStart(call: Call, inetSocketAddress: java.net.InetSocketAddress, proxy: java.net.Proxy) {
                    SourceRouteDiagnostics.record(route, "连接 ${proxy.type().name}")
                }
                override fun responseHeadersEnd(call: Call, response: Response) {
                    SourceRouteDiagnostics.record(route, "响应", android.os.SystemClock.elapsedRealtime() - started, response.code)
                }
                override fun callFailed(call: Call, ioe: IOException) {
                    if (!call.isCanceled()) SourceRouteDiagnostics.record(route, "连接失败 ${LxHttpPolicy.failure(ioe)}", android.os.SystemClock.elapsedRealtime() - started)
                }
            }
        }
        .followRedirects(false).followSslRedirects(false)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> {
                val addresses = Dns.SYSTEM.lookup(hostname)
                if (addresses.isEmpty() || addresses.any { !SourceAddressPolicy.allowed(it, trustedVpn()) })
                    throw UnknownHostException("第三方音源网络防护：拒绝非公网 DNS 解析结果")
                return addresses
            }
        })
        .addInterceptor(Interceptor { chain ->
            if (!SafeNet.validAudio(chain.request().url.toString())) throw IOException("无效的音源网络地址")
            checkRate(chain.request().url.host)
            chain.proceed(chain.request()).also(::noteRate)
        }).build()

    // All untrusted source traffic uses the guarded connection pool.
    private val guarded by lazy { create() }
    private var poolEpoch = -1L
    @Synchronized private fun evictOnRouteChange() {
        val epoch = SourceNetworkEpoch.current()
        if (epoch != poolEpoch) { guarded.connectionPool.evictAll(); poolEpoch = epoch }
    }
    private val rateLimits = LinkedHashMap<String, Long>(32, .75f, true)
    @Synchronized private fun checkRate(host: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        rateLimits.entries.removeAll { it.value <= now }
        if ((rateLimits[host] ?: 0L) > now) throw LxHttpPolicy.RateLimited()
    }
    @Synchronized private fun noteRate(response: Response) {
        if (response.code != 429) return
        val now = android.os.SystemClock.elapsedRealtime()
        val delay = LxHttpPolicy.retryAfterMs(response.header("Retry-After"), System.currentTimeMillis()).coerceAtLeast(1_000L)
        rateLimits[response.request.url.host] = now + delay.coerceAtMost(Long.MAX_VALUE - now)
        while (rateLimits.size > 256) rateLimits.remove(rateLimits.keys.first())
    }
    // The legacy direct flag is intentionally ignored: the app must not bypass the
    // active Android VPN/proxy or select an underlying physical network.
    @Suppress("UNUSED_PARAMETER")
    fun client(connectMs: Int, readMs: Int, redirects: Boolean = false, direct: Boolean = false): OkHttpClient {
        val base = guarded
        evictOnRouteChange()
        val builder = base.newBuilder().connectTimeout(connectMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(readMs.toLong(), TimeUnit.MILLISECONDS).writeTimeout(readMs.toLong(), TimeUnit.MILLISECONDS)
        if (redirects) builder.addInterceptor(Interceptor { chain ->
            var request = chain.request()
            repeat(5) {
                if (!SafeNet.validAudio(request.url.toString())) throw IOException("音源重定向地址无效")
                checkRate(request.url.host)
                val result = chain.proceed(request).also(::noteRate)
                if (result.code !in listOf(301, 302, 303, 307, 308)) return@Interceptor result
                val destination = result.header("Location")?.let { request.url.resolve(it) }
                result.close()
                if (destination == null || request.url.isHttps && !destination.isHttps)
                    throw IOException("拒绝无效或 HTTPS 降级跳转")
                val next = request.newBuilder().url(destination)
                if (request.url.host != destination.host || request.url.port != destination.port ||
                    request.url.scheme != destination.scheme) {
                    next.removeHeader("Authorization").removeHeader("Cookie").removeHeader("Proxy-Authorization")
                }
                if (result.code in listOf(301, 302, 303) && request.method == "POST") next.get()
                request = next.build()
            }
            throw IOException("音源重定向次数过多")
        })
        return builder.build()
    }

    suspend fun readScript(url: String, limit: Int, direct: Boolean = false): ByteArray {
        if (!SafeNet.validHttps(url)) throw IOException("音源脚本必须使用 HTTPS")
        val request = Request.Builder().url(url)
            .header("Accept", "application/javascript,text/javascript,text/plain,*/*")
            .header("User-Agent", "NLmusic/Android LX UserApi")
            .header("Cache-Control", "no-cache").build()
        val call = client(8_000, 12_000, redirects = true, direct = direct).newBuilder()
            .callTimeout(SourceResolutionPolicy.SCRIPT_MS, TimeUnit.MILLISECONDS)
            .build().newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val bytes = response.use {
                            if (!continuation.isActive) return
                            if (!it.isSuccessful) throw IOException("脚本下载 HTTP ${it.code}")
                            if (it.header("Content-Type").orEmpty().startsWith("text/html", true))
                                throw IOException("音源地址返回 HTML 网页")
                            val body = it.body ?: throw IOException("音源脚本为空")
                            if (body.contentLength() > limit) throw IOException("音源脚本过大")
                            val data = body.byteStream().use {
                                InteractionNetworkGate.readLimited(it, limit, false)
                            }
                            if (data.isEmpty() || data.size > limit) throw IOException("音源脚本为空或过大")
                            data
                        }
                        if (continuation.isActive) continuation.resume(bytes)
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }
    }

    private fun mediaAgent(platform: Platform?) = if (platform == Platform.BILIBILI) BilibiliProvider.UA else MEDIA_USER_AGENT

    fun mediaRequest(url: String, platform: Platform?, method: String = "GET", range: String? = null): Request {
        val request = Request.Builder().url(url).method(method, null)
            .header("User-Agent", mediaAgent(platform)).header("Accept", "*/*").header("Accept-Encoding", "identity")
        MediaResponsePolicy.referer(platform, java.net.URL(url).host)?.let { request.header("Referer", it) }
        range?.let { request.header("Range", it) }
        return request.build()
    }

    /** Resolve policy at open time, not at player creation, so changing the switch
     * also affects future HLS segments and future cache misses. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun mediaFactory(connectMs: Int, readMs: Int, platform: Platform? = null): androidx.media3.datasource.DataSource.Factory =
        androidx.media3.datasource.DataSource.Factory {
            androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(object : okhttp3.Call.Factory {
                override fun newCall(request: Request): okhttp3.Call =
                    client(connectMs, readMs, redirects = true).newBuilder()
                        .addInterceptor { chain ->
                            val original = chain.request()
                            val referer = MediaResponsePolicy.referer(platform, original.url.host)
                            val actual = if (referer == null || original.header("Referer") != null) original
                                else original.newBuilder().header("Referer", referer).build()
                            val response = chain.proceed(actual)
                            if (response.isSuccessful && actual.method == "GET") {
                                try {
                                    val type = response.header("Content-Type")
                                    if (MediaResponsePolicy.isErrorType(type) ||
                                        (MediaResponsePolicy.shouldInspectPrefix(type, actual.header("Range")) &&
                                            MediaResponsePolicy.isErrorPrefix(response.peekBody(192L).string()))) {
                                        throw NonAudioResponseException()
                                    }
                                } catch (failure: Exception) {
                                    response.close()
                                    throw failure
                                }
                            }
                            response
                        }.build().newCall(request)
            }).setUserAgent(mediaAgent(platform))
                .setDefaultRequestProperties(mapOf("Accept" to "*/*")).createDataSource()
        }
}
