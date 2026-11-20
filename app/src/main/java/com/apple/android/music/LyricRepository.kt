package com.apple.android.music

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Shared across the player, desktop overlay and Bluetooth metadata; no redundant downloads. */
internal object LyricRepository {
    private val mutex = Mutex()
    private val memory = LinkedHashMap<String, List<LyricLine>>(64, 0.75f, true)
    // Versioned key intentionally bypasses lyrics cached by the old truncating parser.
    private fun key(song: MusicTrack) = "complete-v2:${song.platform.key}:${song.id}"

    @Synchronized fun cached(song: MusicTrack): List<LyricLine>? = memory[key(song)]

    suspend fun get(context: Context, song: MusicTrack): List<LyricLine> {
        cached(song)?.let { return it }
        return mutex.withLock {
            cached(song)?.let { return@withLock it }
            val cacheKey = key(song)
            val disk = MusicResourceCache.read(context, "lyrics", cacheKey)?.let { data ->
                runCatching {
                    val array = JSONArray(data.toString(Charsets.UTF_8))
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
            val lines = disk ?: MusicDetailApi.lyrics(context.applicationContext, song).also { result ->
                if (result.isNotEmpty()) {
                    val json = JSONArray().apply { result.forEach { line ->
                        put(JSONObject().put("start", line.startMs).put("text", line.text)
                            .put("trans", line.translation).put("roman", line.romanization)
                            .put("words", JSONArray().apply { line.words.forEach { w ->
                                put(JSONObject().put("text", w.text).put("start", w.startMs)
                                    .put("duration", w.durationMs))
                            } }))
                    } }
                    MusicResourceCache.write(context, "lyrics", cacheKey, json.toString().toByteArray())
                }
            }
            synchronized(this@LyricRepository) {
                if (lines.isNotEmpty()) memory[cacheKey] = lines
                while (memory.size > 60) memory.remove(memory.keys.first())
            }
            lines
        }
    }

    @Synchronized fun clearMemory() = memory.clear()
}
