package com.apple.android.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import android.net.ConnectivityManager
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.TimeoutCancellationException
import java.util.Locale

/** Process-scoped runtime: survives Activity rotation and responds to MediaSession controls. */
object MusicRuntime {
    internal var appContext: Context? = null
        private set
    private var desktop: DesktopLyricsOverlay? = null
    @Synchronized fun desktopLyrics(context: Context): DesktopLyricsOverlay =
        desktop ?: DesktopLyricsOverlay(context.applicationContext).also { desktop = it }
    fun onAudioFocusPreferenceChanged() { audio?.updateAudioFocusPreference() }
    fun onBluetoothDisconnectPreferenceChanged() { audio?.updateBluetoothDisconnectListener() }
    fun onNextTrackSettingsChanged() { audio?.updateNextTrackSettings() }
    private var data: UserData? = null
    private var audio: AudioPlayer? = null
    private var cloud: RemoteSources? = null
    private var engine: UserApiEngine? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var request: Job? = null
    private var backgroundWarmup: Job? = null
    // Service-only process starts must not assume a foreground Activity exists.
    var isForeground by mutableStateOf(false)
        private set

    fun onForegroundChanged(context: Context, foreground: Boolean) {
        isForeground = foreground
        backgroundWarmup?.cancel()
        backgroundWarmup = null
        if (!foreground) backgroundWarmup = scope.launch {
            delay(1000) // Skip short notifications/activity transitions.
            if (isForeground) return@launch
            val app = context.applicationContext
            // Backgrounding a failed or incomplete startup must not construct Media3
            // or start a second copy of the initialization path.
            val music = audio ?: return@launch
            val connection = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@launch
            val power = app.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@launch
            val unmetered = runCatching { !connection.isActiveNetworkMetered }.getOrDefault(false)
            if (!unmetered || power.isPowerSaveMode) return@launch
            // Cloud source index and adjacent cover assets are not fetched on the visible UI thread.
            remote(app).refresh()
            if (isForeground) return@launch
            val candidates = (listOfNotNull(music.track) + music.upcoming().take(1))
                .distinctBy { "${it.platform.key}:${it.id}" }
            for (song in candidates) {
                if (isForeground) break
                if (song.cover.isNotBlank()) ArtworkCache.load(song.cover)
                if (music.userAllowsPreload() && (song.playableUri.startsWith("content://") ||
                    NextTrackPolicy.canPreload(app, user(app).settings.preloadOnMetered)))
                    MusicResourceCache.prefetch(app, song.playableUri, user(app).settings.preloadOnMetered)
            }
        }
    }
    private var requestGeneration = 0L
    private var activeSession: PlaybackRecoverySession? = null
    private var preferredOrigin: MusicTrack? = null
    private var pendingPreferred: Pair<MusicTrack, MusicTrack>? = null

    var resolving by mutableStateOf(false)
        private set

    // A graphics-driver crash cannot be caught in-process; an unfinished session
    // locks the next launch to Glasmio's non-sampling material until manual retry.
    var glassCompatibilityFallback by mutableStateOf(false)
    var glassStartupReady by mutableStateOf(false)
    var couiBlurReady by mutableStateOf(false)
    var couiCompatibilityFallback by mutableStateOf(false)
    // Startup animation/first-screen faults are independent of the glass render guard.
    var startupCompatibilityFallback by mutableStateOf(false)
    var startupEmergencyMode by mutableStateOf(false)

    fun preselectCurrentService(context: Context) {
        if (!user(context).settings.autoSelectCurrentService) return
        scope.launch(Dispatchers.IO) { runCatching { CurrentMusicServices.selectBestServer(context.applicationContext) } }
    }

    /** Avoid first-use Media3 construction from Activity lifecycle callbacks. */
    fun syncExistingPlayerVolume() { runCatching { audio?.syncVolume() } }
    fun persistExistingPlayerProgress() { runCatching { audio?.persistExitProgress() } }

    // Keep a service-retained UserData in sync without constructing the player at startup.
    private var couiLaunchInitialized = false

    @Synchronized internal fun restoreCouiBlurForLaunch(context: Context, freshActivity: Boolean) {
        if (!freshActivity && couiLaunchInitialized) return
        couiLaunchInitialized = true
        val existing = data
        if (existing != null) existing.restoreCouiBlurForLaunch()
        else context.applicationContext.getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
            .edit().putBoolean("couiBlurEnabled", true).apply()
    }

    @Synchronized fun user(context: Context): UserData =
        data ?: UserData(context.applicationContext).also { data = it; appContext = context.applicationContext }

