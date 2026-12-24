package com.apple.android.music

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Shared across the player, desktop overlay and Bluetooth metadata; no redundant downloads.
 * [PERF-P0-4] Shard locks no longer wrap disk/network JSON work. They only guard the in-memory
 * cache and a per-key Deferred single-flight registry; all IO happens off-lock on Dispatchers.IO.
 */
internal object LyricRepository {
    internal data class Match(val lines: List<LyricLine>, val alternate: MusicTrack? = null)
    private data class CachedLyrics(val loadedAt: Long, val match: Match)

    private const val LYRIC_TTL = 7L * 24 * 60 * 60 * 1000
    // [PERF-P0-4] One overall budget bounds the previously cumulative native/current/alternate
    // timeouts so a single slow song cannot stall every later lookup.
    private const val TOTAL_TIMEOUT_MS = 26_000L
    private val memory = LinkedHashMap<String, CachedLyrics>(64, 0.75f, true)

    // [PERF-P0-4] Single-flight registry: concurrent callers for the same key await one Deferred.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registryMutex = Mutex()
    private data class Flight(val deferred: Deferred<Match>, var waiters: Int = 0)
    private val inFlight = mutableMapOf<String, Flight>()

    // Versioned keys also let the player and media session share the selected source
    // without a late response from a different source overwriting the selection.
    private fun key(song: MusicTrack, source: String, publicMetadata: Boolean, alternate: String?) = "${if (song.playableUri.startsWith("content://") || song.playableUri.startsWith("file://")) "local-v2" else "complete-v6"}:${song.platform.key}:${song.id}:${song.duration}:$source:public=$publicMetadata:alternate=${alternate.orEmpty()}"

    @Synchronized private fun cachedMatch(song: MusicTrack, source: String, publicMetadata: Boolean, alternate: String?): Match? =
        memory[key(song, source, publicMetadata, alternate)]?.takeIf { System.currentTimeMillis() - it.loadedAt in 0..LYRIC_TTL }?.match

    fun cached(song: MusicTrack, source: String, publicMetadata: Boolean, alternate: String? = null): List<LyricLine>? =
        cachedMatch(song, source, publicMetadata, alternate)?.lines

