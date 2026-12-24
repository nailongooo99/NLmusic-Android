package com.apple.android.music

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * myMusic's provider-specific start/end reports, driven by the active Media3 player.
 * One ordered bounded worker; no replay of failed business writes. Never use the
 * queue origin's ID after a cross-provider fallback. Consent and verified account
 * are checked again on the network worker to avoid queued reports after sign-out.
 */
internal class PlatformPlaybackReporter(private val context: Context) {
    private class Reading(val provider: MusicAccountProvider, val cookie: String,
        val accountRevision: Long, val consentRevision: Long, val id: String, val track: String, val startedAt: Long,
        var duration: Long, var last: Long, var running: Boolean = true, var heard: Long = 0,
        var started: Boolean = false, var historySent: Boolean = false)
    private class Delivery(val context: Context, val reading: Reading, val action: String,
        val heard: Long, val duration: Long)
    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("nlmusic_play_reports_v1", Context.MODE_PRIVATE)
        fun enabled(context: Context, provider: MusicAccountProvider) = prefs(context).getBoolean(provider.id, true)
        fun setEnabled(context: Context, provider: MusicAccountProvider, enabled: Boolean) {
            val p = prefs(context)
            p.edit().putBoolean(provider.id, enabled)
                .putLong("revision:${provider.id}", p.getLong("revision:${provider.id}", 0L) + 1).apply()
        }
        private val queue = Channel<Delivery>(64)
        private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(12, TimeUnit.SECONDS).build()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private fun valid(context: Context, s: Reading): Boolean =
            enabled(context, s.provider) && prefs(context).getLong("revision:${s.provider.id}", 0L) == s.consentRevision &&
                MusicAccountVault.sessionRevision == s.accountRevision &&
                MusicAccountVault.verifiedSession(s.provider) == s.cookie
        private fun cookieFields(cookie: String) = cookie.split(';').mapNotNull {
            val key = it.substringBefore('=').trim()
            val value = it.substringAfter('=', "").trim()
            if (key.isNotBlank() && value.isNotBlank()) key to value else null
        }.toMap()
        private fun device(context: Context): String {
            val p = prefs(context)
            return p.getString("device", null) ?: UUID.randomUUID().toString().replace("-", "").also {
                p.edit().putString("device", it).commit()
            }
        }
        init {
            scope.launch {
                for (event in queue) {
                    if (!valid(event.context, event.reading)) continue
                    try { deliver(event) }
                    catch (_: Exception) { android.util.Log.d("NLmusicReport", "播放上报暂不可用") }
                }
            }
        }
        private fun deliver(event: Delivery) {
            val s = event.reading
            val jar = cookieFields(s.cookie)
            val guid = device(event.context)
            if (s.provider == MusicAccountProvider.KUGOU) {
                if (event.action == "history" && valid(event.context, s))
                    KugouAccountAdapter.uploadHistory(s.cookie, s.id, s.startedAt)
                return
            }
            val req = when (s.provider) {
                MusicAccountProvider.NETEASE -> {
                    val musicU = jar["MUSIC_U"] ?: return
                    val header = JSONObject().put("MUSIC_U", musicU)
                        .put("deviceId", jar["deviceId"] ?: guid).put("os", "osx")
                        .put("osver", "10.15.7").put("appver", "3.1.10.5100")
                        .put("versioncode", "140").put("channel", "netease")
                        .put("__csrf", jar["__csrf"].orEmpty())
                        .put("requestId", System.currentTimeMillis().toString())
                    val fields = JSONObject().put("id", s.id).put("type", "song")
                        .put("mainsite", "1").put("mainsiteWeb", "1").put("content", "id=")
                    if (event.action != "startplay") fields.put("time", event.heard / 1000)
                        .put("end", if (event.action == "finished") "playend" else "interrupt")
                        .put("download", 0).put("sourceId", "").put("wifi", 0).put("source", "list")
                    val body = JSONObject().put("logs", JSONArray().put(JSONObject()
                        .put("action", if (event.action == "startplay") "startplay" else "play")
                        .put("json", fields)).toString()).put("header", header).put("e_r", false)
                    val cookie = header.keys().asSequence().joinToString("; ") { key ->
                        "$key=" + java.net.URLEncoder.encode(header.optString(key), "UTF-8")
                    }
                    Request.Builder().url("https://clientlog.music.163.com/eapi/feedback/weblog")
                        .header("Referer", "https://music.163.com/")
                        .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36")
                        .header("Cookie", cookie)
                        .post(MusicSignatures.neteaseEapi("/api/feedback/weblog", body)
                            .toRequestBody("application/x-www-form-urlencoded".toMediaType())).build()
                }
                MusicAccountProvider.QQ -> {
                    val uin = sequenceOf("uin", "p_uin", "wxuin").mapNotNull { jar[it] }
                        .map { it.trimStart('o') }.firstOrNull { it.matches(Regex("[0-9]{1,13}")) } ?: return
                    val builder = if (event.action == "startplay") {
                        val body = JSONObject().put("common", JSONObject().put("_appid", "qqmusic")
                            .put("_uid", uin).put("_platform", 11).put("_account_source", "0")
                            .put("_os", "pc").put("_app", "pc").put("_opertime", s.startedAt))
                            .put("items", JSONArray().put(JSONObject().put("cmd", "25").put("int1", 3)
                                .put("int2", s.id.toLong()).put("int3", 0).put("str2", "PC")
                                .put("str3", "other").put("str6", "${System.currentTimeMillis()}${(100000000..999999999).random()}")))
                        Request.Builder().url("https://stat6.y.qq.com/sdk/fcgi-bin/sdk.fcg")
                            .post(body.toString().toRequestBody("application/json".toMediaType()))
                    } else {
                        val url = "https://stat6.y.qq.com/pc/fcgi-bin/cgi_music_webreport.fcg".toHttpUrl().newBuilder()
                        mapOf("Count" to "1", "Fqq" to uin, "Fguid" to guid, "Ffromtag1" to "10050",
                            "Ffromtag2" to s.id, "Fsong_id" to s.id, "Fplay_time" to (event.heard / 1000).toString(),
                            "Fstart_time" to s.startedAt.toString(), "Ftype" to "3", "Fversion" to "1", "Fid1" to "0")
                            .forEach { (k, v) -> url.addQueryParameter(k, v) }
                        Request.Builder().url(url.build())
                    }
                    builder.header("User-Agent", "NLmusic/${BuildConfig.VERSION_NAME}").build()
                }
                else -> return
            }
            // Requests intentionally never forward a credential to another domain.
            if (valid(event.context, s)) http.newCall(req).execute().use { }
        }
    }
    private var current: Reading? = null
    private fun count(s: Reading, now: Long) {
        if (s.running) s.heard += (now - s.last).coerceIn(0L, 2000L)
        s.last = now
    }
    private fun send(s: Reading, action: String) {
        if (valid(context, s)) queue.trySend(Delivery(context, s, action, s.heard, s.duration))
    }
    fun observe(song: MusicTrack?, playing: Boolean, duration: Long) {
        val now = SystemClock.elapsedRealtime()
        val provider = when (song?.platform) {
            Platform.NETEASE -> MusicAccountProvider.NETEASE
            Platform.QQ -> MusicAccountProvider.QQ
            Platform.KUGOU -> MusicAccountProvider.KUGOU
            else -> null
        }
        val key = song?.libraryKey
        val previous = current
        if (previous != null && (previous.track != key || !valid(context, previous))) finish("change_queue")
        if (provider == null || song == null || !song.playableUri.startsWith("https://") ||
            !enabled(context, provider)) return
        val activeCookie = MusicAccountVault.verifiedSession(provider) ?: return
        val id = if (provider == MusicAccountProvider.QQ) runCatching {
            val extra = JSONObject(song.extra)
            extra.optString("songId").ifBlank { extra.optString("song_id") }
        }.getOrDefault("") else if (provider == MusicAccountProvider.KUGOU) song.kugouAudioId else song.id
        if (!id.matches(Regex("[0-9]{1,18}"))) return
        val s = current ?: if (playing) Reading(provider, activeCookie,
            MusicAccountVault.sessionRevision, prefs(context).getLong("revision:${provider.id}", 0L), id, song.libraryKey, System.currentTimeMillis() / 1000,
            duration, now).also { current = it } else return
        count(s, now)
        s.running = playing
        if (duration > 0) s.duration = duration
        if (s.provider == MusicAccountProvider.KUGOU) {
            if (!s.historySent && s.heard >= 60_000L) { s.historySent = true; send(s, "history") }
        } else if (!s.started && s.heard >= 500L) { s.started = true; send(s, "startplay") }
    }
    fun finish(reason: String) {
        val s = current ?: return
        current = null
        count(s, SystemClock.elapsedRealtime())
        if (s.heard < 500L || !valid(context, s)) return
        if (s.provider == MusicAccountProvider.KUGOU) {
            if (!s.historySent && s.heard >= 5_000L) send(s, "history")
            return
        }
        if (!s.started) send(s, "startplay")
        if (s.provider == MusicAccountProvider.QQ || reason == "finished" ||
            s.duration > 0 && s.heard >= s.duration * 4 / 5) send(s, reason)
    }
}
