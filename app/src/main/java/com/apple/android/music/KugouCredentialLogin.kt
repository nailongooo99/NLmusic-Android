package com.apple.android.music

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** CurrentMusicX mobile/password authentication. Only direct HTTPS provider requests. */
internal object KugouCredentialLogin {
    data class Option(val id: Long, val name: String)
    sealed interface Result {
        data class Success(val login: NativeAccountQr.Scan.Success) : Result
        data class Choose(val accounts: List<Option>) : Result
    }
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS).build()
    private fun call(path: String, device: Map<String,String>, ts: Long, body: JSONObject): JSONObject {
        require(path in setOf("v8/send_mobile_code", "v7/login_by_verifycode", "v9/login_by_pwd"))
        val mid = device["KUGOU_API_MID"].orEmpty()
        val params = linkedMapOf("appid" to KugouLoginCrypto.APP_ID, "clientver" to KugouLoginCrypto.VERSION,
            "clienttime" to ts.toString(), "mid" to mid, "uuid" to mid, "dfid" to (device["dfid"] ?: "-"))
        val payload = body.toString()
        params["signature"] = KugouLoginCrypto.signature(params, payload)
        val url = ("https://gateway.kugou.com/" + path).toHttpUrl().newBuilder().apply {
            params.forEach { (k,v) -> addQueryParameter(k,v) }
        }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json")
            .header("User-Agent", "Android15-AndroidPhone-20929-18-0-NetMusic-wifi")
            .header("KG-RC", "1").header("KG-THash", "13a3164")
            .header("x-router", "login.user.kugou.com").header("SUPPORT-CALM", "1")
            .post(payload.toRequestBody("application/json".toMediaType())).build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("酷狗请求失败（HTTP ${response.code}）")
            val source = response.body?.source() ?: throw IOException("酷狗响应为空")
            if (source.request(2L*1024*1024+1)) throw IOException("酷狗响应过大")
            JSONObject(source.readUtf8())
        }
    }
    private fun mask(phone: String) = if (phone.length == 11)
        phone.take(3) + "*****" + phone.takeLast(3) else phone
    private fun envelope(time: Long, key: String) =
        KugouLoginCrypto.rsaEnvelope(JSONObject().put("clienttime_ms",time).put("key",key).toString())
    private fun checkResponse(root: JSONObject) {
        val codes = listOf("error_code", "err_code", "errcode").mapNotNull {
            root.optString(it).toIntOrNull()
        }
        val code = codes.firstOrNull { it == 20028 } ?: codes.firstOrNull { it != 0 } ?: -1
        if (code == 20028) throw AccountLoginError("酷狗要求安全验证（20028），请在官方 App 完成验证，或改用扫码登录")
        if (root.optInt("status") != 1 || codes.any { it != 0 }) {
            throw AccountLoginError("酷狗拒绝请求（$code），请核对账号、验证码或密码")
        }
    }
    fun send(context: Context, phone: String) {
        require(phone.matches(Regex("[0-9]{11}")))
        val device = KugouAccountAdapter.device(context)
        val ts = System.currentTimeMillis()/1000L
        val key = KugouLoginCrypto.newAesKey()
        val body = JSONObject().put("plat","1").put("businessid",5).put("clienttime_ms",ts)
            .put("pk",envelope(ts,key)).put("mobile",mask(phone))
            .put("params",KugouLoginCrypto.encrypt(JSONObject().put("mobile",phone).toString(),key))
        checkResponse(call("v8/send_mobile_code",device,ts,body))
    }
    fun login(context: Context, account: String, secret: String, password: Boolean, selectedId: Long? = null): Result {
        require(account.isNotBlank() && account.length <= 128 && account.none { it.isISOControl() })
        require(secret.isNotBlank() && secret.length <= 256)
        if (!password) require(account.matches(Regex("[0-9]{11}")) && secret.matches(Regex("[0-9]{4,8}")))
        val device = KugouAccountAdapter.device(context)
        val now = System.currentTimeMillis()
        val key = KugouLoginCrypto.newAesKey()
        val body = JSONObject().put("t1",0).put("t2",0).put("clienttime_ms",now)
            .put("dfid",device["dfid"] ?: "-").put("plat",1).put("pk",envelope(now,key))
            .put("support_multi",1).put("key",KugouLoginCrypto.loginKey(now)).put("need_toneinfo",1)
        val inner = JSONObject()
        val path = if (password) {
            val mobile = account.matches(Regex("1[0-9]{10}"))
            inner.put("clienttime_ms",now).put("pwd",secret)
            if (mobile) inner.put("username",account)
            body.put("username",if (mobile) mask(account) else account).put("support_third","3").put("support_verify",1)
            "v9/login_by_pwd"
        } else {
            inner.put("mobile",account).put("code",secret)
            body.put("mobile",mask(account))
            selectedId?.takeIf { it > 0 }?.let { body.put("userid",it.toString()) }
            "v7/login_by_verifycode"
        }
        body.put("params",KugouLoginCrypto.encrypt(inner.toString(),key))
        val root = call(path,device,now/1000L,body)
        checkResponse(root)
        val data = root.optJSONObject("data") ?: runCatching { JSONObject(root.optString("data")) }.getOrNull()
            ?: throw AccountLoginError("酷狗登录响应格式异常")
        val uid = data.optLong("userid")
        val encrypted = data.optString("secu_params")
        val token = if (encrypted.isNotBlank()) JSONObject(KugouLoginCrypto.decrypt(encrypted,key)).optString("token")
            else data.optString("token")
        if (uid > 0 && token.isNotBlank() && token.none { it == ';' || it.isISOControl() }) {
            val credential = KugouAccountAdapter.normalize((device + mapOf("userid" to uid.toString(), "token" to token))
                .entries.joinToString("; ") { "${it.key}=${it.value}" })
            return Result.Success(NativeAccountQr.Scan.Success(credential,KugouAccountAdapter.profile(credential)))
        }
        val choices = data.optJSONArray("t_list")
        val options = buildList {
            for (i in 0 until minOf(choices?.length() ?: 0,50)) {
                val entry = choices?.optJSONObject(i) ?: continue
                val id = entry.optLong("userid")
                if (id > 0) add(Option(id,entry.optString("nickname").ifBlank { "酷狗账号 $id" }.take(80)))
            }
        }
        if (!password && options.isNotEmpty()) return Result.Choose(options)
        throw AccountLoginError("酷狗未签发可验证的账号凭证，请使用扫码登录")
    }
}
