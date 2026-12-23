package com.apple.android.music

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * CurrentMusicX ServerAudioSources / AuthRepository / ListeningStatus protocol.
 * Only a user's authorized Current account is used, with no provider cookies,
 * third-party credential forwarding or automatic authentication across mirrors.
 */
internal object CurrentMusicAccess {
    val servers = listOf("https://music.20110208.xyz/cm/", "https://cm.bileizhen.top/cm/",
        "https://currentmusic.geekertao.com/cm/", "https://music.ctcehs.com/cm/")
    private const val alias = "nlmusic.current.session.v1"
    private val lock = Mutex()
    private val reportLock = Mutex()
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private class Session(val server: String, val token: String, val label: String)
    data class View(val server: String = servers.first(), val label: String = "", val report: Boolean = false,
        val kugou: Boolean = true, val ready: Boolean = false)
    private val mutableView = MutableStateFlow(View())
    val view: StateFlow<View> = mutableView
    @Volatile private var session: Session? = null
    @Volatile private var loaded = false
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("nlmusic_current_access_v1", Context.MODE_PRIVATE)
    private fun key(create: Boolean): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create && !ks.containsAlias(alias)) { "Current 账号密钥不可用" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun pack(value: Session): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val raw = JSONObject().put("server", value.server).put("token", value.token).put("label", value.label)
        return Base64.encodeToString(cipher.iv + cipher.doFinal(raw.toString().toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }
    private fun unpack(value: String): Session {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        require(bytes.size in 29..40000)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        val json = JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
        return Session(json.getString("server"), json.getString("token"), json.optString("label")).also {
            require(it.server in servers && validToken(it.token))
        }
    }
    private fun validToken(value: String) = value.length in 1..8192 && value.all { it.code in 33..126 }

    suspend fun initialize(context: Context) = lock.withLock {
        if (loaded) return@withLock
        withContext(Dispatchers.IO) {
            val store = prefs(context)
            val restored = store.getString("session", null)?.let { runCatching { unpack(it) }.getOrNull() }
            session = restored
            mutableView.value = View(restored?.server ?: servers.first(), restored?.label.orEmpty(),
                restored != null && store.getBoolean("report", false), store.getBoolean("kugou", true), true)
            loaded = true
        }
    }

    private suspend fun request(server: String, path: String, method: String = "GET", token: String? = null,
        body: JSONObject? = null): JSONObject = runInterruptible(Dispatchers.IO) {
        require(server in servers && path.isNotBlank() && !path.startsWith("/") && ".." !in path)
        require(token == null || validToken(token))
        val url = server + path
        require(SafeNet.validHttps(url))
        val req = Request.Builder().url(url).header("Accept", "application/json")
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .method(method, if (method == "GET") null else (body?.toString() ?: "{}").toRequestBody(jsonType)).build()
        http.newCall(req).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Current 服务 HTTP ${response.code}")
            val source = response.body?.source() ?: return@use JSONObject()
            if (source.request(65_537)) throw IOException("Current 服务响应过大")
            val raw = source.readUtf8()
            if (raw.isBlank()) JSONObject() else JSONObject(raw)
        }
    }

    class Challenge internal constructor(internal val server: String, internal val token: String,
        val question: String?, internal val deadline: Long)
    suspend fun login(context: Context, server: String, username: String, password: String): Challenge? {
        initialize(context)
        require(username.isNotBlank() && username.length <= 200 && password.isNotBlank() && password.length <= 1024)
        val response = request(server, "auth/login", "POST", body = JSONObject()
            .put("username", username.trim()).put("password", password).put("device", "NLmusic Android").put("platform", "app"))
        if (response.optBoolean("requires2FA") || response.optBoolean("requiresSecurityQuestion")) {
            val token = response.optString("challengeToken")
            require(token.length in 1..8192)
            return Challenge(server, token, response.optString("securityQuestion").takeIf { response.optBoolean("requiresSecurityQuestion") },
                SystemClock.elapsedRealtime() + response.optLong("expiresIn", 300).coerceIn(1,300) * 1000)
        }
        accept(context, server, response)
        return null
    }
    suspend fun verify(context: Context, challenge: Challenge, code: String) {
        require(SystemClock.elapsedRealtime() < challenge.deadline && code.isNotBlank() && code.length <= 128)
        val question = challenge.question != null
        val response = request(challenge.server, if (question) "auth/security-question/login" else "auth/2fa/login",
            "POST", body = JSONObject().put("challengeToken", challenge.token)
                .put(if (question) "answer" else "code", code.trim()))
        accept(context, challenge.server, response)
    }
    private suspend fun accept(context: Context, server: String, response: JSONObject) = lock.withLock {
        val user = response.getJSONObject("user")
        require(user.optLong("id") > 0)
        val fresh = Session(server, response.getString("token"), user.optString("nickname").ifBlank { "已登录" }.take(80))
        require(validToken(fresh.token))
        // Never share activity automatically with another account after login.
        clearOld()
        withContext(Dispatchers.IO) {
            check(prefs(context).edit().putString("session", pack(fresh)).putBoolean("report", false).commit())
        }
        session = fresh
        mutableView.value = View(server, fresh.label, false, mutableView.value.kugou, true)
    }

    suspend fun logout(context: Context) = lock.withLock {
        clearOld()
        withContext(Dispatchers.IO) { check(prefs(context).edit().remove("session").putBoolean("report", false).commit()) }
        session = null
        mutableView.value = View(kugou = mutableView.value.kugou, ready = true)
    }
    suspend fun setReporting(context: Context, enabled: Boolean) = lock.withLock {
        check(!enabled || session != null)
        if (!enabled) clearOld()
        withContext(Dispatchers.IO) { check(prefs(context).edit().putBoolean("report", enabled).commit()) }
        mutableView.value = mutableView.value.copy(report = enabled)
    }
    suspend fun setKugou(context: Context, enabled: Boolean) = lock.withLock {
        withContext(Dispatchers.IO) { check(prefs(context).edit().putBoolean("kugou", enabled).commit()) }
        mutableView.value = mutableView.value.copy(kugou = enabled)
    }

    // The server's advertised catalog (version 1) is authoritative. Never guess a source ID.
    private data class Source(val id: String, val name: String)
    private data class Catalog(val owner: Session, val at: Long, val sources: List<Source>)
    private val catalogLock = Mutex()
    private var catalog: Catalog? = null
    private suspend fun sources(owner: Session): List<Source> = catalogLock.withLock {
        val now = SystemClock.elapsedRealtime()
        val cached = catalog
        if (cached != null && cached.owner === owner && now - cached.at < 300_000) return@withLock cached.sources
        val root = request(owner.server, "audio-sources", token = owner.token)
        check(root.optInt("version") == 1) { "Current 音源协议不受支持" }
        val rows = root.getJSONArray("sources")
        val found = (0 until rows.length().coerceAtMost(100)).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            val id = row.optString("id")
            val platforms = row.optJSONArray("platforms") ?: return@mapNotNull null
            val supported = (0 until platforms.length()).any { platforms.optString(it).equals("kugou", true) }
            if (!supported || !id.matches(Regex("[a-z][a-z0-9-]{0,63}"))) null else Source(id, row.optString("name").take(80))
        }.distinctBy { it.id }
        check(session === owner)
        catalog = Catalog(owner, now, found)
        found
    }

    suspend fun resolveKugou(context: Context, song: MusicTrack, quality: String): MusicTrack? {
        initialize(context)
        val owner = session ?: return null
        if (!mutableView.value.kugou || song.platform != Platform.KUGOU) return null
        val ids = NativeProviderAdapter.ids(song)
        val cleanId = CurrentProtocol.kugouId(ids.hash, ids.albumAudioId, song.id) ?: return null
        val level = CurrentProtocol.kugouLevel(quality)
        for (source in sources(owner).take(4)) {
            if (session !== owner || !mutableView.value.kugou) return null
            try {
                val raw = request(owner.server, "audio-sources/${source.id}/resolve?platform=kugou&id=$cleanId&level=$level", token = owner.token)
                if (session !== owner || !mutableView.value.kugou) return null
                val url = raw.optString("url")
                if (!SafeNet.validAudio(url)) continue
                val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
                val actual = when (raw.optString("level").ifBlank { raw.optString("quality") }.lowercase()) {
                    "standard" -> "128k"; "exhigh" -> "320k"; "lossless" -> "flac"; else -> ""
                }
                val actualDuration = raw.optLong("durationMs", raw.optLong("time"))
                val preview = raw.has("freeTrialInfo") && !raw.isNull("freeTrialInfo") ||
                    (song.duration > 0 && actualDuration > 0 && actualDuration + 3000L < song.duration)
                extra.put("nlmusicSource", "Current · ${source.name.ifBlank { source.id }}")
                    .put("nlmusicPreview", preview).put("nlmusicActualQuality", actual)
                return song.copy(playableUri = url, extra = extra.toString())
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* keep existing authorized source fallbacks */ }
        }
        return null
    }

    // A single serial status publisher with lease renewal. No history backlog,
    // local file path, cookies or signed playback URLs leaves the device.
    private var publishedOwner: Session? = null
    private var publishedIdentity = ""
    private var nextUpdate = 0L
    private suspend fun clearOld() = reportLock.withLock {
        val former = publishedOwner ?: session?.takeIf { mutableView.value.report }
        if (former != null) {
            try { request(former.server, "plays/listening", "DELETE", former.token) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* server lease expires even when offline */ }
        }
        publishedOwner = null
        publishedIdentity = ""
        nextUpdate = 0
        mutableView.value = mutableView.value.copy(report = false)
    }
    suspend fun syncListening(context: Context, song: MusicTrack?, playing: Boolean, duration: Long) {
        initialize(context)
        reportLock.withLock {
            val owner = session
            if (owner == null || !mutableView.value.report) return@withLock
            val now = SystemClock.elapsedRealtime()
            val local = song?.playableUri?.let { it.startsWith("content://") || it.startsWith("file://") } == true
            val identity = if (playing && song != null) if (local) "local" else song.libraryKey else ""
            if (publishedOwner === owner && identity == publishedIdentity && now < nextUpdate) return@withLock
            if (identity.isEmpty() && publishedOwner == null) return@withLock
            // Record the desired state only after success; throttle failures separately.
            if (now < nextUpdate && publishedIdentity == "retry:$identity") return@withLock
            try {
                if (identity.isEmpty()) {
                    request(owner.server, "plays/listening", "DELETE", owner.token)
                    publishedOwner = null
                    publishedIdentity = ""
                    nextUpdate = 0
                } else {
                    val track = checkNotNull(song)
                    val body = JSONObject().put("platform", if (local) "local" else CurrentProtocol.platform(track.platform.key))
                        .put("client", "x")
                    if (!local) body.put("trackId", track.id.take(128)).put("name", track.title.take(160))
                        .put("artists", track.artist.take(160)).put("album", track.albumName.take(160))
                        .put("duration", (duration.takeIf { it > 0 } ?: track.duration).coerceIn(0L, 86_400_000L))
                    val result = request(owner.server, "plays/listening", "PUT", owner.token, body)
                    publishedOwner = owner
                    publishedIdentity = identity
                    nextUpdate = now + result.optLong("expiresIn", 300).coerceIn(30, 900) * 500
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                // Remember the possibly-created lease so a pause still attempts DELETE.
                if (identity.isNotEmpty()) publishedOwner = owner
                publishedIdentity = "retry:$identity"
                nextUpdate = now + 30_000L
            }
        }
    }
}
