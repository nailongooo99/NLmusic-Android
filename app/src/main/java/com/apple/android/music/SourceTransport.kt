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

    private fun create(protect: Boolean, network: android.net.Network? = null): OkHttpClient = OkHttpClient.Builder()
        .apply {
            if (network != null) {
                proxy(java.net.Proxy.NO_PROXY)
                socketFactory(network.socketFactory)
            }
        }
        .eventListenerFactory {
            val route = if (network != null) "指定非VPN网络" else "系统网络"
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
                    SourceRouteDiagnostics.record(route, "连接失败 ${ioe.javaClass.simpleName}", android.os.SystemClock.elapsedRealtime() - started)
                }
            }
        }
        .followRedirects(false).followSslRedirects(false)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> {
                val addresses = network?.getAllByName(hostname)?.toList() ?: Dns.SYSTEM.lookup(hostname)
                if (protect && (addresses.isEmpty() || addresses.any { !SourceAddressPolicy.allowed(it, network == null && trustedVpn()) }))
                    throw UnknownHostException("第三方音源网络防护：拒绝非公网 DNS 解析结果")
                return addresses
            }
        })
        .addInterceptor(Interceptor { chain ->
            if (!SafeNet.validAudio(chain.request().url.toString())) throw IOException("无效的音源网络地址")
            chain.proceed(chain.request())
        }).build()

    // Keep separate connection pools for protected/unprotected traffic. A connection
    // established with protection disabled cannot be borrowed by a protected request.
    private val normal by lazy { create(false) }
    private val guarded by lazy { create(true) }
    private val directClients = linkedMapOf<Pair<android.net.Network, Boolean>, OkHttpClient>()
    @Synchronized private fun directClient(protect: Boolean): OkHttpClient {
        val network = DirectSourceNetwork.select()
        val key = network to protect
        return directClients.getOrPut(key) { create(protect, network) }.also {
            while (directClients.size > 4) {
                val old = directClients.keys.first()
                directClients.remove(old)?.connectionPool?.evictAll()
            }
        }
    }
    fun client(connectMs: Int, readMs: Int, redirects: Boolean = false, direct: Boolean = false): OkHttpClient {
        val base = if (direct) directClient(SafeNet.protectionEnabled)
            else if (SafeNet.protectionEnabled) guarded else normal
        val builder = base.newBuilder().connectTimeout(connectMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(readMs.toLong(), TimeUnit.MILLISECONDS).writeTimeout(readMs.toLong(), TimeUnit.MILLISECONDS)
        if (redirects) builder.addInterceptor(Interceptor { chain ->
            var request = chain.request()
            repeat(5) {
                if (!SafeNet.validAudio(request.url.toString())) throw IOException("音源重定向地址无效")
                val result = chain.proceed(request)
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
            }).setUserAgent(MEDIA_USER_AGENT)
                .setDefaultRequestProperties(mapOf("Accept" to "*/*")).createDataSource()
        }
}
