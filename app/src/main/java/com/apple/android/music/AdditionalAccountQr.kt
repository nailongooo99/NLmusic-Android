package com.apple.android.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.Response
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.concurrent.ArrayBlockingQueue
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

internal class AccountLoginError(message: String) : IOException(message)
internal interface NativeAccountQr {
    fun close() {}
    fun create(): Bitmap
    fun poll(): Scan
    fun authorize(): Scan = throw IOException("平台未提供此授权方式")
    fun remainingConsentMillis(): Long = 0L
    sealed interface Scan {
        data object Waiting : Scan
        data object Scanned : Scan
        data object Expired : Scan
        data object Consent : Scan
        class Success(val credential: String, val profile: NeteaseAccountProfile) : Scan
    }
}

/** Strictly host-scoped cookies and bounded responses; no shared WebView cookie jar. */
private class AccountHttp(private val domains: Set<String>) {
    @Volatile private var closed = false
    private val jar = mutableListOf<Cookie>()
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS).cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                synchronized(jar) {
                    if (closed) return
                    cookies.forEach { cookie ->
                        jar.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                        if (cookie.expiresAt > System.currentTimeMillis()) jar.add(cookie)
                    }
                }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(jar) {
                if (closed) emptyList()
                else jar.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
            }
        }).addNetworkInterceptor { chain ->
            val original = chain.request()
            val explicit = original.tag(ExplicitAccountCookie::class.java)
            chain.proceed(if (explicit == null) original else original.newBuilder()
                .header("Cookie", explicit.value).build())
        }.build()
    private class ExplicitAccountCookie(val value: String)
    class Reply(val bytes: ByteArray, val location: String?, val code: Int) {
        fun json() = JSONObject(bytes.toString(Charsets.UTF_8))
    }
    fun allowed(url: HttpUrl): Boolean = url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
        domains.any { url.host == it || url.host.endsWith(".$it") }
    fun cookie(url: String, name: String): String = synchronized(jar) {
        jar.lastOrNull { it.name == name && it.expiresAt > System.currentTimeMillis() && it.matches(url.toHttpUrl()) }?.value.orEmpty()
    }
    fun cookieForDomain(name: String): String = synchronized(jar) {
        jar.lastOrNull { it.name == name && it.expiresAt > System.currentTimeMillis() }?.value.orEmpty()
    }
    fun call(url: String, query: Map<String, String> = emptyMap(), form: Map<String, String>? = null,
             payload: JSONObject? = null, headers: Map<String, String> = emptyMap(),
             allowRedirect: Boolean = false): Reply {
        if (closed) throw AccountLoginError("登录请求会话已关闭")
        val target = url.toHttpUrl().newBuilder().apply {
            query.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        require(allowed(target)) { "登录请求地址未通过校验" }
        val request = Request.Builder().url(target).header("User-Agent", "Mozilla/5.0 NailongMusic/3.4")
        headers.forEach { (key, value) ->
            request.header(key, value)
            if (key.equals("Cookie", ignoreCase = true))
                request.tag(ExplicitAccountCookie::class.java, ExplicitAccountCookie(value))
        }
        when {
            form != null -> request.post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build())
            payload != null -> request.post(payload.toString().toRequestBody("application/json".toMediaType()))
            else -> request.get()
        }
        return client.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful && !(allowRedirect && response.code in 300..399))
                throw AccountLoginError("平台请求失败（HTTP ${response.code}）")
            val source = response.body?.source()
            if (source?.request(2L * 1024 * 1024 + 1) == true) throw IOException("平台响应过大")
            Reply(source?.readByteArray() ?: ByteArray(0), response.header("Location"), response.code)
        }
    }

    fun close() {
        closed = true
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        synchronized(jar) { jar.clear() }
    }
}
private fun JSONObject.field(vararg keys: String): String =
    keys.firstNotNullOfOrNull { optString(it).takeIf { value -> value.isNotBlank() && value != "null" } }.orEmpty()
private fun JSONObject.arrayObjects(key: String): List<JSONObject> =
    optJSONArray(key)?.let { (0 until it.length()).mapNotNull(it::optJSONObject) }.orEmpty()
private fun JSONObject.deepField(vararg keys: String): String {
    val direct = field(*keys)
    if (direct.isNotBlank()) return direct
    return keys().asSequence().mapNotNull { optJSONObject(it) }.map { it.deepField(*keys) }
        .firstOrNull(String::isNotBlank).orEmpty()
}
private fun encodeQr(value: String): Bitmap {
    val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 320, 320)
    return Bitmap.createBitmap(IntArray(320 * 320) { index ->
        if (matrix[index % 320, index / 320]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }, 320, 320, Bitmap.Config.ARGB_8888)
}
private fun parseCredential(value: String): Map<String, String> = value.split(';').mapNotNull {
    val key = it.substringBefore('=').trim()
    val secret = it.substringAfter('=', "").trim()
    if (key.matches(Regex("[A-Za-z0-9_]+")) && secret.isNotBlank() &&
        !secret.contains('\n') && !secret.contains('\r')) key to secret else null
}.toMap()
private fun packCredential(values: Map<String, String>) = values.entries.joinToString("; ") { "${it.key}=${it.value}" }

