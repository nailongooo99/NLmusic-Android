package com.apple.android.music

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Port of the supplied myMusic KugouProvider account and recognition contracts.
 * Credentials stay scoped to the provider, authenticated profile required before saving. */
internal object KugouAccountAdapter {
    private const val WEB_SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"
    private const val APP_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"
    private const val PUBLIC_KEY = "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDECi0Np2UR87scwrvTr72L6oO01rBbbBPriSDFPxr3Z5syug0O24QyQO8bg27+0+4kBzTBTBOZ/WWU0WryL1JSXRTXLgFVxtzIY41Pe7lPOgsfTCn5kZcvKhYKJesKnnJDNr5/abvTGf+rHG3YRwsCHcQ08/q6ifSioBszvb3QiwIDAQAB"
    private const val APP_ID = "3116"
    private const val APP_VERSION = "11440"
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS).build()

    private fun md5(vararg chunks: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5")
        chunks.forEach { digest.update(it) }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    private fun signed(p: Map<String,String>, data: ByteArray, salt: String): String =
        md5(salt.toByteArray(), p.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" }.toByteArray(),
            data, salt.toByteArray())
    private fun cookie(values: Map<String,String>) = values.entries.joinToString("; ") { "${it.key}=${it.value}" }
    private fun fields(raw: String): MutableMap<String,String> {
        require(raw.length <= 40_000 && raw.none { it.isISOControl() })
        return raw.removePrefix("Cookie:").split(';').mapNotNull {
            val k = it.substringBefore('=').trim(); val v = it.substringAfter('=', "").trim()
            if (k.matches(Regex("[A-Za-z0-9_-]{1,64}")) && v.isNotBlank()) k to v else null
        }.toMap().toMutableMap()
    }
    fun normalize(raw: String): String {
        val f = fields(raw)
        val id = f["userid"] ?: f["userId"] ?: ""
        require(id.toLongOrNull()?.let { it > 0 } == true && !f["token"].isNullOrBlank())
        f["userid"] = id
        return cookie(f.filterKeys { it in setOf("userid","token","dfid","mid","kg_mid","kg_dfid",
            "KUGOU_API_GUID","KUGOU_API_MID","KUGOU_API_MAC","KUGOU_API_DEV","KUGOU_API_DFID") })
    }
    fun device(context: Context): MutableMap<String,String> {
        val prefs = context.getSharedPreferences("kugou_qr_device_v2", Context.MODE_PRIVATE)
        val seed = prefs.getString("seed", null) ?: UUID.randomUUID().toString().also {
            check(prefs.edit().putString("seed", it).commit())
        }
        val guid = UUID.nameUUIDFromBytes(seed.toByteArray()).toString()
        return linkedMapOf("KUGOU_API_GUID" to guid,
            "KUGOU_API_MID" to BigInteger(md5(guid.toByteArray()), 16).toString(),
            "KUGOU_API_MAC" to md5(("mac|"+seed).toByteArray()).take(12).uppercase(),
            "KUGOU_API_DEV" to md5(("dev|"+seed).toByteArray()).take(16).uppercase(),
            "dfid" to md5(("dfid|"+seed).toByteArray()).take(24).uppercase())
    }
    private fun common(f: Map<String,String>) = linkedMapOf(
        "dfid" to (f["dfid"] ?: f["KUGOU_API_DFID"] ?: f["kg_dfid"] ?: "-"),
        "mid" to (f["KUGOU_API_MID"] ?: f["kg_mid"] ?: f["mid"] ?: "-"),
        "uuid" to "-", "appid" to APP_ID, "clientver" to APP_VERSION,
        "clienttime" to (System.currentTimeMillis()/1000L).toString()
    )
    private fun call(path: String, params: Map<String,String>, f: Map<String,String>,
                     body: ByteArray? = null, web: Boolean = false, pcm: Boolean = false,
                     router: String? = null, extraHeaders: Map<String,String> = emptyMap()): JSONObject {
        val endpoint = path.toHttpUrl()
        require(endpoint.isHttps && endpoint.host in setOf("login-user.kugou.com","gateway.kugou.com","mobiles.kugou.com","bsstrackercdngz.kugou.com","kugouvip.kugou.com"))
        val signedParams = params + ("signature" to signed(params, body ?: byteArrayOf(), if (web) WEB_SALT else APP_SALT))
        val url = endpoint.newBuilder().apply { signedParams.forEach { (k,v) -> addQueryParameter(k,v) } }.build()
        val builder = Request.Builder().url(url)
            .header("User-Agent", if (pcm) "KuGou/11490 (Android)" else "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
            .header("Accept", "application/json")
            .header("dfid", params["dfid"] ?: "-").header("mid", params["mid"] ?: "-")
            .header("clienttime", params["clienttime"] ?: "")
            .header("kg-rc", "1").header("kg-thash", "5d816a0")
            .header("kg-rec", "1").header("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
        if (f.isNotEmpty()) builder.header("Cookie", cookie(f))
        if (router != null) builder.header("x-router", router)
        extraHeaders.forEach { (name, value) -> builder.header(name, value) }
        if (body != null) builder.post(body.toRequestBody((if (pcm) "application/octet-stream" else "application/json").toMediaType()))
        return client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("酷狗 HTTP ${response.code}")
            val source = response.body?.source() ?: throw IOException("酷狗返回空响应")
            if (source.request(2L*1024*1024+1)) throw IOException("酷狗响应过大")
            JSONObject(source.readUtf8())
        }
    }
    fun create(f: Map<String,String>): String {
        val root = call("https://login-user.kugou.com/v2/qrcode", common(f) + mapOf(
            "appid" to "1001", "type" to "1", "plat" to "4", "srcappid" to "2919",
            "qrcode_txt" to "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=3116&"), f, web = true)
        return root.optJSONObject("data")?.optString("qrcode").orEmpty().takeIf { it.isNotBlank() && it.length < 2048 }
            ?: throw IOException("酷狗未返回二维码")
    }
    fun poll(f: MutableMap<String,String>, key: String): NativeAccountQr.Scan {
        val response = call("https://login-user.kugou.com/v2/get_userinfo_qrcode",
            common(f) + mapOf("plat" to "4", "srcappid" to "2919", "qrcode" to key), f, web = true)
        val d = response.optJSONObject("data") ?: throw IOException("酷狗扫码响应缺失")
        return when (d.optInt("status",-99)) {
            0,1 -> NativeAccountQr.Scan.Waiting
            2,3 -> NativeAccountQr.Scan.Scanned
            -1,5,6 -> NativeAccountQr.Scan.Expired
            4 -> {
                f["token"] = d.optString("token"); f["userid"] = d.optString("userid")
                val normalized = normalize(cookie(f))
                NativeAccountQr.Scan.Success(normalized, profile(normalized))
            }
            else -> throw IOException("酷狗未返回有效授权状态")
        }
    }
    fun profile(raw: String): NeteaseAccountProfile {
        val normalized = normalize(raw)
        val f = fields(normalized)
        val id = f.getValue("userid")
        val token = f.getValue("token")
        val p = common(f) + mapOf("token" to token,"userid" to id,"plat" to "1")
        val ts = p.getValue("clienttime").toLong()
        val data = JSONObject().put("token",token).put("clienttime",ts).toString()
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(PUBLIC_KEY))) as RSAPublicKey
        val input = BigInteger(1,data.toByteArray())
        require(input < key.modulus) { "酷狗账号凭证格式异常" }
        val encrypted = input.modPow(key.publicExponent,key.modulus).toString(16).padStart(256,'0').uppercase()
        val body = JSONObject().put("visit_time",ts).put("usertype",1).put("p",encrypted)
            .put("userid",id.toLong()).toString().toByteArray()
        val root = call("https://gateway.kugou.com/v3/get_my_info",p,f,body,router="usercenter.kugou.com")
        if (root.optInt("status", 1) == 0 || root.optInt("error_code", 0) != 0)
            throw IOException("酷狗账号验证失败")
        val d = root.optJSONObject("data") ?: throw IOException("酷狗账号资料为空")
        val reported = d.optString("userid", d.optString("user_id"))
        if (reported.isNotBlank() && reported != id) throw IOException("酷狗账号资料不匹配")
        val nickname = sequenceOf("nickname","username","user_name","nick_name").map(d::optString)
            .firstOrNull { it.isNotBlank() } ?: throw IOException("酷狗未返回认证资料")
        val avatar = sequenceOf("pic","user_pic","userpic","avatar").map(d::optString).firstOrNull { it.isNotBlank() }.orEmpty()
        // Profile's vip_type is not the authoritative business-line entitlement.
        val membership = runCatching { KugouMembership.parse(vipDetail(normalized)) }.getOrNull()
        return NeteaseAccountProfile(id, nickname, MusicApi.artworkUrl(avatar),
            membership?.vipType ?: -1, membership?.label ?: "会员状态待核验", membership?.expires ?: 0L)
    }
    /** CurrentMusicX's live VIP/SVIP verification, with this client's verified user session. */
    fun effectExpiry(raw: String, privilege: Int): Long {
        val data = legacyVipDetail(raw)
        val list = data.optJSONArray("busi_vip") ?: org.json.JSONArray()
        val active = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter { it.optInt("is_vip") == 1 }
        val svip = active.any { it.optString("product_type").equals("svip", true) ||
            it.optString("busi_type").equals("svip", true) || it.optInt("vip_type") == 6 } ||
            data.optInt("vip_type", data.optInt("m_type")) == 6
        val vip = data.optInt("is_vip") == 1 || data.optInt("m_is_vip") == 1 || active.isNotEmpty()
        require(vip && (privilege < 2 || svip)) { if (privilege >= 2) "此音效需要有效酷狗 SVIP" else "此音效需要有效酷狗 VIP" }
        val rawExpiry = if (privilege >= 2) data.optString("su_vip_end_time").ifBlank {
            active.firstOrNull { it.optString("product_type").equals("svip", true) ||
                it.optString("busi_type").equals("svip", true) || it.optInt("vip_type") == 6 }
                ?.let { it.optString("vip_end_time", it.optString("end_time")) }.orEmpty()
        } else data.optString("vip_end_time", data.optString("m_end_time"))
        val now = System.currentTimeMillis()
        val expiry = parseEffectExpiry(rawExpiry)
        require(rawExpiry.isBlank() || rawExpiry == "null" || expiry != null) { "酷狗会员有效期格式无法核实" }
        require(expiry == null || expiry > now) { "酷狗会员权益已过期" }
        // Missing/ambiguous expiration must not become an indefinite grant.
        return minOf(expiry ?: (now + 5 * 60_000L), now + 24 * 60 * 60_000L)
    }

    /** Live membership, including separate business lines, using the existing first-party session. */
    fun vipDetail(raw: String): JSONObject {
        val f = fields(normalize(raw))
        // MD3Music concept edition /user/vip/detail maps to the first-party union endpoint.
        val concept = runCatching {
            val root = call("https://kugouvip.kugou.com/v1/get_union_vip",
                effectParams(f) + mapOf("busi_type" to "concept"), f)
            require(root.optInt("status", 1) != 0 && root.optInt("error_code", root.optInt("err_code", 0)) == 0)
            val d = root.optJSONObject("data") ?: throw IOException("概念版会员权益未返回")
            val reported = d.optString("userid", d.optString("kugouid"))
            require(reported.isBlank() || reported == f.getValue("userid"))
            require(d.optJSONArray("busi_vip") != null || d.optJSONArray("busiVip") != null)
            d
        }.getOrNull()
        return concept ?: legacyVipDetail(raw)
    }

    private fun legacyVipDetail(raw: String): JSONObject {
        val f = fields(normalize(raw))
        val id = f.getValue("userid")
        val token = f.getValue("token")
        val params = common(f) + mapOf("clientappid" to APP_ID, "clienttoken" to token,
            "kugouid" to id, "infotype" to "1", "level_flag" to "1", "tone_flag" to "1",
            "tone_packet" to "1", "nameplate_flag" to "1", "fancy_flag" to "1",
            "userid" to id, "token" to token)
        val root = call("https://gateway.kugou.com/vipos/v1/vip_info/detail/query", params, f,
            extraHeaders = mapOf("KG-TID" to "524"))
        require(root.optInt("status", 1) != 0 && root.optInt("error_code", 0) == 0) { "酷狗会员权益校验失败" }
        val data = root.optJSONObject("data") ?: throw IOException("酷狗会员权益未返回")
        val reported = data.optString("userid", data.optString("kugouid"))
        require(reported.isBlank() || reported == id) { "酷狗会员权益身份不匹配" }
        return data
    }

    /** Metadata-only requests from MD3Music's first-party gateway modules. */
    fun songExtras(song: MusicTrack, kind: String, instrument: Int = 1, page: Int = 1): JSONObject {
        val id = song.kugouAudioId
        require(id.isNotBlank())
        val credential = MusicAccountVault.verifiedSession(MusicAccountProvider.KUGOU)
        val f = credential?.let { fields(normalize(it)) } ?: emptyMap()
        val authenticated = if (f.isEmpty()) common(f) else effectParams(f)
        val result = when (kind) {
            "ranking" -> call("https://gateway.kugou.com/grow/v1/song_ranking/play_page/ranking_info",
                authenticated + ("album_audio_id" to id), f)
            "rankingDetail" -> {
                require(f.isNotEmpty()) { "请先登录酷狗账号" }
                call("https://gateway.kugou.com/grow/v1/song_ranking/unlock/v2/ranking_filter",
                    authenticated + mapOf("album_audio_id" to id, "page" to page.coerceIn(1,100).toString(), "pagesize" to "30"), f)
            }
            "sheet" -> call("https://gateway.kugou.com/opern/v1/detail/song_info",
                authenticated + mapOf("mixsongid" to id, "instruments" to instrument.coerceIn(1,4).toString(), "opern_level" to "0"), f)
            "mv" -> call("https://gateway.kugou.com/kmr/v1/audio/mv", authenticated, f,
                JSONObject().put("data", org.json.JSONArray().put(JSONObject().put("album_audio_id", id)))
                    .put("fields", "").toString().toByteArray(), router = "openapi.kugou.com",
                extraHeaders = mapOf("KG-TID" to "38"))
            else -> error("未知资料请求")
        }
        require(result.optInt("status",1) != 0 && result.optInt("err_code",result.optInt("error_code",0)) == 0) { "平台暂未返回资料" }
        return result
    }

    /** MD3Music user/cloud: encrypted account-owned metadata listing. No cloud
     * upload, deletion, download, or sending private file identifiers elsewhere. */
    fun cloudPage(raw: String, page: Int, size: Int = 50): KugouCloudPage {
        val f = fields(normalize(raw))
        require(page in 1..2000 && size in 1..100)
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        val random = java.security.SecureRandom()
        val seed = (1..6).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
        val digest = md5(seed.toByteArray())
        fun cipher(mode: Int) = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
            init(mode, javax.crypto.spec.SecretKeySpec(digest.take(16).toByteArray(), "AES"),
                javax.crypto.spec.IvParameterSpec(digest.drop(16).toByteArray()))
        }
        val envelope = JSONObject().put("aes", seed).put("uid", f.getValue("userid")).put("token", f.getValue("token"))
        val pub = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(PUBLIC_KEY)))
        val rsa = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(javax.crypto.Cipher.ENCRYPT_MODE, pub) }
        val encrypted = rsa.doFinal(envelope.toString().toByteArray()).joinToString("") { "%02X".format(it.toInt() and 255) }
        val timestamp = (System.currentTimeMillis()/1000L).toString()
        val params = mapOf("clienttime" to timestamp, "mid" to common(f).getValue("mid"), "appid" to APP_ID,
            "clientver" to APP_VERSION, "key" to md5((APP_ID + APP_SALT + APP_VERSION + timestamp).toByteArray()), "p" to encrypted)
        val url = "https://mcloudservice.kugou.com/v1/get_list".toHttpUrl().newBuilder().apply {
            params.forEach { (k,v) -> addQueryParameter(k,v) }
        }.build()
        val body = cipher(javax.crypto.Cipher.ENCRYPT_MODE).doFinal(JSONObject().put("page", page)
            .put("pagesize", size).put("getkmr", 1).toString().toByteArray())
        val req = Request.Builder().url(url).header("Cookie", cookie(f)).header("User-Agent", "NLmusic/${BuildConfig.VERSION_NAME}")
            .post(body.toRequestBody("application/octet-stream".toMediaType())).build()
        val root = client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) throw IOException("酷狗云盘请求失败")
            val source = response.body?.source() ?: throw IOException("酷狗云盘响应空")
            if (source.request(2L*1024*1024+1)) throw IOException("酷狗云盘响应过大")
            JSONObject(cipher(javax.crypto.Cipher.DECRYPT_MODE).doFinal(source.readByteArray()).toString(Charsets.UTF_8))
        }
        return parseKugouCloud(root, page, size)
    }

    fun recent(raw: String): List<NeteaseRecentPlay> {
        val f = fields(normalize(raw))
        val body = JSONObject().put("token", f.getValue("token")).put("userid", f.getValue("userid").toLong())
            .put("source_classify", "app").put("to_subdivide_sr", 1)
        val root = call("https://gateway.kugou.com/playhistory/v1/get_songs", effectParams(f), f, body.toString().toByteArray())
        return parseKugouHistory(root)
    }

    fun uploadHistory(raw: String, id: String, seconds: Long) {
        require(id.matches(Regex("[1-9][0-9]{0,18}")))
        val f = fields(normalize(raw))
        val body = JSONObject().put("songs", org.json.JSONArray().put(JSONObject()
            .put("mxid", id.toLong()).put("op", 1).put("ot", seconds).put("pc", 1)))
            .put("token", f.getValue("token")).put("userid", f.getValue("userid").toLong())
        val root = call("https://gateway.kugou.com/playhistory/v1/upload_songs", effectParams(f) + ("plat" to "3"), f,
            body.toString().toByteArray())
        check(root.optInt("status", 1) == 1 && root.optInt("error_code", 0) == 0)
    }

    /** Resolve an officially returned MV identifier, without fabricating web links or
     * bypassing platform access errors. Only a verified KuGou session is sent. */
    fun mvQualities(mv: JSONObject): List<Pair<String, String>> {
        val id = mv.kgField("video_id", "videoid", "mv_id", "mvid", "mvId", "id")
        val hash = mv.kgField("hash", "mvhash", "mv_hash", "videohash", "video_hash")
        val f = MusicAccountVault.verifiedSession(MusicAccountProvider.KUGOU)?.let { fields(normalize(it)) } ?: emptyMap()
        val candidates = mutableListOf<Pair<String, String>>()
        if (id.isNotBlank()) {
            val params = common(f)
            val ts = params.getValue("clienttime")
            val body = JSONObject().put("appid", APP_ID.toInt()).put("clientver", APP_VERSION.toInt())
                .put("clienttime", ts.toLong()).put("mid", params.getValue("mid"))
                .put("dfid", params.getValue("dfid"))
                .put("uuid", md5((params.getValue("dfid") + params.getValue("mid")).toByteArray()))
                .put("token", f["token"].orEmpty())
                .put("key", md5((APP_ID + APP_SALT + APP_VERSION + ts).toByteArray()))
                .put("show_resolution", 1).put("data", org.json.JSONArray().put(JSONObject().put("video_id", id)))
            val response = call("https://gateway.kugou.com/v1/video", params, f,
                body.toString().toByteArray(), router = "kmr.service.kugou.com")
            check(response.optInt("status", 1) == 1 && response.optInt("err_code", response.optInt("error_code", 0)) == 0) { "酷狗未授权视频详情" }
            songExtraRows(response.opt("data")).forEach { detail ->
                songExtraRows(detail.opt("sv") ?: detail.opt("resolution")).forEach { quality ->
                    val h = quality.kgField("hash", "videohash", "filehash")
                    if (h.isNotBlank()) candidates += quality.kgField("quality", "definition", "level", "name", "resolution").ifBlank {
                        quality.kgField("width").let { w -> if (w.isBlank()) "默认清晰度" else "$w × ${quality.kgField("height")}" }
                    } to h
                }
            }
        }
        if (hash.isNotBlank()) candidates += "默认清晰度" to hash
        return candidates.filter { it.second.matches(Regex("[A-Fa-f0-9]{32}")) }.distinctBy { it.second.lowercase() }
    }

    fun mvPlaybackUrl(hash: String): String {
        require(hash.matches(Regex("[A-Fa-f0-9]{32}")))
        val raw = MusicAccountVault.verifiedSession(MusicAccountProvider.KUGOU)
            ?: throw IOException("请登录酷狗账号以验证观看权限")
        val f = fields(normalize(raw))
        val params = effectParams(f)
        val key = md5((hash + "185672dd44712f60bb1736df5a377e82" + APP_ID +
            params.getValue("mid") + f.getValue("userid")).toByteArray())
        val response = call("https://gateway.kugou.com/v2/interface/index", params +
            mapOf("backupdomain" to "1", "cmd" to "123", "ext" to "mp4", "ismp3" to "0",
                "hash" to hash, "pid" to "1", "type" to "1", "key" to key), f, router = "trackermv.kugou.com")
        check(response.optInt("status", 1) == 1 && response.optInt("err_code", response.optInt("error_code", 0)) == 0) { "酷狗未授予 MV 观看权限" }
        val data = response.optJSONObject("data") ?: throw IOException("酷狗未返回观看地址")
        val entry = data.optJSONObject(hash.lowercase()) ?: data.optJSONObject(hash.uppercase()) ?: data.optJSONObject(hash)
            ?: throw IOException("MV 地址与请求不匹配")
        val rawUrl = entry.kgField("downurl", "backupdownurl")
        require(isOfficialMvUrl(rawUrl)) { "酷狗未返回可用的官方 MV 地址" }
        check(MusicAccountVault.verifiedSession(MusicAccountProvider.KUGOU) == raw) { "酷狗账号已变化" }
        return rawUrl
    }

    // Direct official gateway mapping from the authorized reference's youth API modules.
    // Never send NLmusic's account cookie to the reference project's third-party API server.
    fun vipHistory(raw: String): JSONObject {
        val f = effectFields(raw)
        return call("https://gateway.kugou.com/youth/v1/activity/get_month_vip_record",
            effectParams(f) + mapOf("latest_limit" to "100"), f)
    }
    fun claimDailyVip(raw: String, day: String): JSONObject {
        require(day.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")))
        val f = effectFields(raw)
        return call("https://gateway.kugou.com/youth/v1/recharge/receive_vip_listen_song",
            effectParams(f) + mapOf("source_id" to "90139", "receive_day" to day), f,
            JSONObject().put("receive_day", day).toString().toByteArray())
    }
    fun upgradeDailyVip(raw: String): JSONObject {
        val f = effectFields(raw)
        return call("https://gateway.kugou.com/youth/v1/listen_song/upgrade_vip_reward",
            effectParams(f) + mapOf("kugouid" to f.getValue("userid"), "ad_type" to "1"), f,
            byteArrayOf())
    }

    private fun effectFields(raw: String): Map<String,String> = fields(normalize(raw))

    private fun effectParams(f: Map<String,String>) = common(f) +
        mapOf("userid" to f.getValue("userid"), "token" to f.getValue("token"))

    /** Adapt the reference's official catalog to NLmusic's existing account session. */
    fun effectCatalog(raw: String, query: String? = null): JSONObject {
        val f = effectFields(raw)
        val response = if (query == null) call("https://gateway.kugou.com/ocean/v5/sound/vip_sound_list",
            effectParams(f) + mapOf("page" to "1", "pagesize" to "30", "ver" to "2"), f)
        else call("https://mobiles.kugou.com/api/v5/sound/search",
            effectParams(f) + mapOf("keyword" to query.take(60), "sound_ver" to "2",
                "page" to "1", "pagesize" to "20", "api_ver" to "1", "plat" to "0"), f)
        require(response.optInt("status", 1) != 0 && response.optInt("error_code", 0) == 0) { "官方音效目录请求失败" }
        return response
    }

    /** Only the two exact reference-pinned files are resolved. A live, authorized
     * account must be supplied; a rejection is never replaced by a fabricated grant. */
    fun effectAssetUrls(raw: String, filename: String): List<String> {
        val privilege = when (filename) {
            "c3ef2115c4229eb4dc8c6b76b55bd7c5.so" -> 1
            "09b291e3fc3f929df4bef78096f4b5e0.zip" -> 2
            else -> throw IOException("未列入音效资源清单")
        }
        // Recheck before resolving a protected download, including callers outside the UI.
        effectExpiry(raw, privilege)
        val f = effectFields(raw)
        val bucket = "bizcommon"
        val pid = "20335"
        // Static client-protocol field from the supplied CurrentMusicX reference.
        val trackerSign = md5((bucket + filename + pid + "4255a3b7b7fd1e4c2d375bfb6adf27f96b370768").toByteArray())
        val response = call("https://bsstrackercdngz.kugou.com/v1/limit_query_url",
            effectParams(f) + mapOf("bucket" to bucket, "filename" to filename, "sign" to trackerSign,
                "pid" to pid, "serverid" to "65535", "is_hash" to "0", "biz_level" to "1",
                "instant_req" to "1", "s_dep" to "0", "page_id" to "547735225", "try_num" to "0"),
            f)
        require(response.optInt("status", 1) != 0 && response.optInt("error_code", 0) == 0) { "官方组件地址解析失败" }
        val data = response.optJSONObject("data")
        val urls = listOfNotNull(data?.optString("url"), data?.optString("backup_url"), response.optString("url"))
            .filter { it.isNotBlank() && it != "null" }.distinct()
        require(urls.isNotEmpty()) { "平台未返回授权组件下载地址" }
        return urls
    }

    private fun parseEffectExpiry(value: String): Long? {
        val raw = value.trim()
        raw.toLongOrNull()?.let { return if (it <= 0L) null else if (it < 10_000_000_000L) it * 1000L else it }
        for (pattern in listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd")) {
            val result = runCatching { java.text.SimpleDateFormat(pattern, java.util.Locale.ROOT).apply {
                isLenient = false; timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai")
            }.parse(raw)?.time }.getOrNull()
            if (result != null) return result + if (pattern == "yyyy-MM-dd") 86_399_000L else 0L
        }
        return null
    }

    fun match(context: Context, bytes: ByteArray): List<MusicTrack> {
        require(bytes.size in 1..(12*8000*2))
        // Anonymous matching uses a stable local device; no cookie is sent for recognition.
        val p = common(device(context)) + mapOf("fpid" to System.currentTimeMillis().toString(),
            "area_code" to "1", "include_unpublish" to "1", "useid" to "0", "multi_result" to "1")
        val root = call("https://gateway.kugou.com/fingerprint.service/v1/music_trackid_mulit",p,emptyMap(),bytes,pcm=true)
        val rows = root.optJSONArray("data") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            val x = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = sequenceOf("hash_128","hash_320","hash_flac","hash_high").map(x::optString)
                .firstOrNull { it.matches(Regex("[a-fA-F0-9]{32}")) } ?: return@mapNotNull null
            val title=x.optString("songname"); if(title.isBlank()) return@mapNotNull null
            val album=x.optJSONArray("album")?.optJSONObject(0)
            val image=album?.optString("img").orEmpty()
            val cover=if(image.isNotBlank()) "https://imge.kugou.com/stdmusic/240/$image" else x.optString("union_cover").replace("{size}","240")
            val extra=JSONObject().put("hash",id).put("albumId",album?.optString("albumid").orEmpty())
            for(k in listOf("hash_128","hash_320","hash_flac","hash_high")) extra.put(k,x.optString(k))
            val duration=listOf("timelength_128","timelength_320","timelength_flac","timelength_high").map { x.optLong(it) }.firstOrNull { it>0 } ?: 0L
            MusicTrack(id,title,x.optString("singername"),Platform.KUGOU,MusicApi.artworkUrl(cover),duration=duration,extra=extra.toString())
        }
    }
}

internal class KugouNativeQr(private val context: Context) : NativeAccountQr {
    private var device: MutableMap<String,String>? = null
    private var key = ""
    private var deadline = 0L
    override fun create(): Bitmap {
        val fields = KugouAccountAdapter.device(context); device=fields
        key=KugouAccountAdapter.create(fields); deadline=SystemClock.elapsedRealtime()+180_000L
        val url="https://h5.kugou.com/apps/loginQRCode/html/index.html?qrcode="+java.net.URLEncoder.encode(key,"UTF-8")
        val matrix=QRCodeWriter().encode(url,BarcodeFormat.QR_CODE,512,512)
        val pixels=IntArray(512*512) { i -> if(matrix[i%512,i/512]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
        return Bitmap.createBitmap(pixels,512,512,Bitmap.Config.ARGB_8888)
    }
    override fun poll(): NativeAccountQr.Scan {
        if(SystemClock.elapsedRealtime()>=deadline) return NativeAccountQr.Scan.Expired
        return KugouAccountAdapter.poll(checkNotNull(device),key)
    }
    override fun close() { key=""; device?.clear(); device=null }
}
