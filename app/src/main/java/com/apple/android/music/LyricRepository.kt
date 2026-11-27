package com.apple.android.music

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Shared across the player, desktop overlay and Bluetooth metadata; no redundant downloads. */
internal object LyricRepository {
    private val locks = Array(16) { Mutex() }
    private data class CachedLyrics(val loadedAt: Long, val lines: List<LyricLine>)
    private const val LYRIC_TTL = 7L * 24 * 60 * 60 * 1000
    private val memory = LinkedHashMap<String, CachedLyrics>(64, 0.75f, true)
    // Versioned keys also let the player and media session share the selected source
    // without a late response from a different source overwriting the selection.
    private fun key(song: MusicTrack, source: String) = "complete-v4:${song.platform.key}:${song.id}:${song.duration}:$source"

    @Synchronized fun cached(song: MusicTrack, source: String): List<LyricLine>? =
        memory[key(song, source)]?.takeIf { System.currentTimeMillis() - it.loadedAt in 0..LYRIC_TTL }?.lines

    suspend fun get(context: Context, song: MusicTrack): List<LyricLine> {
        val source = MusicRuntime.user(context).settings.lyricSource
        val cacheKey = key(song, source)
        cached(song, source)?.let { return it }
        val lock = locks[(cacheKey.hashCode() and Int.MAX_VALUE) % locks.size]
        return withContext(Dispatchers.IO) {
            lock.withLock {
                cached(song, source)?.let { return@withLock it }
                val disk = MusicResourceCache.read(context, "lyrics", cacheKey)?.let { data ->
                    runCatching {
                        val stored = JSONObject(data.toString(Charsets.UTF_8))
                        if (System.currentTimeMillis() - stored.optLong("loadedAt", 0) !in 0..LYRIC_TTL)
                            return@runCatching null
                        val array = stored.getJSONArray("lines")
                        (0 until array.length()).map { i ->
                            val obj = array.getJSONObject(i)
                            val words = obj.getJSONArray("words")
                            LyricLine(obj.getLong("start"), obj.getString("text"),
                                (0 until words.length()).map { n ->
                                    val w = words.getJSONObject(n)
                                    LyricWord(w.getString("text"), w.getLong("start"), w.getLong("duration"))
                                }, obj.optString("trans"), obj.optString("roman"))
                        }.filter { line -> line.text.isNotBlank() &&
                            !line.text.contains("\"tx\":") && !line.text.contains("{\"t\":") &&
                            line.text.length <= 4096
                        }.takeIf { it.isNotEmpty() }
                    }.getOrNull()
                }
                if (disk != null) MusicResourceCache.label(context, "lyrics", cacheKey, "${song.title} · ${song.artist} · ${song.platform.title}")
                val lines = disk ?: fetchBest(context.applicationContext, song, source).also { result ->
                    if (result.isNotEmpty()) {
                        val json = JSONArray().apply { result.forEach { line ->
                            put(JSONObject().put("start", line.startMs).put("text", line.text)
                                .put("trans", line.translation).put("roman", line.romanization)
                                .put("words", JSONArray().apply { line.words.forEach { w ->
                                    put(JSONObject().put("text", w.text).put("start", w.startMs)
                                        .put("duration", w.durationMs))
                                } }))
                        } }
                        MusicResourceCache.write(context, "lyrics", cacheKey, JSONObject().put("loadedAt", System.currentTimeMillis()).put("lines", json).toString().toByteArray(), "${song.title} · ${song.artist} · ${song.platform.title}")
                    }
                }
                synchronized(this@LyricRepository) {
                    if (lines.isNotEmpty()) memory[cacheKey] = CachedLyrics(System.currentTimeMillis(), lines)
                    while (memory.size > 60) memory.remove(memory.keys.first())
                }
                lines
            }
        }
    }

    private fun validated(song: MusicTrack, lines: List<LyricLine>): List<LyricLine> =
        lines.filter { it.startMs >= 0 && (song.duration <= 0 || it.startMs <= song.duration + 3000L) }
            .distinctBy { it.startMs to it.text }.sortedBy { it.startMs }

    private suspend fun fetchBest(context: Context, song: MusicTrack, source: String): List<LyricLine> {
        if (song.playableUri.startsWith("content://")) return emptyList()
        suspend fun native(track: MusicTrack) = withTimeoutOrNull(12_000L) {
            loadLyrics { MusicDetailApi.lyrics(context, track) }
        }.orEmpty()
        suspend fun current(track: MusicTrack) = withTimeoutOrNull(8_000L) {
            loadLyrics { CurrentMusicServices.lyrics(context, track) }
        }.orEmpty()
        // Preserve the richer-timeline preference without unbounded waits.
        val result = validated(song, when {
            source == "CurrentMusic歌词" -> current(song).ifEmpty { native(song) }
            song.platform == Platform.NETEASE -> coroutineScope {
                val a = async { native(song) }
                val b = async { current(song) }
                val first = validated(song, a.await())
                val second = validated(song, b.await())
                listOf(first, second).maxWithOrNull(compareBy<List<LyricLine>>(
                    { it.count { line -> line.words.isNotEmpty() } }, { it.size },
                    { it.count { line -> line.translation.isNotBlank() } }
                )).orEmpty()
            }
            else -> native(song)
        })
        if (result.isNotEmpty()) return result
        // Never borrow lyrics for an unknown-length or differently tagged recording.
        val alternates = withTimeoutOrNull(20_000L) { MusicRuntime.findVerifiedAlternatives(song) }.orEmpty()
        for (alternate in alternates.take(3)) {
            val candidate = validated(song, native(alternate))
            if (candidate.isNotEmpty()) return candidate
        }
        return emptyList()
    }

    private suspend fun loadLyrics(fetch: suspend () -> List<LyricLine>): List<LyricLine> = try {
        fetch()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        emptyList()
    }

    @Synchronized fun clearMemory() = memory.clear()
}
