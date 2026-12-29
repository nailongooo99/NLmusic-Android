package com.apple.android.music

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Provider-scoped credentials and data. Never stringify an authentication cookie in UI. */
internal data class NeteaseAccountProfile(
    val id: String, val nickname: String, val avatar: String, val vipType: Int,
    val membership: String = "", val membershipExpiresAt: Long = 0L, val maxQuality: String = "", val qualityMembershipKey: String = ""
) {
    fun json() = JSONObject().put("id", id).put("nickname", nickname)
        .put("avatar", avatar).put("vipType", vipType).put("membership", membership).put("membershipExpiresAt", membershipExpiresAt).put("maxQuality", maxQuality).put("qualityMembershipKey", qualityMembershipKey)
    companion object {
        fun fromJson(value: JSONObject): NeteaseAccountProfile? {
            val id = value.optString("id")
            if (id.isBlank() || id == "null" || id == "0") return null
            return NeteaseAccountProfile(id, value.optString("nickname"),
                value.optString("avatar"), value.optInt("vipType", -1), value.optString("membership"), value.optLong("membershipExpiresAt"), value.optString("maxQuality"), value.optString("qualityMembershipKey"))
        }
    }
}

internal data class NeteaseRecentPlay(val track: MusicTrack, val playedAtMs: Long)
internal data class ProviderListeningRank(val track: MusicTrack, val count: Int)
internal data class NeteaseAccountLibrary(
    val playlists: List<MusicCollection> = emptyList(),
    val history: List<NeteaseRecentPlay> = emptyList(),
    val status: String = "",
    val ranks: List<ProviderListeningRank> = emptyList(),
    val cloudCount: Int? = null
)

/**
 * Isolated, HTTPS-only QR transaction. Protocol endpoints/state codes follow
 * the supplied Coda NeteaseAPI.swift and LoginSheet.swift; encryption uses
 * Nailong's existing LX-derived EAPI implementation. Network methods run on IO.
 */
internal class NeteaseAccountSession(context: Context, existingCookie: String? = null) {
    private val cookieMap = linkedMapOf<String, String>()
    private val deviceId: String = context.applicationContext
        .getSharedPreferences("netease_qr_device_v1", Context.MODE_PRIVATE).let { prefs ->
            prefs.getString("id", null) ?: UUID.randomUUID().toString().replace("-", "").also {
                prefs.edit().putString("id", it).apply()
            }
        }

    init {
        existingCookie.orEmpty().split(';').forEach { pair ->
            val name = pair.substringBefore('=').trim()
            val value = pair.substringAfter('=', "").trim()
            if (name.matches(Regex("[A-Za-z0-9_-]+")) && value.isNotBlank() &&
                !value.contains('\n') && !value.contains('\r')) cookieMap[name] = value
        }
    }

