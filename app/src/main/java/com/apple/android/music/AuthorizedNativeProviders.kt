package com.apple.android.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.UUID

/** Native playback adapters based on myMusic's provider boundaries.
 * Each request leaves access/quality decisions to the platform. Unsupported or denied
 * results are null, never transformed into a different media entitlement. */
internal object AuthorizedNativeProviders {
    private fun JSONObject.obj(key: String) = optJSONObject(key) ?: JSONObject()
    private fun JSONObject.text(vararg keys: String) = keys.firstNotNullOfOrNull { key ->
        optString(key).takeIf { it.isNotBlank() && it != "null" }
    }.orEmpty()
    private fun cookie(provider: MusicAccountProvider) = MusicAccountVault.verifiedSession(provider)
    private fun cookieFields(raw: String) = raw.split(';').mapNotNull { field ->
        val pair = field.trim().split('=', limit = 2)
        if (pair.size == 2 && pair[0].isNotBlank()) pair[0] to pair[1] else null
    }.toMap()
    private fun authHeaders(origin: String, cookie: String? = null): Map<String, String> =
        buildMap {
            put("Referer", "$origin/")
            if (!cookie.isNullOrBlank()) {
                require(cookie.length <= 40000 && '\r' !in cookie && '\n' !in cookie)
                put("Cookie", cookie)
            }
        }
    private fun request(url: String, query: Map<String, String> = emptyMap(), payload: JSONObject? = null,
                        headers: Map<String, String> = emptyMap()): JSONObject {
        val address = if (query.isEmpty()) url else url + "?" + query.entries.joinToString("&") {
            "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        return JSONObject(MusicCatalogAdapters.requestBytes(address, if (payload == null) "GET" else "POST",
            payload?.toString(), headers, foregroundPlayback = true, directNetwork = true).toString(Charsets.UTF_8))
    }
    private fun stream(uri: String, quality: String, preview: Boolean): NativeStream? {
        if (!SafeNet.validHttps(uri) || !SafeNet.validAudio(uri)) return null
        return NativeStream(uri, preview, quality)
    }
    private fun trial(root: JSONObject): Boolean =
        root.optBoolean("preview") || root.optBoolean("isPreview") || root.optBoolean("isTrial") ||
            root.optJSONObject("freeTrialInfo") != null || root.optJSONObject("trialInfo") != null ||
            root.optInt("isPreview") == 1 || root.optInt("isTrial") == 1
    private fun uriTrial(uri: String): Boolean {
        val path = runCatching { URI(uri).path.orEmpty() }.getOrDefault("")
        return Regex("(?i)(?:_60s|_30s|preview|trial|audition)(?:[/_.-]|$)").containsMatchIn(path)
    }
    private fun qualityFromBitrate(bitrate: Int, format: String): String? {
        if (format.equals("flac", true)) return "flac"
        val kbps = if (bitrate >= 10000) bitrate / 1000 else bitrate
        return when {
            kbps >= 320 -> "320k"
            kbps >= 128 -> "128k"
            else -> null
        }
    }

    private object Netease : NativeProvider {
        override val platform = Platform.NETEASE
        override suspend fun resolve(track: MusicTrack, ids: NativeTrackIds, quality: String): NativeStream? {
            val account = cookie(MusicAccountProvider.NETEASE) ?: return null
            val result = CurrentMusicServices.resolveNetEase(track, quality, account)
            if (cookie(MusicAccountProvider.NETEASE) != account) return null
            val meta = JSONObject(result.extra)
            val actual = meta.text("nlmusicActualQuality").ifBlank { return null }
            return stream(result.playableUri, actual, PlaybackSources.isPreview(result))
        }
    }

    private object QQ : NativeProvider {
        override val platform = Platform.QQ
        override suspend fun resolve(track: MusicTrack, ids: NativeTrackIds, quality: String): NativeStream? =
            runInterruptible(Dispatchers.IO) {
                val account = cookie(MusicAccountProvider.QQ) ?: return@runInterruptible null
                val fields = cookieFields(account)
                val uin = (fields["uin"] ?: fields["wxuin"] ?: "").trimStart('o', 'O')
                    .takeIf { it.matches(Regex("[0-9]{1,20}")) } ?: return@runInterruptible null
                val musicKey = listOf("qm_keyst", "qqmusic_key", "musickey", "music_key")
                    .firstNotNullOfOrNull { fields[it]?.takeIf(String::isNotBlank) } ?: return@runInterruptible null
                val mid = ids.songMid.ifBlank { ids.libraryId }
                    .takeIf { it.matches(Regex("[a-zA-Z0-9]{1,40}")) } ?: return@runInterruptible null
                val (prefix, ext) = when (quality) {
                    "128k" -> "M500" to "mp3"
                    "320k" -> "M800" to "mp3"
                    "flac" -> "F000" to "flac"
                    "master" -> "AI00" to "flac"
                    "atmos" -> "Q000" to "flac"
                    "atmos_plus" -> "Q001" to "flac"
                    else -> return@runInterruptible null
                }
                val filename = "$prefix$mid$mid.$ext"
                val gtk = musicKey.fold(5381) { value, c -> value * 33 + c.code } and Int.MAX_VALUE
                val comm = JSONObject().put("ct", 24).put("format", "json").put("uin", uin).put("g_tk", gtk)
                val params = JSONObject().put("guid", UUID.randomUUID().mostSignificantBits.ushr(1).toString())
                    .put("songmid", JSONArray().put(mid)).put("songtype", JSONArray().put(0))
                    .put("uin", uin).put("ctx", 0).put("filename", JSONArray().put(filename))
                val body = JSONObject().put("comm", comm).put("req_1", JSONObject()
                    .put("module", "music.vkey.GetVkey").put("method", "UrlGetVkey").put("param", params))
                val result = request("https://u.y.qq.com/cgi-bin/musicu.fcg", payload = body,
                    headers = authHeaders("https://y.qq.com", account) + ("Origin" to "https://y.qq.com"))
                if (cookie(MusicAccountProvider.QQ) != account || result.obj("req_1").optInt("code", -1) != 0)
                    return@runInterruptible null
                val data = result.obj("req_1").obj("data")
                val rows = data.optJSONArray("midurlinfo") ?: return@runInterruptible null
                val entry = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.firstOrNull {
                    it.text("filename") == filename && it.text("songmid").let { v -> v.isBlank() || v == mid }
                } ?: return@runInterruptible null
                val path = entry.text("purl")
                if (path.isBlank() || path.startsWith("/") || path.contains("://") || path.contains(".."))
                    return@runInterruptible null
                if (!path.substringBefore('?').substringAfterLast('/').startsWith(prefix)) return@runInterruptible null
                // Respect only a HTTPS host explicitly returned by the authorized response.
                val hosts = data.optJSONArray("sip") ?: return@runInterruptible null
                val uri = (0 until hosts.length()).map { hosts.optString(it) }.firstNotNullOfOrNull { host ->
                    if (!SafeNet.validHttps(host)) null else (host.trimEnd('/') + "/" + path).takeIf { SafeNet.validAudio(it) }
                } ?: return@runInterruptible null
                stream(uri, quality, trial(entry) || uriTrial(uri))
            }
    }

    private object Kugou : NativeProvider {
        override val platform = Platform.KUGOU
        override suspend fun resolve(track: MusicTrack, ids: NativeTrackIds, quality: String): NativeStream? =
            runInterruptible(Dispatchers.IO) {
                val account = cookie(MusicAccountProvider.KUGOU) ?: return@runInterruptible null
                val hash = ids.kugouHash ?: return@runInterruptible null
                // Reference fetchSongInfo's public web playback response; no tracker
                // signing, VIP promotion or fabricated device/network credentials.
                val data = request("https://m.kugou.com/app/i/getSongInfo.php", mapOf("cmd" to "playInfo", "hash" to hash),
                    headers = authHeaders("https://m.kugou.com", account))
                if (cookie(MusicAccountProvider.KUGOU) != account || data.optInt("errcode", -1) != 0) return@runInterruptible null
                val actual = qualityFromBitrate(data.optInt("bitRate"), data.text("extName")) ?: return@runInterruptible null
                val uri = data.text("url")
                val seconds = data.optLong("timeLength")
                val short = seconds > 0 && track.duration > 0 && seconds * 1000L + 10000L < track.duration
                stream(uri, actual, short || trial(data) || uriTrial(uri))
            }
    }

    private object Kuwo : NativeProvider {
        override val platform = Platform.KUWO
        override suspend fun resolve(track: MusicTrack, ids: NativeTrackIds, quality: String): NativeStream? =
            runInterruptible(Dispatchers.IO) {
                val rid = ids.libraryId.removePrefix("MUSIC_").takeIf { it.matches(Regex("[0-9]{1,20}")) }
                    ?: return@runInterruptible null
                // Only the public HTTPS response; no dummy kw_token, client secret
                // header or random installation identity. Authorization errors stop here.
                val root = request("https://www.kuwo.cn/api/v1/www/music/playUrl",
                    mapOf("mid" to rid, "type" to "music", "httpsStatus" to "1"),
                    headers = authHeaders("https://www.kuwo.cn"))
                if (root.optInt("code", -1) != 200) return@runInterruptible null
                val data = root.obj("data")
                val uri = data.text("url")
                val actual = qualityFromBitrate(data.optInt("bitrate"), data.text("format")) ?: return@runInterruptible null
                stream(uri, actual, trial(root) || trial(data) || uriTrial(uri))
            }
    }

    private object Migu : NativeProvider {
        override val platform = Platform.MIGU
        override suspend fun resolve(track: MusicTrack, ids: NativeTrackIds, quality: String): NativeStream? =
            runInterruptible(Dispatchers.IO) {
                val tone = when (quality) {
                    "128k" -> "PQ"
                    "320k" -> "HQ"
                    "flac" -> "SQ"
                    "flac24bit" -> "ZQ24"
                    "master" -> "ZQ32"
                    else -> return@runInterruptible null
                }
                val extra = JSONObject(track.extra)
                val formats = extra.optJSONArray("nativeFormats") ?: JSONArray()
                val format = (0 until formats.length()).mapNotNull { formats.optJSONObject(it) }
                    .firstOrNull { it.text("formatType") == tone }
                val contentId = format?.text("contentId").orEmpty().ifBlank { ids.miguContentId.orEmpty() }
                if (!contentId.matches(Regex("[a-zA-Z0-9_-]{1,100}"))) return@runInterruptible null
                val resourceType = format?.text("resourceType").orEmpty().ifBlank { extra.text("resourceType").ifBlank { "2" } }
                if (!resourceType.matches(Regex("[0-9]{1,8}"))) return@runInterruptible null
                val query = linkedMapOf("netType" to "01", "resourceType" to resourceType, "contentId" to contentId, "toneFlag" to tone)
                if (ids.copyrightId.isNotBlank()) query["copyrightId"] = ids.copyrightId
                // Library song ID and the content ID are not interchangeable.
                extra.text("nativeSongId", "song_id").takeIf(String::isNotBlank)?.let { query["songId"] = it }
                extra.text("albumId").takeIf(String::isNotBlank)?.let { query["albumId"] = it }
                val root = request("https://c.musicapp.migu.cn/MIGUM2.0/v2.1/content/listen-url", query,
                    headers = authHeaders("https://music.migu.cn"))
                if (root.text("code") != "000000") return@runInterruptible null
                val data = root.obj("data")
                val uri = data.text("url")
                val actual = when (data.text("formatType")) {
                    "PQ" -> "128k"; "HQ" -> "320k"; "SQ" -> "flac"; "ZQ", "ZQ24" -> "flac24bit"; "ZQ32" -> "master"
                    else -> return@runInterruptible null
                }
                val path = runCatching { URI(uri).path.orEmpty() }.getOrDefault("")
                if (path.contains("wav_3d/")) return@runInterruptible null
                stream(uri, actual, trial(data) || uriTrial(uri))
            }
    }

    private object Soda : NativeProvider {
        override val platform = Platform.QISHUI
        override suspend fun resolve(track: MusicTrack, ids: NativeTrackIds, quality: String): NativeStream? =
            runInterruptible(Dispatchers.IO) {
                // The primary route already attempts the entitled full stream.
                // This distinct fallback only accepts the provider's explicit public preview;
                // PlaybackSources keeps it separate from a full-track result.
                val result = QishuiProvider.publicPreview(track) ?: return@runInterruptible null
                stream(result.playableUri, "unknown", true)
            }
    }

    fun all(): List<NativeProvider> = listOf(Netease, QQ, Kugou, Kuwo, Migu, Soda)
}
