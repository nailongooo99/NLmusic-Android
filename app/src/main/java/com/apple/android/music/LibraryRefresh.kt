package com.apple.android.music

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

internal val MusicTrack.libraryKey: String get() = "${platform.key}:$id"

internal data class LibraryTrackCheck(
    val song: MusicTrack,
    val playable: MusicTrack?,
    val qualityRank: Int,
    val cover: String,
    val lyrics: LyricRepository.Match,
)

internal data class LibraryDuplicate(val tracks: List<MusicTrack>, val keep: LibraryTrackCheck)

internal data class LibraryScan(
    val favorites: List<MusicTrack>,
    val recent: List<MusicTrack>,
    val local: List<LocalPlaylistSnapshot>,
    val checks: List<LibraryTrackCheck>,
    val duplicates: List<LibraryDuplicate>,
    val incompletePlaylists: Int,
)

internal data class LibraryMetadata(val cover: String, val lyricSource: MusicTrack?, val audioSource: MusicTrack?)

/** LX / Pride's separate URL, artwork and lyric fallback paths, using the existing provider adapters. */
internal object LibraryRefresh {
    suspend fun scan(context: Context, user: UserData, progress: (String) -> Unit): LibraryScan {
        val favorites = user.favorites.toList()
        val recent = user.recent.toList()
        val imported = user.importedPlaylists.toList()
        val local = if (user.localPlaylists.isEmpty()) emptyList() else user.localPlaylistSnapshots()
        val settings = user.settings
        val editable = withContext(Dispatchers.Default) {
            (favorites + recent + local.flatMap { it.songs }).distinctBy { it.libraryKey }
        }
        val catalog = editable.toMutableList()
        var incomplete = 0
        for ((index, playlist) in imported.withIndex()) {
            progress("正在读取第 ${index + 1} / ${imported.size} 个在线歌单")
            val seen = mutableSetOf<String>()
            for (page in 1..100) {
                val result = attempt(12_000) { MusicApi.tracks(playlist, page, force = page == 1) }
                val items = result?.items.orEmpty().filter { seen.add(it.libraryKey) }
                catalog += items
                if (result == null || result.failed || !result.isLive || result.note == "网络更新失败，显示上次缓存的歌单" ||
                    (page == 100 || items.isEmpty()) && result.hasMore) {
                    incomplete++
                    break
                }
                if (!result.hasMore) {
                    if (result.total > seen.size) incomplete++
                    break
                }
            }
        }
        val (tracks, recordings) = withContext(Dispatchers.Default) {
            val distinct = catalog.distinctBy { it.libraryKey }
            distinct to distinct.groupBy(MusicRuntime::recordingKey)
        }
        if (tracks.any { !it.playableUri.startsWith("content://") })
            if (user.allowsCloudAudioSources) attempt(12_000) { MusicRuntime.remote(context).refresh() }

        val checks = coroutineScope {
            val audio = mutableMapOf<String, Deferred<AudioMatch?>>()
            val lock = Mutex()
            val sourceLock = Mutex()
            val nextIndex = AtomicInteger()
            val completed = AtomicInteger()
            val results = arrayOfNulls<LibraryTrackCheck>(tracks.size)
            // The LX engine serializes a shared WebView; keep the surrounding network,
            // cover and lyric work bounded and concurrent, and deduplicate audio probes.
            suspend fun verify(track: MusicTrack): AudioMatch? {
                val deferred = lock.withLock {
                    audio.getOrPut(track.libraryKey) {
                        async { verifyAudio(context, settings, track, sourceLock) }
                    }
                }
                return deferred.await()
            }
            // A fixed worker pool keeps other workers moving when one source is slow.
            List(minOf(8, tracks.size)) {
                async {
                    while (true) {
                        val index = nextIndex.getAndIncrement()
                        if (index >= tracks.size) break
                        val song = tracks[index]
                        results[index] = checkTrack(context, settings, song,
                            recordings[MusicRuntime.recordingKey(song)].orEmpty(), ::verify)
                        progress("已检查 ${completed.incrementAndGet()} / ${tracks.size} 首 · ${song.title}")
                    }
                }
            }.awaitAll()
            results.filterNotNull()
        }
        val duplicates = withContext(Dispatchers.Default) {
            val editableKeys = editable.mapTo(hashSetOf()) { it.libraryKey }
            findDuplicates(checks.filter { it.song.libraryKey in editableKeys })
        }
        return LibraryScan(favorites, recent, local, checks, duplicates, incomplete)
    }

    private data class AudioMatch(val track: MusicTrack, val qualityRank: Int)