/**
 * QQ's provider-issued QR image and PTUI states from Coda QQMusicAuth.
 * The scanner confirms the login, then the user explicitly approves the OAuth
 * continuation. No browser credential extraction, and no silent authorization.
 */
internal class QQNativeQr : NativeAccountQr {
    private val http = AccountHttp(setOf("qq.com"))
    private val referer = mapOf("Referer" to "https://xui.ptlogin2.qq.com/")
    private var qr = ""
    private var loginSig = ""
    private var deadline = 0L
    private var callback: String? = null
    private var nickname = ""
    override fun close() {
        http.close()
        qr = ""; loginSig = ""; callback = null; nickname = ""; deadline = 0L
    }
    private fun hash(value: String, initial: Int): Int {
        var h = initial
        value.forEach { h = h * 33 + it.code }
        return h and Int.MAX_VALUE
    }
    override fun create(): Bitmap {
        http.call("https://xui.ptlogin2.qq.com/cgi-bin/xlogin",
            mapOf("appid" to "716027609", "daid" to "383", "style" to "33",
                "s_url" to "https://graph.qq.com/oauth2.0/login_jump", "pt_3rd_aid" to "100497308",
                 "login_text" to "登录", "hide_title_bar" to "1", "hide_border" to "1",
                 "target" to "self", "theme" to "2", "verify_theme" to ""),
            headers = referer, allowRedirect = true)
        loginSig = http.cookieForDomain("pt_login_sig")
        if (loginSig.isBlank()) throw AccountLoginError("QQ 未签发扫码会话，请刷新二维码")
        val reply = http.call("https://ssl.ptlogin2.qq.com/ptqrshow",
            mapOf("appid" to "716027609", "e" to "2", "l" to "M", "s" to "3", "d" to "72",
                "v" to "4", "t" to Math.random().toString(), "daid" to "383", "pt_3rd_aid" to "100497308"),
            headers = referer)
        qr = http.cookieForDomain("qrsig")
        if (qr.isBlank()) throw AccountLoginError("QQ 平台未签发二维码")
        deadline = SystemClock.elapsedRealtime() + 180_000L
        return BitmapFactory.decodeByteArray(reply.bytes, 0, reply.bytes.size)
            ?: throw AccountLoginError("QQ 二维码图片无效")
    }
    override fun poll(): NativeAccountQr.Scan {
        if (qr.isBlank() || SystemClock.elapsedRealtime() >= deadline) return NativeAccountQr.Scan.Expired
        if (callback != null) return NativeAccountQr.Scan.Consent
        val reply = http.call("https://ssl.ptlogin2.qq.com/ptqrlogin", mapOf(
            "u1" to "https://graph.qq.com/oauth2.0/login_jump", "ptqrtoken" to hash(qr, 0).toString(),
            "ptredirect" to "0", "h" to "1", "t" to "1", "g" to "1", "from_ui" to "1",
            "ptlang" to "2052", "action" to "0-0-${System.currentTimeMillis()}",
            "js_ver" to "22080914", "js_type" to "1", "login_sig" to loginSig, "pt_uistyle" to "40",
            "aid" to "716027609", "daid" to "383", "pt_3rd_aid" to "100497308"),
            headers = referer + ("Cookie" to listOf("qrsig=$qr", "pt_login_sig=$loginSig").joinToString("; ")))
        // Parse only quoted fields; never evaluate remote JavaScript.
        val fields = Regex("'((?:\\\\.|[^'\\\\])*)'|\"((?:\\\\.|[^\"\\\\])*)\"").findAll(reply.bytes.toString(Charsets.UTF_8))
            .map { match -> (match.groups[1]?.value ?: match.groups[2]?.value.orEmpty()).replace("\\'", "'").replace("\\\"", "\"") }
            .toList()
        return when (fields.firstOrNull()) {
            "65", "68" -> NativeAccountQr.Scan.Expired
            "66" -> NativeAccountQr.Scan.Waiting
            "67" -> NativeAccountQr.Scan.Scanned
            "0" -> {
                callback = fields.firstOrNull { it.startsWith("https://") }?.takeIf {
                    runCatching { http.allowed(it.toHttpUrl()) }.getOrDefault(false)
                } ?: throw AccountLoginError("QQ 登录跳转地址无效")
                nickname = fields.lastOrNull().orEmpty()
                NativeAccountQr.Scan.Consent
            }
            else -> throw AccountLoginError("QQ 返回未知扫码状态，请刷新二维码")
        }
    }
    override fun remainingConsentMillis(): Long = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    override fun authorize(): NativeAccountQr.Scan {
        if (SystemClock.elapsedRealtime() >= deadline) return NativeAccountQr.Scan.Expired
        var next = callback ?: throw AccountLoginError("请先完成扫码确认")
        for (i in 0 until 6) {
            val url = next.toHttpUrl()
            val reply = http.call(next, headers = referer, allowRedirect = true)
            val location = reply.location ?: break
            if (reply.code !in 300..399) break
            next = url.resolve(location)?.takeIf(http::allowed)?.toString()
                ?: throw AccountLoginError("QQ 授权跳转未通过校验")
        }
        val authUrl = "https://graph.qq.com/oauth2.0/authorize"
        val graphKey = http.cookie(authUrl, "p_skey").ifBlank { http.cookie(authUrl, "skey") }
        if (graphKey.isBlank()) throw AccountLoginError("QQ 未签发授权会话")
        val state = UUID.randomUUID().toString()
        val auth = http.call(authUrl, form = mapOf(
            "response_type" to "code", "client_id" to "100497308",
            "redirect_uri" to "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/",
            "scope" to "all", "state" to state, "from_ptlogin" to "1", "src" to "1", "update_auth" to "1",
             "switch" to "", "openapi" to "80901010_1030", "ui" to UUID.randomUUID().toString(),
            "g_tk" to hash(graphKey, 5381).toString(), "auth_time" to System.currentTimeMillis().toString()),
            headers = mapOf("Referer" to "https://graph.qq.com/"), allowRedirect = true)
        val redirect = auth.location?.let { authUrl.toHttpUrl().resolve(it) }
            ?.takeIf { http.allowed(it) && it.host == "y.qq.com" }
            ?: throw AccountLoginError("QQ 音乐未返回授权凭证")
        if (redirect.queryParameter("state") != state) throw AccountLoginError("QQ 授权状态不匹配")
        val code = redirect.queryParameter("code")?.takeIf(String::isNotBlank) ?: throw AccountLoginError("QQ 授权码为空")
        val response = http.call("https://u.y.qq.com/cgi-bin/musicu.fcg",
            payload = JSONObject().put("comm", JSONObject().put("ct", 24).put("cv", 0)
                .put("platform", "yqq").put("g_tk", 5381).put("tmeLoginType", 2))
                .put("req", JSONObject().put("module", "QQConnectLogin.LoginServer").put("method", "QQLogin")
                    .put("param", JSONObject().put("code", code))),
            headers = mapOf("Referer" to "https://y.qq.com/")).json()
        val request = response.optJSONObject("req") ?: throw AccountLoginError("QQ 音乐登录响应异常")
        if (response.optInt("code", -1) != 0 || request.optInt("code", -1) != 0)
            throw AccountLoginError("QQ 音乐授权未获平台确认")
        val data = request.optJSONObject("data") ?: throw AccountLoginError("QQ 音乐凭证为空")
        return qqVerifiedLogin(data, defaultType = 2, nickname = nickname)
    }
}