    @Synchronized fun remote(context: Context): RemoteSources =
        cloud ?: RemoteSources(context.applicationContext).also { cloud = it }

    @Synchronized fun sources(context: Context): UserApiEngine =
        engine ?: UserApiEngine(context.applicationContext, remote(context), user(context))
            .also { engine = it }

    @Synchronized fun player(context: Context): AudioPlayer =
        (audio ?: AudioPlayer(context.applicationContext, user(context)).also { audio = it })
            .apply {
                onTrackRequest = { song -> playOrResolve(context.applicationContext, song) }
                onResolveNextTrack = { song -> resolveForNextTrack(context.applicationContext, song) }
                onTransitionPromoted = { song ->
                    // A dual-player transition changes the business track without a new playOrResolve.
                    requestGeneration++
                    request?.cancel(); request = null
                    activeSession = PlaybackRecoverySession("${song.platform.key}:${song.id}")
                    preferredOrigin = null; pendingPreferred = null
                    resolving = false
                }
                onPlaybackReady = { ready ->
                    pendingPreferred?.let { (origin, candidate) ->
                        if (candidate.sameSong(ready)) user(context).rememberPreferredSource(origin, candidate)
                        pendingPreferred = null
                    }
                }
                onRemotePlaybackFailure = { failed, diagnostic ->
                    // Only the currently selected track may continue a recovery chain.
                    // A newer selection invalidates all previous callbacks and coroutines.
                    val session = activeSession
                    if (session != null && session.trackKey == "${failed.platform.key}:${failed.id}") {
                        if (session.rejectFailedStream(failed.playableUri, position)) {
                            showMessage("$diagnostic；正在刷新播放链接并尝试其他已配置音源…")
                            resolveInternal(context.applicationContext,
                                failed.copy(playableUri = ""), session)
                        } else {
                            showMessage("$diagnostic；已达到有限重试次数或音源重复返回失效链接，请检查音源服务")
                        }
                    }
                }
            }