    private suspend fun checkTrack(context: Context, settings: Preferences, song: MusicTrack,
                                   saved: List<MusicTrack>, verify: suspend (MusicTrack) -> AudioMatch?): LibraryTrackCheck =
        coroutineScope {
            val local = song.playableUri.startsWith("content://")
            val known = saved.filter { MusicRuntime.verifiedVersionMatch(song, it) }
            val knownKeys = known.mapTo(hashSetOf()) { it.libraryKey }
            var search: Deferred<List<MusicTrack>>? = null
            suspend fun searchAlternates(): List<MusicTrack> {
                val task = search ?: async {
                    MusicRuntime.findVerifiedAlternatives(song).filterNot { it.libraryKey in knownKeys }
                }.also { search = it }
                return task.await()
            }
            suspend fun firstCover(tracks: List<MusicTrack>): String? = tracks.firstNotNullOfOrNull { alternate ->
                attempt(8_000) { verifiedCover(alternate) }?.takeIf(String::isNotBlank)
            }
            val playable = async {
                if (local) {
                    val readable = attempt(5_000) {
                        withContext(Dispatchers.IO) {
                            val uri = Uri.parse(song.playableUri)
                            val mime = context.contentResolver.getType(uri).orEmpty()
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                val sample = ByteArray(64)
                                val bytes = input.read(sample)
                                bytes > 0 && hasAudioHeader(sample.copyOf(bytes), mime)
                            } == true
                        }
                    } == true
                    if (readable) AudioMatch(song, 0) else null
                } else verify(song) ?: attempt(55_000) {
                    known.firstNotNullOfOrNull { verify(it) } ?:
                        searchAlternates().firstNotNullOfOrNull { verify(it) }
                }
            }
            val cover = async {
                if (local) song.cover else {
                    val existing = attempt(10_000) { verifiedCover(song) }.orEmpty()
                    if (existing.isNotEmpty()) existing else attempt(35_000) {
                        firstCover(known) ?: firstCover(searchAlternates())
                    }.orEmpty().ifBlank {
                        if (settings.playerLyrics.publicMetadata) attempt(7_000) {
                            val fallback = CommunityMetadata.cover(song)
                            fallback.takeIf { it.isNotBlank() && ArtworkCache.load(it) != null }.orEmpty()
                        }.orEmpty() else ""
                    }
                }
            }
            val lyrics = async {
                if (local) LyricRepository.Match(emptyList()) else
                    attempt(65_000) {
                        LyricRepository.check(context, song, settings.lyricSource, known, ::searchAlternates)
                    } ?: LyricRepository.Match(emptyList())
            }
            val selected = playable.await()
            LibraryTrackCheck(song, selected?.track, selected?.qualityRank ?: Int.MAX_VALUE, cover.await(), lyrics.await())
        }

    private suspend fun verifiedCover(track: MusicTrack): String {
        if (SafeNet.validHttps(track.cover) && ArtworkCache.load(track.cover) != null) return track.cover
        val cover = ArtworkCache.coverFor(track.copy(cover = ""))
        return cover.takeIf { it != track.cover && SafeNet.validHttps(it) && ArtworkCache.load(it) != null }.orEmpty()
    }

    private suspend fun verifyAudio(context: Context, settings: Preferences, track: MusicTrack,
                                    sourceLock: Mutex): AudioMatch? {
        val qualities = PlaybackRecoverySession(track.libraryKey).qualities(settings.quality, settings.preferHighQuality)
        // A fresh catalog URL is a useful shortcut. Never trust that an expiring URL is still valid.
        if (!MusicRuntime.user(context).hasCustomAudioSources && !PlaybackSources.isPreview(track) && probeUrl(track.playableUri)) return AudioMatch(track, qualities.lastIndex)
        // A queued worker must not spend its source timeout waiting for another
        // worker's shared WebView. Direct URL probes, cover and lyric work stay concurrent.
        if (track.platform == Platform.NETEASE || track.platform == Platform.QISHUI) {
            for ((index, quality) in qualities.withIndex()) {
                val direct = attempt(15_000) { PlaybackSources.official(track, quality, context) }
                if (direct != null && !PlaybackSources.isPreview(direct) && probeUrl(direct.playableUri))
                    return AudioMatch(direct, index)
            }
            // Do not pass private-account platforms to the generic script engine.
            return null
        }
        if (track.platform == Platform.KUGOU) {
            val direct = attempt(15_000) { PlaybackSources.official(track, qualities.first(), context) }
            if (direct != null && !PlaybackSources.isPreview(direct) && probeUrl(direct.playableUri)) return AudioMatch(direct, 0)
        }
        return sourceLock.withLock { attempt(if (MusicRuntime.user(context).hasCustomAudioSources) 60_000 else 36_000) {
            val rejected = mutableSetOf<String>()
            for ((index, quality) in qualities.withIndex()) {
                val cached = if (MusicRuntime.user(context).hasCustomAudioSources) null else withContext(Dispatchers.IO) {
                    MusicResourceCache.cachedTrack(context, track, quality, settings.musicSource)
                }
                if (cached != null && !PlaybackSources.isPreview(cached)) return@attempt AudioMatch(cached, index)
                // Let foreground playback get the shared LX resolver first.
                while (MusicRuntime.resolving) delay(200)
                for (retry in 0..1) {
                    val source = attempt(if (MusicRuntime.user(context).hasCustomAudioSources) 50_000 else 9_000) {
                        MusicRuntime.sources(context).resolve(track.copy(playableUri = ""), quality, rejected)
                    } ?: break
                    if (!PlaybackSources.isPreview(source) && probeUrl(source.playableUri)) return@attempt AudioMatch(source, index)
                    rejected += source.playableUri
                }
            }
            null
        } }
    }

    private suspend fun probeUrl(url: String): Boolean {
        if (!SafeNet.validAudio(url)) return false
        val address = url.toHttpUrlOrNull() ?: return false
        InteractionNetworkGate.awaitIdle()
        return suspendCancellableCoroutine { continuation ->
            // Match Media3's initial GET, then close after reading the media signature.
            val request = Request.Builder().url(address)
                .header("User-Agent", SourceTransport.MEDIA_USER_AGENT)
                .header("Accept", "*/*").build()
            val call = SourceTransport.client(4_000, 5_000, redirects = true)
                .newBuilder().callTimeout(7, TimeUnit.SECONDS).build().newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { continuation.resume(false) }
                override fun onResponse(call: Call, response: Response) {
                    val usable = response.use {
                        try {
                            val body = it.body ?: return@use false
                            if (!it.isSuccessful) return@use false
                            val source = body.source()
                            source.request(64)
                            val signature = source.readByteArray(minOf(64L, source.buffer.size))
                            hasAudioHeader(signature, it.header("Content-Type").orEmpty())
                        } catch (_: IOException) { false }
                    }
                    continuation.resume(usable)
                }
            })
        }
    }

    /** Inspect the response body as well as the MIME type. Providers can return HTML or JSON with HTTP 200. */
    internal fun hasAudioHeader(bytes: ByteArray, mime: String): Boolean {
        if (bytes.size < 4) return false
        val head = bytes.toString(Charsets.ISO_8859_1)
        val text = bytes.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        if (text.startsWith("#EXTM3U")) return true
        if (text.startsWith('<') || text.startsWith('{') || text.startsWith('[')) return false
        if (head.startsWith("ID3") || head.startsWith("fLaC") || head.startsWith("OggS") ||
            head.startsWith("#!AMR") || head.startsWith("RIFF") && head.startsWith("WAVE", 8) ||
            head.startsWith("FORM") && (head.startsWith("AIFF", 8) || head.startsWith("AIFC", 8)) ||
            head.startsWith("ftyp", 4)) return true
        if (bytes[0].toInt() and 255 == 255 && bytes[1].toInt() and 224 == 224) return true
        return mime.startsWith("audio/", ignoreCase = true) &&
            bytes.any { byte -> byte.toInt().let { it < 0 || it in 0..31 && it != 9 && it != 10 && it != 13 } }
    }

    internal fun findDuplicates(checks: List<LibraryTrackCheck>): List<LibraryDuplicate> =
        checks.groupBy { MusicRuntime.recordingKey(it.song) }.values.flatMap { matches ->
            val groups = mutableListOf<MutableList<LibraryTrackCheck>>()
            for (match in matches) {
                // Check every pair to keep a chain of close durations from mixing versions.
                val group = groups.firstOrNull { group -> group.all {
                    MusicRuntime.verifiedVersionMatch(it.song, match.song) &&
                        MusicRuntime.verifiedVersionMatch(match.song, it.song)
                } }
                if (group != null) group.add(match) else groups.add(mutableListOf(match))
            }
            groups.mapNotNull { group ->
                if (group.size < 2) return@mapNotNull null
                val keep = group.filter { it.playable != null }.minWithOrNull(
                    compareBy<LibraryTrackCheck> { it.playable?.sameSong(it.song) != true }
                        .thenBy { it.qualityRank }
                        .thenByDescending { it.cover.isNotBlank() }
                        .thenByDescending { it.lyrics.lines.any(LyricLine::hasTimedWords) }
                        .thenByDescending { it.lyrics.lines.isNotEmpty() }
                ) ?: return@mapNotNull null
                LibraryDuplicate(group.map { it.song }, keep)
            }
        }

    private suspend fun <T> attempt(timeout: Long, block: suspend () -> T): T? =
        try { withTimeoutOrNull(timeout) { block() } }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
}