private fun qqVerifiedLogin(data: JSONObject, defaultType: Int, nickname: String = ""): NativeAccountQr.Scan.Success {
    val id = listOf(data.field("str_musicid"), data.field("musicid"))
        .firstOrNull { it.matches(Regex("[0-9]{1,20}")) && it != "0" }
        ?: throw AccountLoginError("QQ 音乐没有签发有效账号标识")
    val key = data.field("musickey").takeIf { it.isNotBlank() && it.length <= 8192 &&
        it.none { ch -> ch == ';' || ch == '\r' || ch == '\n' } }
        ?: throw AccountLoginError("QQ 音乐没有签发有效凭证")
    val loginType = data.optInt("loginType", defaultType)
    val credentials = linkedMapOf("uin" to id, "str_musicid" to id, "musickey" to key,
        "qm_keyst" to key, "qqmusic_key" to key, "music_login_type" to loginType.toString())
    listOf("encryptUin", "openid", "unionid", "refresh_token", "refresh_key", "musickeyCreateTime", "keyExpiresIn")
        .forEach { field -> data.field(field).takeIf { it.isNotBlank() &&
            it.none { ch -> ch == ';' || ch == '\r' || ch == '\n' } }?.let { credentials[field] = it } }
    if (loginType == 1) {
        credentials["wxuin"] = "o$id"
        credentials["openid"]?.let { credentials["wxopenid"] = it }
    }
    val packed = packCredential(credentials)
    val profile = QQAccountData.profile(packed)
    return NativeAccountQr.Scan.Success(packed,
        profile.copy(nickname = profile.nickname.ifBlank { data.field("nick").ifBlank { nickname.ifBlank { "QQ音乐用户" } } }))
}