    private val http = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS).build()

    private fun eapi(path: String, payload: JSONObject = JSONObject()): JSONObject {
        require(path.startsWith('/') && !path.contains(".."))
        val fields = linkedMapOf("os" to "pc", "appver" to "3.1.17.204416",
            "deviceId" to deviceId, "versioncode" to "140", "channel" to "netease",
            "requestId" to "${System.currentTimeMillis()}_${(1000..9999).random()}",
            "__csrf" to cookieMap["__csrf"].orEmpty())
        cookieMap["MUSIC_U"]?.let { fields["MUSIC_U"] = it }
        cookieMap["NMTID"]?.let { fields["NMTID"] = it }
        payload.put("header", JSONObject(fields as Map<*, *>)).put("e_r", false)
        val url = ("https://interface.music.163.com/eapi" + path).toHttpUrl()
        val form = MusicSignatures.neteaseEapi("/api" + path, payload)
        val header = (cookieMap + fields).entries.joinToString("; ") { "${it.key}=${it.value}" }
        val request = Request.Builder().url(url)
            .header("Referer", "https://music.163.com/")
            .header("Cookie", header)
            .header("User-Agent", "NailongMusic/3.4")
            .post(form.toRequestBody("application/x-www-form-urlencoded".toMediaType())).build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("网易云请求失败（HTTP ${response.code}）")
            Cookie.parseAll(url, response.headers).forEach { cookie ->
                if (cookie.expiresAt <= System.currentTimeMillis()) cookieMap.remove(cookie.name)
                else if (cookie.value.isNotBlank()) cookieMap[cookie.name] = cookie.value
            }
            val body = response.body ?: throw IOException("平台返回空响应")
            val source = body.source()
            val limit = 2L * 1024 * 1024
            if (source.request(limit + 1)) throw IOException("账号响应超过大小限制")
            JSONObject(source.readUtf8())
        }
    }

    /** CurrentMusicX task/cloud requests use WEB (WEAPI), not desktop EAPI. */
    internal fun featureWeb(path: String, payload: JSONObject = JSONObject()): JSONObject {
        authenticatedCookie()
        require(path.startsWith("/api/") && !path.contains(".."))
        payload.put("csrf_token", cookieMap["__csrf"].orEmpty()).put("e_r", false)
        val url = ("https://music.163.com/weapi/" + path.removePrefix("/api/")).toHttpUrl()
        val request = Request.Builder().url(url)
            .header("Referer", "https://music.163.com/")
            .header("Origin", "https://music.163.com")
            .header("Accept", "application/json")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36")
            .header("Cookie", (cookieMap + mapOf("os" to "pc", "appver" to "3.1.17.204416", "deviceId" to deviceId)).entries.joinToString("; ") { "${it.key}=${it.value}" })
            .post(MusicSignatures.neteaseWeapi(payload).toRequestBody("application/x-www-form-urlencoded".toMediaType())).build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("网易云请求失败（HTTP ${response.code}）")
            val source = response.body?.source() ?: throw IOException("平台返回空响应")
            if (source.request(2L * 1024 * 1024 + 1)) throw IOException("平台响应超过大小限制")
            JSONObject(source.readUtf8())
        }
    }

    /** CurrentMusicX native dynamic-cover route, optional for a verified user session. */
    internal fun dynamicCover(songId: String): String? {
        require(songId.matches(Regex("[1-9][0-9]{0,19}")))
        authenticatedCookie()
        val raw = eapi("/songplay/dynamic-cover", JSONObject().put("songId", songId))
        val url = raw.optJSONObject("data")?.optString("videoPlayUrl").orEmpty()
        val host = runCatching { android.net.Uri.parse(url).host.orEmpty().lowercase() }.getOrDefault("")
        return url.takeIf { SafeNet.validHttps(it) &&
            listOf("126.net", "163.com", "127.net").any { domain -> host == domain || host.endsWith(".$domain") } }
    }

    fun qrKey(): String {
        val response = eapi("/login/qrcode/unikey", JSONObject().put("type", 3))
        return response.optString("unikey").takeIf { it.isNotBlank() && it != "null" }
            ?: throw IOException("网易云未返回二维码，请稍后重试")
    }

    fun qrBitmap(key: String): Bitmap {
        val uri = Uri.parse("https://music.163.com/login").buildUpon()
            .appendQueryParameter("codekey", key).build().toString()
        val size = 320
        val matrix = QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { index ->
            if (matrix[index % size, index / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    fun poll(key: String): Int = eapi("/login/qrcode/client/login",
        JSONObject().put("key", key).put("type", 3)).optInt("code", -1)

    fun authenticatedCookie(): String {
        if (cookieMap["MUSIC_U"].isNullOrBlank()) throw IOException("扫码完成但未取得有效账号会话")
        // Keep only provider authentication cookies, not the transient QR token.
        val allowed = setOf("MUSIC_U", "MUSIC_R_U", "__csrf", "NMTID", "MUSIC_A")
        return cookieMap.filterKeys { it in allowed }.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun profile(): NeteaseAccountProfile {
        authenticatedCookie()
        val result = eapi("/nuser/account/get")
        val profile = result.optJSONObject("profile")
            ?: throw IOException("未能验证网易云账号，请重新扫码")
        val id = profile.optString("userId")
        if (result.optInt("code") != 200 || id.isBlank() || id == "0" || id == "null")
            throw IOException("网易云账号尚未通过验证")
        val membership = runCatching {
            val uid = id.toLong()
            val response = eapi("/music-vip-membership/client/vip/info", JSONObject().put("userId", uid))
            val data = requireNotNull(response.optJSONObject("data"))
            require(response.optInt("code") == 200 && data.optLong("userId") == uid)
            fun active(name: String, code: Long) = data.optJSONObject(name)?.takeIf {
                it.optLong("vipCode") == code && it.optLong("expireTime") > System.currentTimeMillis()
            }
            val plus = active("redplus", 300)
            val black = active("associator", 100)
            val product = plus ?: black
            val label = if (plus != null) "黑胶 SVIP" else if (black != null) "黑胶 VIP" else "普通账号"
            val level = if (product != null) data.optInt("redVipLevel", product.optInt("vipLevel")) else 0
            (label + if (level in 1..99) " · Lv.$level" else "") to (product?.optLong("expireTime") ?: 0L)
        }.getOrDefault("" to 0L)
        return NeteaseAccountProfile(id, profile.optString("nickname"),
            profile.optString("avatarUrl"), profile.optInt("vipType", -1), membership.first, membership.second)
    }

    fun smartEffectKey(songId: String): String {
        authenticatedCookie()
        require(songId.matches(Regex("[0-9]{1,20}")))
        val response = eapi("/usertool/smart/sound/get", JSONObject().put("songId", songId))
        require(response.optInt("code") == 200) { "网易云智能音效分类请求失败" }
        val key = response.optJSONObject("data")?.optString("soundKey").orEmpty().trim()
        require(key.matches(Regex("[0-9]{1,8}"))) { "平台未返回有效音效分类" }
        return key
    }

    fun smartEffectExpiry(): Long {
        val uid = profile().id.toLongOrNull()?.takeIf { it > 0 } ?: throw IOException("网易云账号无效")
        val response = eapi("/music-vip-membership/client/vip/info", JSONObject().put("userId", uid))
        val data = response.optJSONObject("data") ?: throw IOException("网易云会员权益未返回")
        require(response.optInt("code") == 200 && data.optLong("userId") == uid) { "网易云会员权益身份不匹配" }
        val associator = data.optJSONObject("associator") ?: throw IOException("网易云会员权益不足")
        val expires = associator.optLong("expireTime")
        require(associator.optLong("vipCode") == 100L && expires > System.currentTimeMillis()) { "智能音效需要有效网易云会员权益" }
        return expires
    }

    fun playlists(profile: NeteaseAccountProfile): List<MusicCollection> {
        val result = mutableListOf<MusicCollection>()
        var offset = 0
        repeat(20) {
            val response = eapi("/user/playlist", JSONObject().put("uid", profile.id)
                .put("limit", 100).put("offset", offset).put("includeVideo", true))
            if (response.optInt("code") != 200) throw IOException("网易云歌单同步失败")
            val list = response.optJSONArray("playlist") ?: throw IOException("网易云歌单格式异常")
            val previous = result.size
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                val id = item.optString("id")
                val name = item.optString("name")
                if (id.isNotBlank() && name.isNotBlank() && result.none { it.id == id })
                    result.add(MusicCollection(id, name, Platform.NETEASE, CollectionKind.PLAYLIST,
                        item.optString("coverImgUrl"), "${item.optInt("trackCount")} 首 · 网易云音乐"))
            }
            offset += list.length()
            if (!response.optBoolean("more") || list.length() == 0) return result
            if (result.size == previous) throw IOException("平台重复返回歌单，未完成同步")
        }
        throw IOException("歌单页数超过同步上限")
    }

    fun recent(): List<NeteaseRecentPlay> {
        val response = eapi("/play-record/song/list", JSONObject().put("limit", 100))
        if (response.optInt("code") != 200) throw IOException("网易云收听记录同步失败")
        val list = response.optJSONObject("data")?.optJSONArray("list")
            ?: throw IOException("网易云收听记录格式异常")
        return (0 until list.length()).mapNotNull { index ->
            val item = list.optJSONObject(index) ?: return@mapNotNull null
            val song = item.optJSONObject("data")?.let(MusicCatalogAdapters::wyTrack)
                ?: return@mapNotNull null
            val raw = item.optLong("playTime")
            val ms = if (raw in 1..10_000_000_000L) raw * 1000L else raw
            if (ms <= 0L) null else NeteaseRecentPlay(song, ms)
        }.distinctBy { "${it.track.id}:${it.playedAtMs}" }.sortedByDescending { it.playedAtMs }
    }
}
