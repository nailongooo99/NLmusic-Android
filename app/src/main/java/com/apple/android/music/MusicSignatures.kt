package com.apple.android.music

import org.json.JSONObject
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Direct ports of signatures from the supplied LX musicSdk tx/wy/kw/mg adapters. */
internal object MusicSignatures {
    private val random = SecureRandom()
    private val base64 = Base64.getEncoder()
    private fun digest(name: String, data: String) = MessageDigest.getInstance(name)
        .digest(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    fun md5(value: String) = digest("MD5", value)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun encrypt(input: ByteArray, key: ByteArray, mode: String, iv: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance(mode)
        if (iv == null) cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        else cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(input)
    }

    fun txSign(payload: String): String {
        val hash = digest("SHA-1", payload)
        val first = intArrayOf(23, 14, 6, 36, 16, 40, 7, 19).joinToString("") { hash.getOrNull(it)?.toString().orEmpty() }
        val second = intArrayOf(16, 1, 32, 12, 19, 27, 8, 5).joinToString("") { hash.getOrNull(it)?.toString().orEmpty() }
        val xor = intArrayOf(89, 39, 179, 150, 218, 82, 58, 252, 177, 52,
            186, 123, 120, 64, 242, 133, 143, 161, 121, 179)
        val raw = ByteArray(xor.size) { i -> (xor[i] xor hash.substring(i * 2, i * 2 + 2).toInt(16)).toByte() }
        val part = base64.encodeToString(raw).replace(Regex("[/+=]"), "")
        return "zzc$first$part$second".lowercase()
    }

    private const val NETEASE_PUBKEY = "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDgtQn2JZ34ZC28NWYpAUd98iZ37BUrX/aKzmFbt7clFSs6sXqHauqKWqdtLkF2KexO40H1YTX8z2lSgBBOAxLsvaklV8k4cBFK9snQXE9/DDaFt6Rr7iVZMldczhC0JNgTz+SHXT6CBHuX3e9SdB1Ua44oncaTWz7OBGLbCiK45wIDAQAB"
    fun neteaseWeapi(payload: JSONObject): String {
        val iv = "0102030405060708".toByteArray()
        val preset = "0CoJUm6Qyw8W8jud".toByteArray()
        val first = base64.encodeToString(encrypt(payload.toString().toByteArray(), preset, "AES/CBC/PKCS5Padding", iv))
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val secret = String(CharArray(16) { alphabet[random.nextInt(alphabet.length)] })
        val params = base64.encodeToString(encrypt(first.toByteArray(), secret.toByteArray(), "AES/CBC/PKCS5Padding", iv))
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(NETEASE_PUBKEY)))
        val input = ByteArray(128)
        secret.toByteArray().reversedArray().copyInto(input, 128 - secret.length)
        val rsa = Cipher.getInstance("RSA/ECB/NoPadding")
        rsa.init(Cipher.ENCRYPT_MODE, publicKey)
        val encKey = rsa.doFinal(input).joinToString("") { "%02x".format(it) }
        return "params=${enc(params)}&encSecKey=${enc(encKey)}"
    }

    fun neteaseLinuxapi(id: String, count: Int = 1000): String {
        val payload = JSONObject()
            .put("method", "POST")
            .put("url", "https://music.163.com/api/v3/playlist/detail")
            .put("params", JSONObject().put("id", id).put("n", count.coerceIn(1, 1000)).put("s", 8))
        val encrypted = encrypt(payload.toString().toByteArray(), "rFgB&h#%2?^eDg:Q".toByteArray(), "AES/ECB/PKCS5Padding")
        return "eparams=${enc(encrypted.joinToString("") { "%02X".format(it) })}"
    }

    /** myMusic's metadata-only Linux forward search. Uses the existing Linux envelope. */
    fun neteaseLinuxSearch(params: JSONObject): String {
        val payload = JSONObject().put("method", "POST")
            .put("url", "https://music.163.com/api/cloudsearch/pc").put("params", params)
        val bytes = encrypt(payload.toString().toByteArray(), "rFgB&h#%2?^eDg:Q".toByteArray(), "AES/ECB/PKCS5Padding")
        return "eparams=${enc(bytes.joinToString("") { "%02X".format(it) })}"
    }

    fun neteaseEapi(path: String, data: JSONObject): String {
        val value = data.toString()
        val hash = md5("nobody${path}use${value}md5forencrypt")
        val plaintext = "$path-36cd479b6b5-$value-36cd479b6b5-$hash"
        val bytes = encrypt(plaintext.toByteArray(), "e82ckenh8dichen8".toByteArray(), "AES/ECB/PKCS5Padding")
        return "params=${enc(bytes.joinToString("") { "%02X".format(it) })}"
    }

    private val kuwoKey = Base64.getDecoder().decode("cFcnPcf6Kb85RC1y3V6M5A==")
    fun kuwoParam(data: JSONObject): String {
        val stamp = System.currentTimeMillis()
        val encrypted = base64.encodeToString(encrypt(data.toString().toByteArray(), kuwoKey, "AES/ECB/PKCS5Padding"))
        val sign = md5("y67sprxhhpws$encrypted$stamp").uppercase()
        return "data=${enc(encrypted)}&time=$stamp&appId=y67sprxhhpws&sign=$sign"
    }
    fun kuwoDecode(text: String): JSONObject {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(kuwoKey, "AES"))
        val bytes = cipher.doFinal(Base64.getDecoder().decode(java.net.URLDecoder.decode(text, "UTF-8")))
        return JSONObject(bytes.toString(Charsets.UTF_8))
    }

    fun miguSignature(keyword: String, time: String): Pair<String, String> {
        val deviceId = "963B7AA0D21511ED807EE5846EC87D20"
        val signing = "${keyword}6cdc72a439cef99a3418d2a78aa28c73" +
            "yyapp2d16148780a1dcc7408e06336b98cfd50${deviceId}${time}"
        return deviceId to md5(signing)
    }

    /** Port of LX kg/util.js signatureParams (sorted query pairs, two platform-specific keys). */
    fun kugouSignature(params: String, web: Boolean = false, body: String = ""): String {
        val secret = if (web) "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt" else "OIlwieks28dk2k092lksi2UIkp"
        val sorted = params.split('&').sorted().joinToString("")
        return md5("${secret}${sorted}${body}${secret}")
    }

}