/** CurrentMusicX phone-code RPC; stop on provider security challenges. */
internal object QQPhoneLogin {
    private fun rpc(method: String, params: JSONObject): JSONObject {
        val module = "music.login.LoginServer"
        val key = "$module.$method"
        val comm = JSONObject().put("ct", 11).put("cv", 14090008).put("v", 14090008)
            .put("chid", "10003505").put("tmeAppID", "qqmusic").put("format", "json")
            .put("inCharset", "utf-8").put("outCharset", "utf-8").put("uid", "0")
            .put("QIMEI", "").put("tmeLoginType", 0).put("tmeLoginMethod", "3")
        val http = AccountHttp(setOf("qq.com"))
        val root = try {
            http.call("https://u.y.qq.com/cgi-bin/musicu.fcg",
                payload = JSONObject().put("comm", comm).put(key,
                    JSONObject().put("module", module).put("method", method).put("param", params)),
                headers = mapOf("Referer" to "https://y.qq.com/", "User-Agent" to "QQMusic 14090008(android 10)")).json()
        } finally { http.close() }
        val node = root.optJSONObject(key) ?: throw AccountLoginError("QQ 音乐登录响应异常，请使用扫码登录")
        val code = node.optInt("code", node.optInt("ret", -1))
        if (root.optInt("code", root.optInt("ret", -1)) != 0 || code != 0) {
            val tip = when (code) {
                10017 -> "验证码获取过于频繁，请稍后重试"
                20261 -> "验证码已过期，请重新获取"
                20271 -> "验证码不正确"
                20274 -> "请先在 QQ 音乐 App 绑定该手机号"
                20279 -> "登录设备数已达上限，请在官方 App 管理设备"
                104604 -> "验证码错误次数过多，请稍后再试"
                else -> "QQ 音乐拒绝请求或要求安全验证，请使用官方 App/扫码登录（$code）"
            }
            throw AccountLoginError(tip)
        }
        return node.optJSONObject("data") ?: JSONObject()
    }
    fun send(phone: String) {
        require(phone.matches(Regex("[0-9]{11}")))
        rpc("SendPhoneAuthCode", JSONObject().put("tmeAppid", "qqmusic")
            .put("phoneNo", phone).put("areaCode", "86"))
    }
    fun login(phone: String, code: String): NativeAccountQr.Scan.Success {
        require(phone.matches(Regex("[0-9]{11}")) && code.matches(Regex("[0-9]{4,8}")))
        return qqVerifiedLogin(rpc("Login", JSONObject().put("code", code)
            .put("phoneNo", phone).put("loginMode", 1)), defaultType = 2)
    }
}

/** Coda's WeChat OAuth and music.login.LoginServer channel separation.
 * Use server-issued codes only; do not fabricate QIMEI or an official device session. */
private fun qqLoginRpc(method: String, params: JSONObject, loginType: Int? = null,
                       ct: Int = 11, cv: Int = 14090008): JSONObject {
    val comm = JSONObject().put("ct", ct).put("cv", cv).put("tmeAppID", "qqmusic")
    loginType?.let { comm.put("tmeLoginType", it) }
    val root = AccountHttp(setOf("qq.com")).call("https://u.y.qq.com/cgi-bin/musicu.fcg",
        payload = JSONObject().put("comm", comm).put("req_0", JSONObject()
            .put("module", "music.login.LoginServer").put("method", method).put("param", params)),
        headers = mapOf("Referer" to "https://y.qq.com/")).json()
    val block = root.optJSONObject("req_0") ?: throw AccountLoginError("QQ 音乐登录响应格式异常")
    if (root.optInt("code", -1) != 0 || block.optInt("code", -1) != 0 || block.optInt("subcode", 0) != 0)
        throw AccountLoginError("QQ 音乐登录服务拒绝请求（${root.optInt("code", -1)}/${block.optInt("code", -1)}/${block.optInt("subcode", 0)}）；可切换其他扫码方式")
    return block.optJSONObject("data") ?: throw AccountLoginError("QQ 音乐登录响应为空")
}

internal class QQWechatQr : NativeAccountQr {
    private val http = AccountHttp(setOf("weixin.qq.com"))
    private val appId = "wx48db31d50e334801"
    private var uuid = ""
    private var deadline = 0L
    private var scanned = false
    private var code = ""
    override fun close() {
        http.close()
        uuid = ""; code = ""; scanned = false; deadline = 0L
    }
    override fun create(): Bitmap {
        val page = http.call("https://open.weixin.qq.com/connect/qrconnect", mapOf(
            "appid" to appId, "redirect_uri" to "https://y.qq.com/portal/wx_redirect.html?login_type=2&surl=https://y.qq.com/",
            "response_type" to "code", "scope" to "snsapi_login", "state" to UUID.randomUUID().toString(),
            "href" to "https://y.qq.com/mediastyle/music_v17/src/css/popup_wechat.css#wechat_redirect"))
        uuid = Regex("uuid=([A-Za-z0-9_-]+)\\\"").find(page.bytes.toString(Charsets.UTF_8))?.groupValues?.get(1)
            ?: throw AccountLoginError("微信未签发扫码标识")
        val image = http.call("https://open.weixin.qq.com/connect/qrcode/$uuid",
            headers = mapOf("Referer" to "https://open.weixin.qq.com/connect/qrconnect"))
        deadline = SystemClock.elapsedRealtime() + 180_000L
        return BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size)
            ?: throw AccountLoginError("微信二维码图片无效")
    }
    override fun poll(): NativeAccountQr.Scan {
        if (uuid.isBlank() || SystemClock.elapsedRealtime() >= deadline) return NativeAccountQr.Scan.Expired
        if (code.isNotBlank()) return NativeAccountQr.Scan.Consent
        val query = mutableMapOf("uuid" to uuid, "_" to System.currentTimeMillis().toString())
        if (scanned) query["last"] = "404"
        val result = try { http.call("https://lp.open.weixin.qq.com/connect/l/qrconnect", query,
            headers = mapOf("Referer" to "https://open.weixin.qq.com/")) }
            catch (_: java.net.SocketTimeoutException) { return if (scanned) NativeAccountQr.Scan.Scanned else NativeAccountQr.Scan.Waiting }
        val text = result.bytes.toString(Charsets.UTF_8)
        val status = Regex("""window\.wx_errcode\s*=\s*(\d+)""").find(text)?.groupValues?.get(1)
            ?: throw AccountLoginError("微信扫码状态响应异常")
        return when (status) {
            "408" -> if (scanned) NativeAccountQr.Scan.Scanned else NativeAccountQr.Scan.Waiting
            "404" -> { scanned = true; NativeAccountQr.Scan.Scanned }
            "405" -> {
                code = Regex("""window\.wx_code\s*=\s*'([^']+)'""").find(text)?.groupValues?.get(1).orEmpty()
                if (code.isBlank()) throw AccountLoginError("微信未返回授权码")
                NativeAccountQr.Scan.Consent
            }
            "402", "403" -> NativeAccountQr.Scan.Expired
            else -> throw AccountLoginError("微信扫码未成功（$status）")
        }
    }
    override fun remainingConsentMillis(): Long = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    override fun authorize(): NativeAccountQr.Scan {
        if (SystemClock.elapsedRealtime() >= deadline || code.isBlank()) return NativeAccountQr.Scan.Expired
        val result = qqLoginRpc("Login", JSONObject().put("code", code).put("strAppid", appId), 1)
        code = ""
        return qqVerifiedLogin(result, 1)
    }
}