    /** Background resolver shares CurrentMusicX's one-next-track policy and existing LX sources.
     * Do not mutate playback state, queue, recovery sessions or a user's source priority. */
    private suspend fun resolveForNextTrack(context: Context, song: MusicTrack): MusicTrack? {
        if (song.playableUri.startsWith("content://") || SafeNet.validAudio(song.playableUri)) return song
        if (!NextTrackPolicy.canPreload(context, user(context).settings.preloadOnMetered)) return null
        InteractionNetworkGate.awaitIdle()
        val pref = user(context).settings
        if (pref.musicSource == "Current平台直连" && song.platform == Platform.NETEASE) {
            for (quality in listOf(pref.quality, "320K", "128K").distinct()) {
                try { return CurrentMusicServices.resolveNetEase(song, quality) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Try the next available source. */ }
            }
        }
        try {
            if (remote(context).sourceUrls.isEmpty()) remote(context).refresh()
            for (quality in listOf(pref.quality, "320K", "128K").distinct()) {
                try {
                    sources(context).resolve(song.copy(playableUri = ""), quality)?.let { return it }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Never let a speculative lookup interrupt playback. */ }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { }
        return null
    }

    private var queueFill: Job? = null
    internal fun completePlaylistQueue(context: Context, collection: MusicCollection, loaded: ResultPage<MusicTrack>) {
        val music = player(context)
        val generation = music.queueGeneration
        queueFill?.cancel()
        if (!loaded.hasMore) return
        queueFill = scope.launch {
            var current = loaded
            var retries = 0
            while (current.hasMore && current.page < 100 && music.queueGeneration == generation) {
                while (resolving && music.queueGeneration == generation) delay(250)
                if (music.queueGeneration != generation) break
                val next = MusicApi.tracks(collection, current.page + 1)
                if (music.queueGeneration != generation) break
                if (next.failed || (!next.isLive && next.note.isNotBlank())) {
                    if (++retries > 2) break
                    delay(1500L * retries)
                    continue
                }
                retries = 0
                val merged = current.appendPage(next) { "${it.platform.key}:${it.id}" }
                music.extendQueue(next.items)
                if (merged.page <= current.page || merged.items.size <= current.items.size) break
                current = merged
                delay(100)
            }
        }
    }

    fun playOrResolve(context: Context, song: MusicTrack) {
        // Successful verified fallback is user-owned persistent data; try that platform
        // *first* on future plays, without replaying any old expiring HTTPS URL.
        val preferred = user(context).preferredFor(song)?.takeIf { verifiedVersionMatch(song, it) }
        val selected = preferred ?: song
        preferredOrigin = song
        pendingPreferred = null
        val session = PlaybackRecoverySession("${selected.platform.key}:${selected.id}")
        activeSession = session
        resolveInternal(context.applicationContext, selected, session)
    }

    private fun resolveInternal(context: Context, song: MusicTrack, session: PlaybackRecoverySession) {
        val app = context.applicationContext
        val music = player(app)
        val origin = preferredOrigin ?: song
        requestGeneration++
        val generation = requestGeneration
        request?.cancel()
        request = null
        if (song.playableUri.isNotBlank()) {
            resolving = false
            if (music.play(song, queueOrigin = origin)) return // Existing local files or previously cached online links.
            if (song.playableUri.startsWith("content://")) return
            // A malformed/stale saved HTTPS link must not prevent a fresh LX URL lookup.
            session.rejectFailedStream(song.playableUri, 0)
        }
        resolving = true
        request = scope.launch {
            try {
                withTimeout(120_000L) {
                val settings = user(app).settings
                val cached = withContext(Dispatchers.IO) {
                    MusicResourceCache.cachedTrack(app, song, settings.quality, settings.musicSource)
                }
                if (cached != null && cached.playableUri !in session.rejectedUrls &&
                    music.play(cached, session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin)) return@withTimeout
                val remote = remote(app)
                var failure = remote.lastRefreshIssue.ifBlank { "音源没有返回有效的播放链接" }
                var sourceIndexChecked = remote.sourceUrls.isNotEmpty()
                suspend fun resolveNailong(candidate: MusicTrack, quality: String): MusicTrack? {
                    if (!sourceIndexChecked) {
                        // Try an explicit user source without blocking on a down cloud index.
                        // If that source fails, the bounded stale-index retry below fetches it.
                        if (user(app).customScriptUrls.isEmpty() &&
                            session.shouldRefreshIndex(remote.sourceUrls.isEmpty())) remote.refresh()
                        sourceIndexChecked = true
                    }
                    return withTimeoutOrNull(12_000L) { sources(app).resolve(candidate.copy(playableUri = ""), quality, session.rejectedUrls) }
                }
                for (quality in session.qualities(user(app).settings.quality)) {
                    if (user(app).settings.musicSource == "Current平台直连" && song.platform == Platform.NETEASE) {
                        try {
                            val current = CurrentMusicServices.resolveNetEase(song, quality)
                            if (requestGeneration != generation || activeSession !== session) return@withTimeout
                            if (current.playableUri !in session.rejectedUrls &&
                                music.play(current, session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin)) return@withTimeout
                            failure = music.message.ifBlank { "Current 平台直连音源不可用" }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (error: Exception) { failure = error.message.orEmpty().take(190) }
                    }
                    try {
                        val resolved = resolveNailong(song, quality)
                        if (resolved != null) {
                            if (requestGeneration != generation || activeSession !== session) return@withTimeout
                            if (music.play(resolved, session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin)) return@withTimeout
                            failure = music.message
                            if (!session.rejectFailedStream(resolved.playableUri, music.position)) break
                        }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) { failure = error.message.orEmpty().take(190) }
                }
                // LX refreshes stale media URLs before giving up. A cached cloud
                // source index can also become outdated without any CDN playback
                // failure; refresh it ONCE after source resolution itself fails.
                if (requestGeneration == generation && activeSession === session &&
                    session.shouldRefreshIndex(indexIsEmpty = true)) {
                    val oldUrls = remote.sourceUrls
                    if (remote.refresh() && remote.sourceUrls != oldUrls) {
                        for (quality in session.qualities(user(app).settings.quality).take(1)) {
                            try {
                                val resolved = withTimeoutOrNull(12_000L) { sources(app).resolve(song.copy(playableUri = ""),
                                    quality, session.rejectedUrls) }
                                if (resolved != null) {
                                    if (requestGeneration != generation || activeSession !== session) return@withTimeout
                                    if (music.play(resolved, session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin))
                                        return@withTimeout
                                    failure = music.message
                                    if (!session.rejectFailedStream(resolved.playableUri, music.position)) break
                                }
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (error: Exception) { failure = error.message.orEmpty().take(190) }
                        }
                    } else if (remote.sourceUrls.isEmpty()) {
                        failure = remote.lastRefreshIssue.ifBlank { "服务器没有可用的音源脚本" }
                    }
                }
                if (requestGeneration == generation && activeSession === session &&
                    session.beginCrossPlatformFallback()) {
                    music.showMessage("原平台音源暂不可用，正在核对其他平台的歌手与时长…")
                    val alternatives = findVerifiedAlternatives(origin, song)
                    if (alternatives.isEmpty()) failure = "$failure；未找到歌名、歌手及有效时长均匹配的其他平台版本"
                    for (alternative in alternatives) {
                        if (requestGeneration != generation || activeSession !== session) return@withTimeout
                        var alternativeFailure = "没有返回可播放链接"
                        for (quality in session.qualities(user(app).settings.quality)) {
                            try {
                                val resolved = withTimeoutOrNull(12_000L) {
                                    resolveNailong(alternative, quality)
                                } ?: continue
                                if (requestGeneration != generation || activeSession !== session) return@withTimeout
                                session.adoptAlternative(alternative)
                                pendingPreferred = if (alternative.platform != origin.platform) origin to alternative else null
                                if (music.play(resolved, session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin)) {
                                    music.showMessage("已按歌名、歌手和时长匹配到${alternative.platform.title}版本")
                                    return@withTimeout
                                }
                                pendingPreferred = null
                                alternativeFailure = music.message
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (error: Exception) { alternativeFailure = error.message.orEmpty().take(160) }
                        }
                        failure = "已匹配${alternative.platform.title}的${alternative.artist}版本，但解析失败：$alternativeFailure"
                    }
                }
                if (requestGeneration == generation && activeSession === session)
                    music.showMessage("音源解析未成功：$failure。请检查云端音源清单、有效的公网 HTTPS 音源脚本和播放授权")
                }
            } catch (timeout: TimeoutCancellationException) {
                if (requestGeneration == generation && activeSession === session)
                    music.showMessage("音源解析已达到总时限，请检查网络或音源后重试")
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                if (requestGeneration == generation && activeSession === session)
                    music.showMessage("音源解析失败：${error.message?.take(160) ?: "请检查音源和网络"}")
            } finally {
                // A cancelled previous lookup must never clear a newer song's loading state.
                if (requestGeneration == generation) {
                    resolving = false
                    request = null
                }
            }
        }
    }

    private fun normalizeMatchText(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("[\\s\\p{Punct}，。！？…·・、：；“”‘’（）【】《》〈〉—]+"), "")

    private fun normalizedArtists(value: String): List<String> = value
        .split(Regex("(?i)\\s*(?:、|,|，|/|&|\\+|;|；|\\||\\bfeat\\.?\\b|\\bft\\.?\\b)\\s*"))
        .map(::normalizeMatchText).filter(String::isNotBlank).distinct().sorted()

    private fun verifiedVersionMatch(original: MusicTrack, candidate: MusicTrack): Boolean {
        if (candidate.platform == original.platform || normalizeMatchText(original.title).isBlank() ||
            normalizeMatchText(original.title) != normalizeMatchText(candidate.title)) return false
        val originalArtists = normalizedArtists(original.artist)
        val candidateArtists = normalizedArtists(candidate.artist)
        if (originalArtists.isEmpty() || originalArtists != candidateArtists) return false
        if (original.duration <= 0 || candidate.duration <= 0) return false
        val tolerance = maxOf(2500L, (original.duration * 0.03).toLong())
        if (kotlin.math.abs(original.duration - candidate.duration) > tolerance) return false
        val versionWords = listOf("live", "现场", "伴奏", "instrumental", "karaoke", "remix", "重制", "remaster", "acoustic", "纯音乐")
        fun versionTags(track: MusicTrack): Set<String> {
            val album = runCatching { org.json.JSONObject(track.extra).optString("albumName") }.getOrDefault("")
            val text = (track.title + " " + album).lowercase(Locale.ROOT)
            return versionWords.filter { it in text }.toSet()
        }
        return versionTags(original) == versionTags(candidate)
    }

    internal suspend fun findVerifiedAlternatives(original: MusicTrack, attempted: MusicTrack = original): List<MusicTrack> {
        val matches = mutableListOf<MusicTrack>()
        // A remembered alternate may be stale. Always allow the original source again.
        if (!attempted.sameSong(original)) matches.add(original.copy(playableUri = ""))
        for (platform in Platform.entries.filterNot { it == original.platform || it == attempted.platform }) {
            try {
                val candidates = withTimeoutOrNull(6_000L) {
                    MusicApi.search(platform, "${original.title} ${original.artist}", 1).items
                }.orEmpty()
                matches += candidates.filter { verifiedVersionMatch(original, it) }.take(2)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* A failed catalog endpoint must not stop remaining providers. */ }
        }
        return matches.distinctBy { "${it.platform.key}:${it.id}" }.take(8)
    }

}
