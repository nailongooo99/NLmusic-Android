package com.apple.android.music

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Dns
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** CurrentMusicX server-mode contract: bearer + X-QQ-Session, both scoped to the selected origin.
 *  Credentials are process-only; never upload the first-party QQ cookie or persist these in backups.
 */
internal object CurrentQqSession {
    private class Credentials(val server: String, val bearer: String, val session: String)
    @Volatile private var active: Credentials? = null
    var connectedServer by mutableStateOf<String?>(null)
        private set
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> =
                Dns.SYSTEM.lookup(hostname).also { addresses ->
                    if (addresses.isEmpty() || addresses.any { !SourceAddressPolicy.allowed(it, false) })
                        throw java.net.UnknownHostException("Invalid Current QQ network address")
                }
        })
        .connectTimeout(4, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS).build()

    fun linked(): Boolean = active != null
    private fun validToken(value: String) = value.length in 1..16000 && value.all { it.code in 33..126 }
    suspend fun connect(context: Context, server: String, token: String, qqSession: String) {
        require(server == CurrentMusicServices.selectedServer(context))
        require(validToken(token) && validToken(qqSession))
        val next = Credentials(server, token, qqSession)
        val profile = request(next, "login/status", emptyMap()).optJSONObject("profile")
        check(profile != null && profile.length() > 0) { "Current QQ session is not valid" }
        active = next
        connectedServer = server
    }

    fun disconnect() { active = null; connectedServer = null }

    private suspend fun request(owner: Credentials, path: String, query: Map<String, String>): JSONObject =
        runInterruptible(Dispatchers.IO) {
            require(path in setOf("login/status", "song/url"))
            val url = (owner.server.trimEnd('/') + "/qqmusic/" + path).toHttpUrl().newBuilder().apply {
                query.forEach { (key, value) -> addQueryParameter(key, value) }
            }.build()
            require(SafeNet.validHttps(url.toString()))
            SafeNet.requirePublicHost(url.toString())
            val request = Request.Builder().url(url).header("Accept", "application/json")
                .header("Authorization", "Bearer " + owner.bearer).header("X-QQ-Session", owner.session).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Current QQ HTTP ${response.code}")
                val source = response.body?.source() ?: throw IOException("Empty response")
                if (source.request(256 * 1024L + 1)) throw IOException("Response too large")
                val raw = JSONObject(source.readUtf8())
                fun verify(value: JSONObject) {
                    if (value.has("code") && value.optInt("code", -1) !in setOf(0, 200))
                        throw IOException("Current QQ request rejected")
                }
                verify(raw)
                (raw.optJSONObject("data") ?: raw).also(::verify)
            }
        }

    suspend fun resolve(track: MusicTrack, quality: String): MusicTrack? {
        val owner = active ?: return null
        if (track.platform != Platform.QQ) return null
        val extra = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
        val mid = LxProtocol.qqMid(extra.optString("songmid")) ?: LxProtocol.qqMid(track.id) ?: return null
        val mediaMid = LxProtocol.qqMid(extra.optString("strMediaMid").ifBlank { extra.optString("mediaMid") })
        val level = CurrentQqQuality.requested(quality) ?: return null
        val query = buildMap {
            put("id", mid); put("level", level)
            mediaMid?.let { put("mediaMid", it) }
        }
        val raw = request(owner, "song/url", query)
        if (active !== owner) return null
        val returnedId = raw.optString("mid").ifBlank { raw.optString("songmid") }
        if (returnedId.isNotBlank() && returnedId != mid) return null
        val uri = raw.optString("url").trim()
        if (!SafeNet.validHttps(uri) || !SafeNet.validAudio(uri)) return null
        val actual = CurrentQqQuality.actual(raw.optString("level")) ?: return null
        // Honor explicit preview/restriction metadata; never relabel a trial as a full song.
        val duration = raw.optLong("durationMs", 0)
        val preview = raw.optBoolean("preview") || raw.optBoolean("isPreview") || raw.optBoolean("isTrial") ||
            raw.optInt("isTrial") == 1 || raw.optJSONObject("freeTrialInfo") != null ||
            raw.optJSONObject("trialInfo") != null ||
            Regex("(?i)(?:_60s|_30s|preview|trial|audition)(?:[/_.-]|$)").containsMatchIn(uri.substringBefore('?')) ||
            (duration > 0 && track.duration > 0 && duration + 10000 < track.duration)
        if (raw.optBoolean("encrypted") || raw.optBoolean("drm") || raw.optInt("encrypted") == 1) return null
        extra.put("nlmusicActualQuality", actual).put("nlmusicPreview", preview)
        return track.copy(playableUri = uri, extra = extra.toString())
    }
}