/** Coda's MQTT v5 framing for the user-initiated QQ Music App QR channel. */
private object QQMusicQrPackets {
    data class Packet(val header: Int, val body: ByteArray)
    data class Properties(val fields: Map<String, String>, val next: Int)
    private fun invalid(): Nothing = throw AccountLoginError("QQ 音乐扫码连接返回无效数据")
    private fun length(value: Int): ByteArray {
        require(value in 0..1_048_576)
        var n = value
        val out = java.io.ByteArrayOutputStream()
        do {
            val digit = n % 128
            n /= 128
            out.write(digit or if (n > 0) 128 else 0)
        } while (n > 0)
        return out.toByteArray()
    }
    private fun utf8(value: String): ByteArray {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 65535)
        return byteArrayOf((bytes.size shr 8).toByte(), bytes.size.toByte()) + bytes
    }
    private fun packet(header: Int, body: ByteArray) = byteArrayOf(header.toByte()) + length(body.size) + body
    private fun users(vararg fields: Pair<String, String>): ByteArray =
        fields.fold(ByteArray(0)) { bytes, (key, value) -> bytes + byteArrayOf(0x26) + utf8(key) + utf8(value) }
    fun connect(id: String): ByteArray {
        val properties = byteArrayOf(0x15) + utf8("pass") + users(
            "tmeAppID" to "qqmusic", "business" to "management", "hashTag" to id,
            "clientTag" to "management.user", "userID" to id)
        val clientId = System.currentTimeMillis().toString() + kotlin.random.Random.nextInt(1000, 10000)
        return packet(0x10, utf8("MQTT") + byteArrayOf(5, 2, 0, 45) +
            length(properties.size) + properties + utf8(clientId))
    }
    fun subscribe(id: String): ByteArray {
        val properties = users("authorization" to "tmelogin", "pubsub" to "unicast")
        return packet(0x82, byteArrayOf(0, 1) + length(properties.size) +
            properties + utf8("management.qrcode_login/$id") + byteArrayOf(0))
    }
    private fun variable(bytes: ByteArray, offset: Int): Pair<Int, Int>? {
        var value = 0
        var multiplier = 1
        repeat(4) { i ->
            val at = offset + i
            if (at !in bytes.indices) return null
            val digit = bytes[at].toInt() and 255
            value += (digit and 127) * multiplier
            if (value > 1_048_576) invalid()
            if (digit and 128 == 0) return value to (at + 1)
            multiplier *= 128
        }
        invalid()
    }
    fun split(bytes: ByteArray): Pair<Packet, ByteArray>? {
        if (bytes.isEmpty()) return null
        val (size, start) = variable(bytes, 1) ?: return null
        val end = start + size
        if (end > bytes.size) return null
        return Packet(bytes[0].toInt() and 255, bytes.copyOfRange(start, end)) to
            bytes.copyOfRange(end, bytes.size)
    }
    fun string(bytes: ByteArray, offset: Int): Pair<String, Int> {
        if (offset < 0 || offset + 2 > bytes.size) invalid()
        val size = (bytes[offset].toInt() and 255) * 256 + (bytes[offset + 1].toInt() and 255)
        val start = offset + 2
        val end = start + size
        if (end > bytes.size) invalid()
        return bytes.copyOfRange(start, end).toString(Charsets.UTF_8) to end
    }
    fun properties(bytes: ByteArray, offset: Int): Properties {
        val (size, start) = variable(bytes, offset) ?: invalid()
        val end = start + size
        if (end > bytes.size) invalid()
        var cursor = start
        val result = mutableMapOf<String, String>()
        while (cursor < end) {
            val id = bytes[cursor++].toInt() and 255
            when (id) {
                0x26 -> {
                    val (key, next) = string(bytes, cursor)
                    val (value, after) = string(bytes, next)
                    result[key] = value
                    cursor = after
                }
                0x03, 0x08, 0x12, 0x15, 0x1a, 0x1c, 0x1f, 0x09, 0x16 -> {
                    val (value, next) = string(bytes, cursor)
                    if (id == 0x1c) result["serverReference"] = value
                    cursor = next
                }
                0x13, 0x21, 0x22, 0x23 -> cursor += 2
                0x02, 0x11, 0x18, 0x27 -> cursor += 4
                0x01, 0x17, 0x19, 0x24, 0x25, 0x28, 0x29, 0x2a -> cursor++
                0x0b -> cursor = variable(bytes, cursor)?.second ?: invalid()
                else -> invalid()
            }
            if (cursor > end) invalid()
        }
        return Properties(result, end)
    }
}

