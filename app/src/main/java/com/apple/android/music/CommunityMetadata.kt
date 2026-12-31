package com.apple.android.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/** Public metadata only. No cookies, login tokens, signed endpoints or audio URLs are requested.
 * Query only an exact recording with usable identity and duration. Retain native metadata first. */
internal object CommunityMetadata {
    private val http = OkHttpClient.Builder()
        .callTimeout(5, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    private val covers = LinkedHashMap<String, Pair<Long, String>>(64, .75f, true)
    private val coverLocks = Array(32) { Mutex() }
    private val requests = Semaphore(3)
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val TTL = 15 * 60_000L
    private const val UA = "NLmusic/3.4 (Android; public metadata)"
    private fun local(song: MusicTrack) = song.playableUri.startsWith("content://") ||
        song.playableUri.startsWith("file://")
    private fun eligible(song: MusicTrack) = !local(song) &&
        song.title.isNotBlank() && song.artist.isNotBlank() && song.duration in 1L..86_400_000L

    private suspend fun get(base: String, params: Map<String, String>): String? = withContext(Dispatchers.IO) {
        try {
            // No redirects or credentials. Only the two hard-coded HTTPS endpoints are used.
            val url = base.toHttpUrl().newBuilder().apply {
                params.filterValues(String::isNotBlank).forEach { (key, value) -> addQueryParameter(key, value.take(300)) }
            }.build()
            val request = Request.Builder().url(url).header("User-Agent", UA)
                .header("Accept", "application/json").build()
            requests.withPermit { http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body ?: return@withContext null
                if (body.contentLength() > MAX_BYTES) return@withContext null
                body.byteStream().use { input ->
                    val buffer = ByteArray(8192)
                    val out = ByteArrayOutputStream()
                    while (true) {
                        val n = input.read(buffer)
                        if (n == -1) break
                        if (out.size() + n > MAX_BYTES) return@withContext null
                        out.write(buffer, 0, n)
                    }
                    out.toString("UTF-8")
                }
            } }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
    }

    private fun score(song: MusicTrack, title: String, artist: String, album: String, duration: Long) =
        CommunityMatchPolicy.score(song.title, song.artist, song.albumName, song.duration,
            title, artist, album.takeUnless { it == "null" }.orEmpty(), duration)

    internal fun selectLyrics(song: MusicTrack, entries: JSONArray): List<LyricLine> {
        return (0 until minOf(entries.length(), 100)).mapNotNull { i ->
            val entry = entries.optJSONObject(i) ?: return@mapNotNull null
            if (entry.optBoolean("instrumental")) return@mapNotNull null
            val text = entry.optString("syncedLyrics").takeUnless { it == "null" }.orEmpty()
            // Do not invent timestamps for plainLyrics.
            if (text.isBlank() || text.length > 512_000) return@mapNotNull null
            val seconds = entry.optDouble("duration", 0.0)
            if (!seconds.isFinite() || seconds <= 0.0 || seconds > 86_400.0) return@mapNotNull null
            val rank = score(song, entry.optString("trackName"), entry.optString("artistName"),
                entry.optString("albumName"), (seconds * 1000).toLong()) ?: return@mapNotNull null
            val lines = LyricsParser.parse(text).filter { it.startMs in 0..(song.duration + 3000L) }
            if (lines.isEmpty()) null else rank to lines
        }.minByOrNull { it.first }?.second.orEmpty()
    }

    internal fun selectCover(song: MusicTrack, entries: JSONArray): String {
        return (0 until minOf(entries.length(), 50)).mapNotNull { i ->
            val entry = entries.optJSONObject(i) ?: return@mapNotNull null
            val rank = score(song, entry.optString("trackName"), entry.optString("artistName"),
                entry.optString("collectionName"), entry.optLong("trackTimeMillis")) ?: return@mapNotNull null
            val raw = entry.optString("artworkUrl100")
            val url = raw.toHttpUrlOrNull() ?: return@mapNotNull null
            if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty() ||
                (url.host != "mzstatic.com" && !url.host.endsWith(".mzstatic.com"))) return@mapNotNull null
            rank to raw.replace("/100x100", "/600x600")
        }.minByOrNull { it.first }?.second.orEmpty()
    }

    suspend fun lyrics(song: MusicTrack): List<LyricLine> = withContext(Dispatchers.IO) {
        if (!eligible(song)) return@withContext emptyList()
        // myMusic: structured search first, then a broad query if album/artist
        // formatting differs. Every returned recording still passes the strict matcher.
        val queries = listOf(
            mapOf("track_name" to song.title, "artist_name" to song.artist, "album_name" to song.albumName),
            mapOf("q" to "${song.artist} ${song.title}"),
            mapOf("track_name" to song.title, "artist_name" to song.artist)
        ).distinct()
        for (query in queries) {
            val result = get("https://lrclib.net/api/search", query) ?: continue
            val lines = runCatching { selectLyrics(song, JSONArray(result)) }.getOrDefault(emptyList())
            if (lines.isNotEmpty()) return@withContext lines
        }
        emptyList()
    }

    suspend fun cover(song: MusicTrack): String = withContext(Dispatchers.IO) {
        if (!eligible(song)) return@withContext ""
        val key = "${song.platform.key}:${song.id}:${song.title}:${song.artist}:${song.duration}"
        coverLocks[(key.hashCode() and Int.MAX_VALUE) % coverLocks.size].withLock {
            synchronized(covers) {
                covers[key]?.takeIf { System.currentTimeMillis() - it.first in 0..TTL }
                    ?.let { return@withLock it.second }
            }
            var selected = ""
            for (term in listOf("${song.title} ${song.artist}", "${song.artist} ${song.title}").distinct()) {
                val result = get("https://itunes.apple.com/search", mapOf("term" to term,
                    "media" to "music", "entity" to "song", "limit" to "20")) ?: continue
                selected = runCatching {
                    selectCover(song, JSONObject(result).optJSONArray("results") ?: JSONArray())
                }.getOrDefault("")
                if (selected.isNotBlank()) break
            }
            synchronized(covers) {
                covers[key] = System.currentTimeMillis() to selected
                while (covers.size > 256) covers.remove(covers.keys.first())
            }
            selected
        }
    }
}
