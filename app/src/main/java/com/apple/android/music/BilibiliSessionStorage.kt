package com.apple.android.music

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Store only official, verified sessions. No credentials enter exported library backups. */
internal class BilibiliSessionStorage(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "bilibili_session_v1.bin"))
    private val alias = "com.apple.android.music.bilibili.v1"
    private fun key(create: Boolean): SecretKey? {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
    fun load(): JSONObject? = runCatching {
        val secret = key(false) ?: return null
        val bytes = file.readFully()
        require(bytes.size in 30..65536 && bytes[0].toInt() == 1)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, bytes.copyOfRange(1, 13)))
        JSONObject(cipher.doFinal(bytes.copyOfRange(13, bytes.size)).toString(Charsets.UTF_8))
    }.getOrNull()
    fun save(cookie: String, profile: NeteaseAccountProfile) {
        val previous = load()
        val accounts = previous?.optJSONObject("accounts") ?: JSONObject().apply {
            val old = previous?.optJSONObject("profile")
            if (old != null) put(old.optString("id"), JSONObject().put("profile", old).put("cookie", previous?.optString("cookie").orEmpty()))
        }
        accounts.put(profile.id, JSONObject().put("profile", profile.json()).put("cookie", cookie))
        write(JSONObject().put("cookie", cookie).put("profile", profile.json()).put("accounts", accounts))
    }
    fun profiles(): List<NeteaseAccountProfile> {
        val all = load() ?: return emptyList()
        val accounts = all.optJSONObject("accounts") ?: return listOfNotNull(all.optJSONObject("profile")?.let { NeteaseAccountProfile.fromJson(it) })
        return accounts.keys().asSequence().mapNotNull { id ->
            accounts.optJSONObject(id)?.optJSONObject("profile")?.let { NeteaseAccountProfile.fromJson(it) }
        }.toList()
    }
    fun account(id: String): JSONObject? = load()?.optJSONObject("accounts")?.optJSONObject(id)
    private fun write(document: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, requireNotNull(key(true)))
        require(cipher.iv.size == 12)
        val plain = document.toString().toByteArray(Charsets.UTF_8)
        require(plain.size < 64000) { "已保存账号过多" }
        val bytes = byteArrayOf(1) + cipher.iv + cipher.doFinal(plain)
        val output = file.startWrite()
        try { output.write(bytes); file.finishWrite(output) }
        catch (e: Exception) { file.failWrite(output); throw e }
    }
    fun clear() {
        file.delete()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
    }
}
