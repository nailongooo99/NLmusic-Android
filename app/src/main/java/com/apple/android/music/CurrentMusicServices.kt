package com.apple.android.music

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/** Small ports of CurrentMusicX's public server selection, lyrics and playback contracts. */
internal object CurrentMusicServices {
    private const val PREFS = "nailong_current_music"
    private const val BEST_SERVER = "best_server"
    private const val MAIN = "https://music.20110208.xyz/cm/"
    private val servers = listOf(
        MAIN,
        "https://cm.bileizhen.top/cm/",
        "https://currentmusic.geekertao.com/cm/",
        "https://music.ctcehs.com/cm/",
    )

    fun selectedServer(context: Context): String {
        return runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(BEST_SERVER, MAIN) }.getOrNull()
            ?.takeIf { value -> servers.any { it == value } } ?: MAIN
    }

    /** Same health + latency contract as CurrentMusicX CurrentMusicServers.kt. */
    data class ServiceRoute(val server: String, val latencyMs: Long?)
    private val selectionMutex = Mutex()
    private var recentRoute: ServiceRoute? = null
    private var recentMeasuredAt = 0L

    suspend fun selectBestServer(context: Context): String =
        measureServiceRoute(context, autoSelect = true, force = false).server

    suspend fun measureServiceRoute(context: Context, autoSelect: Boolean, force: Boolean = true): ServiceRoute =
        withContext(Dispatchers.IO) {
            selectionMutex.withLock {
                if (!autoSelect) {
                    recentRoute = null
                    return@withLock ServiceRoute(MAIN, probe(MAIN))
                }
                // A background preselection may share a just-completed manual measurement.
                // The settings refresh always measures again; cached data is never fabricated.
                val cached = recentRoute
                if (!force && cached != null && cached.server == selectedServer(context) &&
                    android.os.SystemClock.elapsedRealtime() - recentMeasuredAt < 30_000L) {
                    return@withLock cached
                }
                val results = coroutineScope {
                    servers.map { server -> async(Dispatchers.IO) { ServiceRoute(server, probe(server)) } }.awaitAll()
                }
                val best = results.filter { it.latencyMs != null }
                    .minByOrNull { it.latencyMs ?: Long.MAX_VALUE }
                    ?: ServiceRoute(selectedServer(context), null)
                // If the user disabled automatic selection while a background probe was
                // running, do not overwrite their effective main-server selection.
                if (best.latencyMs != null) {
                    runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putString(BEST_SERVER, best.server).apply() }
                    recentRoute = best
                    recentMeasuredAt = android.os.SystemClock.elapsedRealtime()
                }
                best
            }
        }

    private fun probe(server: String): Long? {
        return try {
            // Exclude the intentional interaction-idle wait from the reported HTTP duration.
            InteractionNetworkGate.awaitIdleOnWorker()
            val started = System.nanoTime()
            val root = getJson(endpoint(server, "announcements?limit=1"), maxBytes = 64 * 1024)
            if (root.optJSONArray("items") == null) null
            else ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
        } catch (_: Exception) { null }
    }

    suspend fun resolveNetEase(song: MusicTrack, quality: String, accountCookie: String? = null): MusicTrack = withContext(Dispatchers.IO) {
        if (accountCookie != null) {
            require(accountCookie.length <= 40000 && '\r' !in accountCookie && '\n' !in accountCookie)
            check(MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE) == accountCookie) { "网易云账号已变化" }
        }
        require(song.platform == Platform.NETEASE && song.id.matches(Regex("[0-9]{1,20}"))) {
            "Current 平台直连仅支持有效的网易云歌曲编号"
        }
        // PlaybackRecoverySession returns lowercase LX quality IDs. The old
        // uppercase-only comparison requested lossless even for 128k/320k,
        // causing every supposed lower-quality retry to repeat the same failure.
        val level = when (quality.lowercase(java.util.Locale.ROOT)) {
            "128k" -> "standard"
            "320k", "exhigh" -> "exhigh"
            "flac24bit", "hires" -> "hires"
            "master" -> "jymaster"
            "atmos", "atmos_plus" -> "sky"
            else -> "lossless"
        }
        val payload = JSONObject().put("ids", "[${song.id}]")
            .put("level", level).put("encodeType", "flac")
        val body = MusicSignatures.neteaseEapi("/api/song/enhance/player/url/v1", payload)
        val response = getJson(
            "https://interface3.music.163.com/eapi/song/enhance/player/url/v1",
            maxBytes = 256 * 1024,
            method = "POST", body = body,
            headers = mapOf("Content-Type" to "application/x-www-form-urlencoded; charset=utf-8",
                 "Referer" to "https://music.163.com/", "Origin" to "https://music.163.com/") +
                (accountCookie?.let { mapOf("Cookie" to it) } ?: emptyMap()),
        )
        val data = response.optJSONArray("data") ?: JSONArray()
        val entry = (0 until data.length()).asSequence().mapNotNull { data.optJSONObject(it) }
            .firstOrNull { it.optString("id") == song.id }
            ?: throw IOException("网易云没有返回这首歌的播放地址")
        val url = entry.optString("url").trim()
        if (!SafeNet.validAudio(url)) throw IOException("网易云直连接口没有返回有效的公网 HTTP/HTTPS 音源")
        val metadata = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
        metadata.put("nlmusicPreview", entry.optJSONObject("freeTrialInfo") != null)
        val actualQuality = when (entry.optString("level")) {
            "standard" -> "128k"; "higher", "exhigh" -> "320k"; "lossless" -> "flac"
            "hires" -> "flac24bit"; "jymaster" -> "master"; "sky" -> "atmos"
            else -> ""
        }
        metadata.put("nlmusicActualQuality", actualQuality)
        if (accountCookie != null) check(MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE) == accountCookie) { "网易云账号已变化" }
        song.copy(playableUri = url, extra = metadata.toString())
    }

    suspend fun lyrics(context: Context, song: MusicTrack): List<LyricLine> = withContext(Dispatchers.IO) {
        if (song.platform != Platform.NETEASE || !song.id.matches(Regex("[0-9]{1,20}"))) return@withContext emptyList()
        val query = "ncm/lyric?id=${URLEncoder.encode(song.id, "UTF-8")}"
        val response = requestFromCurrentService(context, query)
        parseLyrics(response)
    }

    suspend fun chorus(context: Context, song: MusicTrack): List<ChorusSegment> = withContext(Dispatchers.IO) {
        if (song.platform != Platform.NETEASE || !song.id.matches(Regex("[0-9]{1,20}"))) return@withContext emptyList()
        val raw = requestFromCurrentService(context, "song/chorus?id=${URLEncoder.encode(song.id, "UTF-8")}")
        if (raw.optLong("id", song.id.toLong()) != song.id.toLong()) return@withContext emptyList()
        val rows = raw.optJSONArray("segments") ?: raw.optJSONObject("data")?.optJSONArray("segments") ?: JSONArray()
        (0 until rows.length()).mapNotNull { index ->
            rows.optJSONObject(index)?.let { row ->
                val start = row.optLong("startMs", row.optLong("start", -1))
                val end = row.optLong("endMs", row.optLong("end", -1))
                ChorusSegment(start, end).takeIf { start >= 0 && end > start &&
                    (song.duration <= 0 || end <= song.duration) }
            }
        }.distinct().sortedBy { it.startMs }
    }

    private suspend fun requestFromCurrentService(context: Context, path: String): JSONObject = withContext(Dispatchers.IO) {
        val preferred = selectedServer(context)
        val ordered = (listOf(preferred) + servers.filterNot { it == preferred }).take(2)
        var failure: Exception? = null
        for (server in ordered) {
            try {
                val raw = getJson(endpoint(server, path), maxBytes = 2 * 1024 * 1024)
                return@withContext raw.optJSONObject("data")?.takeIf { raw.optJSONArray("lines") == null
                    && raw.optJSONObject("lrc") == null && raw.optJSONObject("yrc") == null } ?: raw
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { failure = error }
        }
        throw failure ?: IOException("CurrentMusic 服务暂不可用")
    }

    private fun endpoint(server: String, path: String): String = server.trimEnd('/') + "/" + path.trimStart('/')

    private fun getJson(url: String, maxBytes: Int, method: String = "GET", body: String? = null,
                        headers: Map<String, String> = emptyMap()): JSONObject {
        val bytes = MusicCatalogAdapters.requestBytes(url, method, body, headers, foregroundPlayback = method == "POST", directNetwork = true)
        if (bytes.size > maxBytes) throw IOException("CurrentMusic 响应超出大小限制")
        return JSONObject(bytes.toString(Charsets.UTF_8))
    }

    private fun parseLyrics(root: JSONObject): List<LyricLine> {
        val rows = root.optJSONArray("lines")
        if (rows != null) {
            val normalized = (0 until rows.length()).mapNotNull { index ->
                val row = rows.optJSONObject(index) ?: return@mapNotNull null
                val start = row.optLong("t", row.optLong("startMs", -1))
                val text = row.optString("txt", row.optString("text")).trim()
                if (start < 0 || text.isBlank()) return@mapNotNull null
                val wordsArray = row.optJSONArray("words")
                val words = if (wordsArray == null) emptyList() else (0 until wordsArray.length()).mapNotNull { wordIndex ->
                    val word = wordsArray.optJSONObject(wordIndex) ?: return@mapNotNull null
                    val token = word.optString("text")
                    val from = word.optLong("start", -1)
                    val until = word.optLong("end", -1)
                    if (token.isBlank() || from < 0 || until <= from) null
                    else LyricWord(token, from, until - from)
                }
                LyricLine(start, text, words, row.optString("trans"),
                    row.optString("romanization").ifBlank { row.optString("roma") })
            }
            if (normalized.isNotEmpty()) return normalized.sortedBy { it.startMs }
        }
        val timed = lyricField(root, "yrc", "yrc")
        val base = lyricField(root, "lrc", "lrc")
        var lines = LyricsParser.parse(timed, if (timed.isNotBlank()) LyricFormat.YRC else LyricFormat.LRC)
        if (timed.isNotBlank()) lines = LyricsParser.completeWithBase(lines, LyricsParser.parse(base))
        lines = LyricsParser.translated(lines, lyricField(root, "ytlrc", "lyric")
            .ifBlank { lyricField(root, "tlyric", "lyric") })
        return LyricsParser.romanized(lines, lyricField(root, "yromalrc", "lyric")
            .ifBlank { lyricField(root, "romalrc", "lyric") })
    }

    private fun lyricField(root: JSONObject, key: String, nested: String): String {
        val value = root.opt(key)
        return when (value) {
            is JSONObject -> value.optString(nested).takeIf { it != "null" }.orEmpty()
            is String -> value.takeUnless { it == "null" }.orEmpty()
            else -> ""
        }
    }
}

internal data class ChorusSegment(val startMs: Long, val endMs: Long)