internal class QQMusicAppQr : NativeAccountQr {
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private var incoming = ArrayBlockingQueue<ByteArray>(32)
    @Volatile private var disconnected = false
    private var buffered = ByteArray(0)
    private var id = ""
    private var deadline = 0L
    private var lastPing = 0L
    private var scanned = false
    private var pending: Pair<Long, String>? = null
    private var fallbackType = 6
    private var reconnects = 0
    private fun send(bytes: ByteArray) {
        if (socket?.send(bytes.toByteString()) != true) throw AccountLoginError("QQ 音乐扫码连接已断开，请刷新")
    }
    private fun next(waitMs: Long): QQMusicQrPackets.Packet? {
        val end = SystemClock.elapsedRealtime() + waitMs
        while (true) {
            QQMusicQrPackets.split(buffered)?.let { (packet, tail) -> buffered = tail; return packet }
            if (disconnected) throw AccountLoginError("QQ 音乐扫码连接已断开，请刷新")
            val remaining = end - SystemClock.elapsedRealtime()
            if (remaining <= 0) return null
            val frame = incoming.poll(remaining.coerceAtMost(300), TimeUnit.MILLISECONDS) ?: continue
            if (frame.size + buffered.size > 1_048_576) throw AccountLoginError("QQ 音乐扫码响应过大")
            buffered += frame
        }
    }
    private fun connect() {
        var path = "/ws/handshake"
        repeat(4) { redirect ->
            socket?.cancel()
            buffered = ByteArray(0)
            val queue = ArrayBlockingQueue<ByteArray>(32)
            incoming = queue
            disconnected = false
            socket = client.newWebSocket(Request.Builder().url("wss://mu.y.qq.com$path")
                .header("Sec-WebSocket-Protocol", "mqtt").build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (!webSocket.send(QQMusicQrPackets.connect(id).toByteString())) webSocket.cancel()
                }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (bytes.size > 1_048_576 || !queue.offer(bytes.toByteArray())) webSocket.cancel()
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (incoming === queue) disconnected = true
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (incoming === queue) disconnected = true
                }
            })
            val ack = next(9_000) ?: throw AccountLoginError("QQ 音乐扫码握手超时")
            if (ack.header shr 4 != 2 || ack.body.size < 3) throw AccountLoginError("QQ 音乐扫码握手异常")
            val reason = ack.body[1].toInt() and 255
            if (reason != 0) {
                val reference = QQMusicQrPackets.properties(ack.body, 2).fields["serverReference"]
                if (reason !in listOf(0x9c, 0x9d) || redirect >= 3 ||
                    reference == null || !reference.matches(Regex("[A-Za-z0-9._:-]{1,128}")))
                    throw AccountLoginError("QQ 音乐扫码握手被拒绝（$reason）")
                path = "/ws/handshake/$reference"
            } else {
                send(QQMusicQrPackets.subscribe(id))
                val subscription = next(9_000) ?: throw AccountLoginError("QQ 音乐扫码订阅超时")
                if (subscription.header shr 4 != 9 || subscription.body.size < 4 ||
                    (subscription.body.last().toInt() and 255) >= 128)
                    throw AccountLoginError("QQ 音乐扫码订阅失败")
                lastPing = SystemClock.elapsedRealtime()
                return
            }
        }
        throw AccountLoginError("QQ 音乐扫码连接失败")
    }
    override fun create(): Bitmap {
        val data = qqLoginRpc("CreateQRCode", JSONObject().put("tmeAppID", "qqmusic")
            .put("ct", 11).put("cv", 14090008), ct = 23, cv = 0)
        id = data.field("qrcodeID").takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,256}")) }
            ?: throw AccountLoginError("QQ 音乐未签发 App 扫码标识")
        val bytes = try { android.util.Base64.decode(data.field("qrcode").substringAfterLast(','), android.util.Base64.DEFAULT) }
            catch (_: IllegalArgumentException) { throw AccountLoginError("QQ 音乐 App 二维码无效") }
        val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw AccountLoginError("QQ 音乐 App 二维码图片无效")
        deadline = SystemClock.elapsedRealtime() + data.optLong("expiresIn", 180).coerceIn(10, 180) * 1000L
        connect() // Only display the image after a successful subscription.
        return image
    }
    override fun poll(): NativeAccountQr.Scan {
        if (SystemClock.elapsedRealtime() >= deadline) return NativeAccountQr.Scan.Expired
        if (pending != null) return NativeAccountQr.Scan.Consent
        if (disconnected) {
            if (reconnects++ >= 2) throw AccountLoginError("QQ 音乐扫码连接多次中断，请刷新")
            connect()
            if (SystemClock.elapsedRealtime() >= deadline) return NativeAccountQr.Scan.Expired
        }
        if (SystemClock.elapsedRealtime() - lastPing >= 25_000L) {
            send(byteArrayOf(0xc0.toByte(), 0))
            lastPing = SystemClock.elapsedRealtime()
        }
        val packet = next(1_500) ?: return if (scanned) NativeAccountQr.Scan.Scanned else NativeAccountQr.Scan.Waiting
        if (packet.header shr 4 != 3) return NativeAccountQr.Scan.Waiting
        val (topic, offset) = QQMusicQrPackets.string(packet.body, 0)
        if (topic != "management.qrcode_login/$id") throw AccountLoginError("QQ 音乐扫码会话不匹配")
        val props = QQMusicQrPackets.properties(packet.body, offset + if (packet.header and 6 == 0) 0 else 2)
        return when (props.fields["type"]) {
            "scanned" -> { scanned = true; NativeAccountQr.Scan.Scanned }
            "timeout", "canceled" -> NativeAccountQr.Scan.Expired
            "loginFailed" -> throw AccountLoginError("QQ 音乐 App 登录失败，请刷新")
            "cookies" -> {
                val json = JSONObject(packet.body.copyOfRange(props.next, packet.body.size).toString(Charsets.UTF_8))
                val cookies = json.optJSONObject("cookies") ?: throw AccountLoginError("QQ 音乐未返回授权结果")
                val userId = cookies.optJSONObject("qqmusic_uin")?.field("value")?.toLongOrNull()?.takeIf { it > 0 }
                    ?: throw AccountLoginError("QQ 音乐未返回账号标识")
                val token = cookies.optJSONObject("qqmusic_key")?.field("value").orEmpty()
                if (token.isBlank()) throw AccountLoginError("QQ 音乐未返回授权凭证")
                fallbackType = if (cookies.optJSONObject("tmeLoginType")?.field("value") == "1") 1 else 6
                pending = userId to token
                NativeAccountQr.Scan.Consent
            }
            else -> NativeAccountQr.Scan.Waiting
        }
    }
    override fun remainingConsentMillis(): Long = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    override fun authorize(): NativeAccountQr.Scan {
        val (userId, token) = pending ?: return NativeAccountQr.Scan.Expired
        if (SystemClock.elapsedRealtime() >= deadline) return NativeAccountQr.Scan.Expired
        val data = qqLoginRpc("Login", JSONObject().put("musicid", userId)
            .put("qrCodeID", id).put("token", token), 6)
        pending = null
        return qqVerifiedLogin(data, fallbackType)
    }
    override fun close() {
        pending = null
        deadline = 0L
        id = ""
        disconnected = true
        socket?.cancel()
        socket = null
        incoming.clear()
        buffered = ByteArray(0)
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }
}