    suspend fun get(context: Context, song: MusicTrack): List<LyricLine> {
        if (song.playableUri.startsWith("content://")) {
            val archived = kotlinx.coroutines.withContext(Dispatchers.IO) {
                ListenSave.assetUri(context, song, "lyric")?.let { uri ->
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                            LyricsParser.parse(it.readText())
                        }
                    }.getOrNull()
                }
            }
            if (!archived.isNullOrEmpty()) return archived
        }
        return check(context, song, MusicRuntime.user(context).settings.lyricSource) {
            MusicRuntime.findVerifiedAlternatives(song)
        }.lines
    }

    internal suspend fun check(context: Context, song: MusicTrack, source: String,
                               knownAlternates: List<MusicTrack> = emptyList(),
                               alternatives: suspend () -> List<MusicTrack>): Match {
        if (song.platform == Platform.BILIBILI) return Match(kotlinx.coroutines.runInterruptible(Dispatchers.IO) { BilibiliProvider.lyrics(context, song) })
        val publicMetadata = MusicRuntime.user(context).settings.playerLyrics.publicMetadata
        val selectedAlternate = MusicRuntime.user(context).libraryLyricSource(song)
        val alternate = selectedAlternate?.libraryKey
        val cacheKey = key(song, source, publicMetadata, alternate)
        cachedMatch(song, source, publicMetadata, alternate)?.let { return it }
        // [PERF-P0-4] The mutex only protects the map. Registration is O(1); no disk,
        // network or JSON encoding is performed while it is held.
        val (hit, deferred) = registryMutex.withLock {
            val cached = cachedMatch(song, source, publicMetadata, alternate)
            if (cached != null) Pair(cached, null)
            else {
                val flight = (inFlight[cacheKey] ?: Flight(scope.async(start = CoroutineStart.LAZY) {
                    withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
                        loadMatch(context.applicationContext, song, source, knownAlternates, alternatives, cacheKey, publicMetadata, selectedAlternate)
                    } ?: Match(emptyList())
                }).also { inFlight[cacheKey] = it }).also { it.waiters++ }
                Pair(null, flight)
            }
        }
        if (hit != null) return hit
        return try {
            deferred!!.deferred.await()
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                registryMutex.withLock {
                    if (deferred != null && inFlight[cacheKey] === deferred) {
                        deferred.waiters--
                        if (deferred.waiters == 0) {
                            inFlight.remove(cacheKey)
                            deferred.deferred.cancel()
                        }
                    }
                }
            }
        }
    }

    /** Disk read, network fetch, JSON encoding and disk write all run off-lock on IO. */
    private suspend fun loadMatch(context: Context, song: MusicTrack, source: String,
                                  knownAlternates: List<MusicTrack>,
                                  alternatives: suspend () -> List<MusicTrack>,
                                  cacheKey: String, publicMetadata: Boolean, selectedAlternate: MusicTrack?): Match {
        val disk = MusicResourceCache.read(context, "lyrics", cacheKey)?.let { data ->
            runCatching {
                val stored = JSONObject(data.toString(Charsets.UTF_8))
                if (System.currentTimeMillis() - stored.optLong("loadedAt", 0) !in 0..LYRIC_TTL)
                    return@runCatching null
                val array = stored.getJSONArray("lines")
                val lines = (0 until array.length()).map { i ->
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
                }
                val donor = stored.optJSONObject("alternate")?.let(MusicTrack::fromJson)
                    ?.takeIf { MusicRuntime.verifiedVersionMatch(song, it) }
                lines.takeIf { it.isNotEmpty() }?.let { Match(it, donor) }
            }.getOrNull()
        }
        if (disk != null) MusicResourceCache.label(context, "lyrics", cacheKey, "${song.title} · ${song.artist} · ${song.platform.title}")
        val match = disk ?: fetchBest(context, song, source, knownAlternates, alternatives, publicMetadata, selectedAlternate).also { result ->
            if (result.lines.isNotEmpty()) {
                val json = JSONArray().apply { result.lines.forEach { line ->
                    put(JSONObject().put("start", line.startMs).put("text", line.text)
                        .put("trans", line.translation).put("roman", line.romanization)
                        .put("words", JSONArray().apply { line.words.forEach { w ->
                            put(JSONObject().put("text", w.text).put("start", w.startMs)
                                .put("duration", w.durationMs))
                        } }))
                } }
                val payload = JSONObject().put("loadedAt", System.currentTimeMillis()).put("lines", json)
                result.alternate?.let { payload.put("alternate", it.copy(playableUri = "").toJson()) }
                MusicResourceCache.write(context, "lyrics", cacheKey, payload.toString().toByteArray(), "${song.title} · ${song.artist} · ${song.platform.title}")
            }
        }
        // [PERF-P0-4] Only the tiny memory-map update is synchronized; TTL trimming unchanged.
        synchronized(this@LyricRepository) {
            if (match.lines.isNotEmpty()) memory[cacheKey] = CachedLyrics(System.currentTimeMillis(), match)
            while (memory.size > 60) memory.remove(memory.keys.first())
        }
        RuntimeLog.event("lyrics", "platform=${song.platform.key} lines=${match.lines.size} diskCache=${disk != null} alternate=${match.alternate != null}")
        return match
    }

    private fun validated(song: MusicTrack, lines: List<LyricLine>): List<LyricLine> =
        lines.filter { it.startMs >= 0 && it.text.isNotBlank() && !it.text.contains('\uFFFD') &&
            (song.duration <= 0 || it.startMs <= song.duration + 3000L) }
            .distinctBy { it.startMs to it.text }.sortedBy { it.startMs }

    private suspend fun fetchBest(context: Context, song: MusicTrack, source: String,
                                  knownAlternates: List<MusicTrack>,
                                  alternatives: suspend () -> List<MusicTrack>, publicMetadata: Boolean, selectedAlternate: MusicTrack?): Match {
        if (song.playableUri.startsWith("content://") || song.playableUri.startsWith("file://"))
            return Match(validated(song, LocalAudioMetadata.lyrics(context, song)))
        suspend fun native(track: MusicTrack) = withTimeoutOrNull(12_000L) {
            loadLyrics { MusicDetailApi.lyrics(context, track) }
        }.orEmpty()
        suspend fun current(track: MusicTrack) = withTimeoutOrNull(8_000L) {
            loadLyrics { CurrentMusicServices.lyrics(context, track) }
        }.orEmpty()
        // Preserve the richer-timeline preference without unbounded waits.
        val result = validated(song, when {
            source == "平台原生歌词" -> native(song)
            source == "LRCLIB歌词" -> withTimeoutOrNull(8_000L) { loadLyrics { CommunityMetadata.lyrics(song) } }.orEmpty()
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
        if (result.isNotEmpty()) return Match(result)
        if (song.platform == Platform.NETEASE && source != "CurrentMusic歌词") {
            val same = validated(song, withTimeoutOrNull(3_000L) { current(song) }.orEmpty())
            if (same.isNotEmpty()) return Match(same)
        }
        val saved = selectedAlternate
            ?.takeIf { MusicRuntime.verifiedVersionMatch(song, it) }
        val tried = mutableSetOf<String>()
        suspend fun lookup(tracks: List<MusicTrack>): Match? {
            for (alternate in tracks) {
                if (!MusicRuntime.verifiedVersionMatch(song, alternate) || !tried.add(alternate.libraryKey)) continue
                val candidate = validated(song, native(alternate))
                if (candidate.isNotEmpty()) return Match(candidate, alternate)
            }
            return null
        }
        val remembered = listOfNotNull(saved) + knownAlternates.take(3)
        if (publicMetadata) {
            // Race independent metadata requests, but retain verified provider lyrics when they
            // arrive within the short alternate budget. The overall 20-second limit remains.
            val fallback = coroutineScope {
                val communityTask = async { withTimeoutOrNull(6_000L) { CommunityMetadata.lyrics(song) }.orEmpty() }
                val verified = withTimeoutOrNull(3_000L) { lookup(remembered) }
                if (verified != null) {
                    communityTask.cancel()
                    verified
                } else validated(song, communityTask.await()).takeIf { it.isNotEmpty() }?.let { Match(it) }
            }
            if (fallback != null) return fallback
        } else lookup(remembered)?.let { return it }
        val alternates = withTimeoutOrNull(5_000L) { alternatives() }.orEmpty()
        return lookup(alternates.take(3)) ?: Match(emptyList())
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
