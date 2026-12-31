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
    private fun ttl(lines: List<LyricLine>) = if (lines.any { it.hasTimedWords }) LYRIC_TTL else 5L * 60 * 1000
    // [PERF-P0-4] One overall budget bounds the previously cumulative native/current/alternate
    // timeouts so a single slow song cannot stall every later lookup.
    private const val TOTAL_TIMEOUT_MS = 45_000L
    private val memory = LinkedHashMap<String, CachedLyrics>(64, 0.75f, true)

    // [PERF-P0-4] Single-flight registry: concurrent callers for the same key await one Deferred.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registryMutex = Mutex()
    private data class Flight(val deferred: Deferred<Match>, var waiters: Int = 0)
    private val inFlight = mutableMapOf<String, Flight>()

    // Versioned keys also let the player and media session share the selected source
    // without a late response from a different source overwriting the selection.
    private fun key(song: MusicTrack, source: String, publicMetadata: Boolean, alternate: String?) = "${if (song.playableUri.startsWith("content://") || song.playableUri.startsWith("file://")) "local-v2" else "complete-v8"}:${song.platform.key}:${song.id}:${song.duration}:$source:public=$publicMetadata:alternate=${alternate.orEmpty()}"

    @Synchronized private fun cachedMatch(song: MusicTrack, source: String, publicMetadata: Boolean, alternate: String?): Match? =
        memory[key(song, source, publicMetadata, alternate)]?.takeIf { System.currentTimeMillis() - it.loadedAt in 0..ttl(it.match.lines) }?.match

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
            if (!archived.isNullOrEmpty()) {
                if (archived.any { it.hasTimedWords }) return archived
                val embedded = kotlinx.coroutines.withContext(Dispatchers.IO) { LocalAudioMetadata.lyrics(context, song) }
                if (embedded.any { it.hasTimedWords }) return embedded
                return archived
            }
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
                if (System.currentTimeMillis() - stored.optLong("loadedAt", 0) !in 0..ttl(lines))
                    return@runCatching null
                val donor = stored.optJSONObject("alternate")?.let(MusicTrack::fromJson)
                    ?.takeIf { matchScore(song, it) != null }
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
            .map { line -> if (line.words.isNotEmpty() && !line.hasTimedWords) line.copy(words = emptyList()) else line }
            .distinctBy { it.startMs to it.text }.sortedBy { it.startMs }

    private fun matchScore(song: MusicTrack, candidate: MusicTrack): Int? {
        if (candidate.platform == song.platform || candidate.platform == Platform.BILIBILI ||
            candidate.playableUri.startsWith("content://") || candidate.playableUri.startsWith("file://")) return null
        if (MusicRuntime.verifiedVersionMatch(song, candidate)) return 100
        fun isrc(track: MusicTrack) = runCatching { JSONObject(track.extra).optString("isrc").trim().takeUnless { it.equals("null", true) }.orEmpty() }.getOrDefault("")
        val left = isrc(song); val right = isrc(candidate)
        if (left.isNotBlank() && right.isNotBlank() && !left.equals(right, true)) return null
        return LyricRecordingMatch.score(song.title, song.artist, song.albumName, song.duration,
            candidate.title, candidate.artist, candidate.albumName, candidate.duration)
    }

    private suspend fun fetchBest(context: Context, song: MusicTrack, source: String,
                                  knownAlternates: List<MusicTrack>,
                                  alternatives: suspend () -> List<MusicTrack>, publicMetadata: Boolean, selectedAlternate: MusicTrack?): Match {
        if (song.playableUri.startsWith("content://") || song.playableUri.startsWith("file://"))
            return Match(validated(song, LocalAudioMetadata.lyrics(context, song)))
        if (source == LyricSourcePolicy.LOCAL) return Match(emptyList())
        suspend fun native(track: MusicTrack) = withTimeoutOrNull(9_000L) {
            loadLyrics { MusicDetailApi.lyrics(context, track) }
        }.orEmpty()
        suspend fun current(track: MusicTrack) = withTimeoutOrNull(8_000L) {
            loadLyrics { CurrentMusicServices.lyrics(context, track) }
        }.orEmpty()
        suspend fun community() = withTimeoutOrNull(9_000L) {
            loadLyrics { CommunityMetadata.lyrics(song) }
        }.orEmpty()
        suspend fun match(track: MusicTrack, project: Boolean = false): Match =
            Match(validated(song, if (project) current(track) else native(track)),
                track.takeUnless { it.sameSong(song) })

        val selected = when (source) {
            LyricSourcePolicy.NATIVE -> match(song)
            LyricSourcePolicy.PUBLIC -> if (publicMetadata) Match(validated(song, community())) else Match(emptyList())
            else -> Match(emptyList())
        }
        if (selected.lines.any { it.hasTimedWords }) return selected

        // A library repair remembers a verified recording, not a source choice.
        // Respect the global explicit source; in automatic mode reuse the ID
        // without blindly replacing higher-quality timing from other sources.
        val remembered = (listOfNotNull(selectedAlternate) + knownAlternates)
            .filter { matchScore(song, it) != null }.distinctBy { it.libraryKey }
        suspend fun matchedTrack(platform: Platform): MusicTrack? {
            if (platform == song.platform) return song
            remembered.firstOrNull { it.platform == platform }?.let { return it }
            return withTimeoutOrNull(4_000L) {
                try {
                    MusicApi.search(platform, "${song.title} ${song.artist}", 1).items.take(20)
                        .mapNotNull { candidate -> matchScore(song, candidate)?.let { it to candidate } }
                        .maxByOrNull { it.first }?.second
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
            }
        }
        val preferredMatch = if (source == LyricSourcePolicy.CURRENT || source == LyricSourcePolicy.NETEASE)
            matchedTrack(Platform.NETEASE)?.let { match(it, source == LyricSourcePolicy.CURRENT) } ?: Match(emptyList())
            else selected
        if (preferredMatch.lines.any { it.hasTimedWords }) return preferredMatch

        // CurrentMusicX Folia ordering: QQ, NetEase, AMLL, Kugou, Qishui,
        // CurrentMusic; retain the first line fallback if real word timing is absent.
        // Each platform is searched in parallel, using a verified recording
        // identity instead of the first search result. Local files never leave the device.
        return coroutineScope {
            val preferred = listOf(Platform.QQ, Platform.NETEASE, Platform.KUGOU,
                Platform.QISHUI, song.platform, Platform.KUWO, Platform.MIGU).distinct()
            val tasks = preferred.associateWith { platform -> async { matchedTrack(platform) } }
            val netease = tasks.getValue(Platform.NETEASE)
            val project = async {
                if (source == LyricSourcePolicy.CURRENT) preferredMatch
                else netease.await()?.let { match(it, true) } ?: Match(emptyList())
            }
            val nativeTasks = preferred.map { platform -> async {
                when {
                    source == LyricSourcePolicy.NATIVE && platform == song.platform -> preferredMatch
                    source == LyricSourcePolicy.NETEASE && platform == Platform.NETEASE -> preferredMatch
                    else -> tasks.getValue(platform).await()?.let { match(it) } ?: Match(emptyList())
                }
            } }
            val amll = async {
                if (!publicMetadata) return@async Match(emptyList())
                netease.await()?.let { track ->
                    Match(validated(song, withTimeoutOrNull(9_000L) { loadLyrics { AmllMetadata.lyrics(track) } }.orEmpty()), track.takeUnless { it.sameSong(song) })
                } ?: Match(emptyList())
            }
            val public = async {
                if (source == LyricSourcePolicy.PUBLIC) preferredMatch
                else if (publicMetadata) Match(validated(song, community())) else Match(emptyList())
            }
            val ordered = mutableListOf<Match>()
            if (preferredMatch.lines.isNotEmpty()) ordered += preferredMatch
            nativeTasks.forEachIndexed { index, task ->
                if (index == 2) ordered += amll.await()
                ordered += task.await()
            }
            ordered += project.await()
            ordered += public.await()
            val index = LyricSourcePolicy.preferred(ordered.map { it.lines })
            val initial = if (index >= 0) ordered[index] else ordered.firstOrNull { it.lines.isNotEmpty() } ?: Match(emptyList())
            if (initial.lines.any { it.hasTimedWords }) return@coroutineScope initial
            // Line-only lyrics are a fallback, not a reason to stop looking.
            val visited = tasks.values.mapNotNull { it.await()?.libraryKey }.toSet()
            val more = withTimeoutOrNull(10_000L) {
                alternatives().filter { MusicRuntime.verifiedVersionMatch(song, it) && it.libraryKey !in visited }
                    .distinctBy { it.libraryKey }.take(4).map { candidate -> async { match(candidate) } }.map { it.await() }
            }.orEmpty()
            val all = ordered + more
            val best = LyricSourcePolicy.preferred(all.map { it.lines })
            if (best >= 0) all[best] else initial
        }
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
