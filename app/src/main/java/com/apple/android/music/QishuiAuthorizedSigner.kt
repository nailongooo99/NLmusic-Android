package com.apple.android.music

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Interoperable POST /sign protocol, based on the uploaded myMusic documentation.
 * It does not implement DRM, forge a login, or sign passport/security verification.
 * Only a verified account with explicitly saved service consent may use it.
 */
internal object QishuiAuthorizedSigner {
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS).build()

    private val postPaths = setOf("/luna/pc/track_v2", "/luna/pc/action",
        "/luna/pc/me/recently-played-media", "/luna/pc/feed/song-tab", "/luna/pc/feed/mode")
    private val getPaths = setOf("/luna/pc/me", "/luna/pc/me/playlist",
        "/luna/pc/me/recently-played-media", "/luna/pc/playlist/detail",
        "/luna/pc/search/track", "/luna/pc/search/playlist")
    const val PC_USER_AGENT = "LunaPC/3.3.0(359450208)"
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun eligible(path: String, payload: JSONObject?, cookie: String?): Boolean =
        !cookie.isNullOrBlank() && (if (payload != null) path in postPaths else path in getPaths)

    fun bodyHash(body: String): String = MessageDigest.getInstance("MD5")
        .digest(body.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02X".format(Locale.ROOT, it.toInt() and 0xff) }

    /** Stable business identity; the separate QR Passport identity is unchanged. */
    fun businessQuery(session: QishuiSignerSession): Map<String, String> {
        val device = session.deviceId
        return linkedMapOf(
            "aid" to "386088", "app_name" to "luna_pc",
            "region" to "cn", "geo_region" to "cn", "os_region" to "cn",
            "sim_region" to "", "device_id" to device, "cdid" to "",
            "iid" to device, "version_name" to "3.3.0", "version_code" to "30030000",
            "channel" to "official", "build_mode" to "master",
            "network_carrier" to "", "ac" to "wifi", "tz_name" to "Asia/Shanghai",
            "resolution" to "", "device_platform" to "windows", "device_type" to "Windows",
            "os_version" to "Windows 11", "fp" to device
        )
    }

    fun sign(original: Request, body: String, session: QishuiSignerSession): Request =
        synchronized(session) {
            require(original.url.isHttps && original.url.host == "api.qishui.com" &&
                original.url.port == 443 &&
                ((original.method == "POST" && original.url.encodedPath in postPaths) ||
                 (original.method == "GET" && original.url.encodedPath in getPaths && body.isEmpty())) &&
                original.header("Cookie") == session.cookie)
            check(MusicAccountVault.signerFor(session.cookie) === session) { "汽水签名授权已变化" }

            fun withIdentity(device: String): Request = original.newBuilder()
                .url(original.url.newBuilder().setQueryParameter("device_id", device)
                    .setQueryParameter("iid", device).setQueryParameter("fp", device).build()).build()

            // The reference adopts device_id from /sign. If the service announces
            // a different valid identity, obtain a new signature over that exact URL
            // before sending any business request. No business write is repeated.
            if (!session.signerIdentityResolved) {
                // The signer is already explicitly authorized for this account. Ask it
                // for its identity without naming a local device; discard these headers.
                val identityRequest = original.newBuilder().url(original.url.newBuilder()
                    .removeAllQueryParameters("device_id").removeAllQueryParameters("iid")
                    .removeAllQueryParameters("fp").build()).build()
                val identity = exchange(identityRequest, body, session)
                val supplied = identity.optString("device_id")
                if ((identity.has("ok") && identity.opt("ok") != true) ||
                    !QishuiSignerPolicy.validServiceDevice(supplied))
                    throw IOException("签名器未返回有效设备身份；请检查签名服务版本和账号授权")
                session.deviceId = supplied
                session.signerIdentityResolved = true
            }
            var device = session.deviceId
            var unsigned = withIdentity(device)
            var root = exchange(unsigned, body, session)
            val returned = root.optString("device_id")
            if (returned.isNotBlank() && returned != device) {
                if (!QishuiSignerPolicy.validServiceDevice(returned) ||
                    (root.has("ok") && root.opt("ok") != true))
                    throw IOException("汽水签名器设备标识无效")
                device = returned
                unsigned = withIdentity(device)
                root = exchange(unsigned, body, session)
            }
            val outgoing = applyResponse(unsigned, device, root)
            check(MusicAccountVault.signerFor(session.cookie) === session) { "汽水签名授权已变化" }
            session.deviceId = device
            outgoing
        }

    private fun exchange(original: Request, body: String, session: QishuiSignerSession): JSONObject {
        val config = session.config
        val headers = JSONObject()
        original.headers.names().forEach { name ->
            original.header(name)?.let { headers.put(name, it) }
        }
        val data = JSONObject().put("url", original.url.toString())
            .put("method", original.method).put("body", body)
            .put("ts_ms", System.currentTimeMillis()).put("headers", headers)
        val signingRequest = Request.Builder().url(config.endpoint)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + config.token)
            .post(data.toString().toRequestBody(jsonType)).build()
        var raw: String? = null
        for (attempt in 0..1) {
            if (MusicAccountVault.signerFor(session.cookie) !== session)
                throw IOException("汽水签名授权已变化")
            val retry = client.newCall(signingRequest).execute().use { response ->
                if (attempt == 0 && response.code in setOf(429, 503)) true
                else {
                    if (!response.isSuccessful) throw IOException("汽水签名服务 HTTP ${response.code}")
                    val source = response.body?.source() ?: throw IOException("汽水签名服务响应为空")
                    if (source.request(128L * 1024L + 1L)) throw IOException("汽水签名服务响应过大")
                    raw = source.readUtf8()
                    false
                }
            }
            if (!retry) break
            Thread.sleep(1000L)
        }
        val root = try { JSONObject(raw ?: throw IOException("汽水签名服务响应为空")) }
        catch (_: Exception) { throw IOException("汽水签名服务响应格式无效") }
        if (MusicAccountVault.signerFor(session.cookie) !== session)
            throw IOException("汽水签名授权已变化")
        return root
    }

    /** Never accept a replacement request URL, Cookie, Host or arbitrary returned headers. */
    internal fun applyResponse(original: Request, deviceId: String, root: JSONObject): Request {
        if (root.has("ok") && root.opt("ok") != true)
            throw IOException("汽水签名服务拒绝请求")
        val returnedDevice = root.optString("device_id")
        if (!QishuiSignerPolicy.deviceMatches(deviceId, returnedDevice))
            throw IOException("签名服务设备标识不一致")
        val signed = original.newBuilder()
        val accepted = linkedMapOf<String, String>()
        fun accept(name: String, value: Any?) {
            val normalized = QishuiSignerPolicy.signatureHeader(name) ?: return
            if (value !is String) return
            if (!QishuiSignerPolicy.visibleAscii(value, 8192))
                throw IOException("汽水签名头格式无效")
            val old = accepted.put(normalized, value)
            if (old != null && old != value) throw IOException("汽水签名头重复")
        }
        root.optJSONObject("headers")?.let { obj ->
            obj.keys().asSequence().take(65).forEach { key -> accept(key, obj.opt(key)) }
        }
        root.keys().asSequence().take(65).forEach { key -> accept(key, root.opt(key)) }
        accepted.forEach { (name, value) -> signed.header(name, value) }
        val url = original.url.newBuilder()
        var queryCount = 0
        listOf("ms_token" to "msToken", "a_bogus" to "a_bogus").forEach { (field, key) ->
            val value = root.opt(field)
            if (value != null && value != JSONObject.NULL && value != "") {
                if (value !is String || !QishuiSignerPolicy.visibleAscii(value, 4096)) throw IOException("汽水签名参数格式无效")
                url.setQueryParameter(key, value)
                queryCount++
            }
        }
        if (accepted.isEmpty() && queryCount == 0) throw IOException("汽水签名服务未返回签名")
        return signed.url(url.build()).build()
    }
}