/** QQ Music account calls are scoped to that user's returned credentials. */
internal object QQAccountData {
    private fun call(credential: String, module: String, method: String, param: JSONObject): JSONObject {
        val values = parseCredential(credential)
        val id = values["uin"] ?: throw IOException("QQ 音乐账号未登录")
        val key = values["musickey"] ?: throw IOException("QQ 音乐凭证缺失")
        val comm = JSONObject().put("ct", 24).put("cv", 0).put("platform", "yqq")
            .put("uin", id).put("qq", id).put("authst", key)
            .put("tmeLoginType", values["music_login_type"]?.toIntOrNull() ?: 2)
        if (method == "GetLoginUserInfo") comm.put("format", "json")
        val payload = JSONObject().put("comm", comm).put("req_0", JSONObject()
            .put("module", module).put("method", method).put("param", param))
        val cookie = packCredential(linkedMapOf("uin" to id, "qqmusic_uin" to id,
            "qm_keyst" to key, "qqmusic_key" to key,
            "tmeLoginType" to (values["music_login_type"] ?: "2")).apply {
            values["wxuin"]?.let { put("wxuin", it) }
            values["wxopenid"]?.let { put("wxopenid", it) }
        })
        val transport = AccountHttp(setOf("qq.com"))
        val response = try {
            transport.call("https://u.y.qq.com/cgi-bin/musicu.fcg", payload = payload,
                headers = mapOf("Cookie" to cookie, "Referer" to "https://y.qq.com/")).json()
        } finally { transport.close() }
        val block = response.optJSONObject("req_0") ?: throw IOException("QQ 音乐账号响应异常")
        if (response.optInt("code", -1) != 0 || block.optInt("code", -1) != 0 ||
            block.optInt("subcode", 0) != 0) throw AccountLoginError(
                 "QQ 音乐账号验证被拒绝（${response.optInt("code", -1)}/${block.optInt("code", -1)}/${block.optInt("subcode", 0)}）")
        return block.optJSONObject("data") ?: throw IOException("QQ 音乐账号数据为空")
    }
    fun profile(credential: String): NeteaseAccountProfile {
        val values = parseCredential(credential)
        val id = values["uin"] ?: throw IOException("QQ 音乐账号未登录")
        // Coda QQMusicAuth.fetchProfile: read the authenticated current user's info.
        // A public homepage, or a nickname in the QR response, is not login proof.
        val data = call(credential, "music.UserInfo.userInfoServer", "GetLoginUserInfo", JSONObject())
        val info = data.optJSONObject("info") ?: throw AccountLoginError("QQ 音乐未返回已授权账号资料，请重新扫码")
        val reportedId = info.field("musicid", "str_musicid", "musicId").removePrefix("o")
        if (reportedId.isNotBlank() && reportedId != id)
            throw AccountLoginError("QQ 音乐授权账号与返回资料不一致，请重新扫码")
        val name = info.field("nick", "nickname", "Name", "name").trim()
            .ifBlank { throw AccountLoginError("QQ 音乐未返回已授权账号昵称，请重新扫码") }
        val membership = runCatching {
            val identity = call(credential, "VipLogin.VipLoginInter", "vip_login_base", JSONObject())
                .optJSONObject("identity") ?: return@runCatching (-1 to "")
            val flags = listOf("HugeVip", "LMFlag", "svip", "vip").mapNotNull { key ->
                identity.field(key).toIntOrNull()?.let { key to it }
            }.toMap()
            when {
                (flags["HugeVip"] ?: 0) > 0 || (flags["svip"] ?: 0) > 0 -> 1 to "超级会员"
                (flags["LMFlag"] ?: 0) > 0 -> 1 to "豪华绿钻"
                (flags["vip"] ?: 0) > 0 -> 1 to "绿钻会员"
                flags.isNotEmpty() -> 0 to "普通账号"
                else -> -1 to ""
            }
        }.getOrDefault(-1 to "")
        val vip = membership.first
        return NeteaseAccountProfile(id, name, MusicApi.artworkUrl(info.field("Logo", "logo", "avatar", "headpic", "headurl", "avatarUrl")), vip, membership.second)
    }
    fun playlists(credential: String): List<MusicCollection> {
        val values = parseCredential(credential)
        val id = values["uin"] ?: throw IOException("QQ 音乐账号未登录")
        val rows = call(credential, "music.musicasset.PlaylistBaseRead", "GetPlaylistByUin",
            JSONObject().put("uin", id)).arrayObjects("v_playlist")
        val collected = mutableListOf<JSONObject>()
        values["encryptUin"]?.takeIf(String::isNotBlank)?.let { encrypted ->
            var offset = 0
            repeat(20) {
                val page = call(credential, "music.musicasset.PlaylistFavRead", "CgiGetPlaylistFavInfo",
                    JSONObject().put("uin", encrypted).put("offset", offset).put("size", 100))
                val items = page.arrayObjects("v_list")
                collected.addAll(items)
                if (page.optInt("hasmore") != 1 || items.isEmpty()) return@let
                offset += items.size
            }
        }
        return (rows + collected).mapNotNull { row ->
            val playlistId = row.field("dissid", "diss_id", "dissId", "tid")
            val title = row.field("dirName", "diss_name", "dissname", "name", "title", "dissName")
            if (playlistId.isBlank() || playlistId == "0" || title.isBlank()) null else
                MusicCollection(playlistId, title, Platform.QQ, CollectionKind.PLAYLIST,
                    MusicApi.artworkUrl(row.field("pic", "picurl", "diss_pic", "logo")),
                    row.field("songNum", "song_cnt", "songnum").takeIf(String::isNotBlank)?.let { "$it 首" }.orEmpty())
        }.distinctBy { it.id }
    }
    fun ranks(credential: String): List<ProviderListeningRank> =
        call(credential, "music.individuation.ListenReportSvr", "GetRank",
            JSONObject().put("type", 2).put("uin", "").put("version", "v2").put("token", ""))
            .arrayObjects("rank").mapNotNull { row ->
                val track = row.optJSONObject("track")?.let(MusicCatalogAdapters::qqTrack) ?: return@mapNotNull null
                val count = row.optInt("listenCnt", -1)
                if (count >= 0) ProviderListeningRank(track, count) else null
            }.distinctBy { it.track.id }.sortedByDescending { it.count }.take(100)
    fun daily(credential: String): List<MusicTrack> =
        call(credential, "music.srfDissInfo.aiDissInfo", "uniform_get_Dissinfo",
            JSONObject().put("dirid", 202).put("optype", 3).put("tag", 1).put("userinfo", 0).put("pic_dpi", 300))
            .arrayObjects("songlist").mapNotNull { row ->
                MusicCatalogAdapters.qqTrack(row.optJSONObject("songInfo") ?: row.optJSONObject("track") ?: row)
            }.distinctBy { it.id }
}
