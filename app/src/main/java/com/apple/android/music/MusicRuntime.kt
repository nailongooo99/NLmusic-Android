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
import java.util.Locale

/** Process-scoped runtime: survives Activity rotation and responds to MediaSession controls. */
object MusicRuntime {
    internal var appContext: Context? = null
        private set
    private var desktop: DesktopLyricsOverlay? = null
    @Synchronized fun desktopLyrics(context: Context): DesktopLyricsOverlay =
        desktop ?: DesktopLyricsOverlay(context.applicationContext).also { desktop = it }
    fun onAudioFocusPreferenceChanged() { audio?.updateAudioFocusPreference() }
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
            val connection = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val unmetered = runCatching { !connection.isActiveNetworkMetered }.getOrDefault(false)
            if (!unmetered || power.isPowerSaveMode) return@launch
            // Cloud source index and adjacent cover assets are not fetched on the visible UI thread.
            remote(app).refresh()
            if (isForeground) return@launch
            val music = player(app)
            val candidates = (listOfNotNull(music.track) + music.upcoming().take(1))
                .distinctBy { "${it.platform.key}:${it.id}" }
            for (song in candidates) {
                if (isForeground) break
                if (song.cover.isNotBlank()) ArtworkCache.load(song.cover)
                MusicResourceCache.prefetch(app, song.playableUri)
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
    // Startup animation/first-screen faults are independent of the glass render guard.
    var startupCompatibilityFallback by mutableStateOf(false)
    var startupEmergencyMode by mutableStateOf(false)

    /** Avoid first-use Media3 construction from Activity lifecycle callbacks. */
    fun syncExistingPlayerVolume() { runCatching { audio?.syncVolume() } }
    fun persistExistingPlayerProgress() { runCatching { audio?.persistExitProgress() } }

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

    fun playOrResolve(context: Context, song: MusicTrack) {
        // Successful verified fallback is user-owned persistent data; try that platform
        // *first* on future plays, without replaying any old expiring HTTPS URL.
        val preferred = user(context).preferredFor(song)
        val selected = preferred ?: song
        preferredOrigin = song.takeIf { preferred != null }
        pendingPreferred = null
        val session = PlaybackRecoverySession("${selected.platform.key}:${selected.id}")
        activeSession = session
        resolveInternal(context.applicationContext, selected, session)
    }

    private fun resolveInternal(context: Context, song: MusicTrack, session: PlaybackRecoverySession) {
        val app = context.applicationContext
        val music = player(app)
        requestGeneration++
        val generation = requestGeneration
        request?.cancel()
        request = null
        if (song.playableUri.isNotBlank()) {
            resolving = false
            if (music.play(song)) return // Existing local files or previously cached online links.
            if (song.playableUri.startsWith("content://")) return
            // A malformed/stale saved HTTPS link must not prevent a fresh LX URL lookup.
            session.rejectFailedStream(song.playableUri, 0)
        }
        resolving = true
        request = scope.launch {
            try {
                val remote = remote(app)
                if (session.shouldRefreshIndex(remote.sourceUrls.isEmpty())) remote.refresh()
                var failure = remote.lastRefreshIssue.ifBlank { "音源没有返回有效的播放链接" }
                for (quality in session.qualities(user(app).settings.quality)) {
                    try {
                        val resolved = sources(app).resolve(song.copy(playableUri = ""), quality,
                            session.rejectedUrls)
                        if (resolved != null) {
                            if (requestGeneration != generation || activeSession !== session) return@launch
                            if (music.play(resolved, session.resumePositionMs.takeIf { it > 0 })) return@launch
                            failure = music.message
                            if (!session.rejectFailedStream(resolved.playableUri, music.position)) break
                        }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) { failure = error.message.orEmpty().take(190) }
                }
                if (requestGeneration == generation && activeSession === session &&
                    session.beginCrossPlatformFallback()) {
                    music.showMessage("原平台音源暂不可用，正在核对其他平台的歌手与时长…")
                    val alternative = findVerifiedAlternative(song)
                    if (alternative != null && requestGeneration == generation && activeSession === session) {
                        session.adoptAlternative(alternative)
                        music.replaceQueueTrack(song, alternative)
                        var alternativeFailure = "没有返回可播放链接"
                        for (quality in session.qualities(user(app).settings.quality)) {
                            try {
                                val resolved = sources(app).resolve(alternative.copy(playableUri = ""), quality)
                                if (resolved != null) {
                                    if (requestGeneration != generation || activeSession !== session) return@launch
                                    pendingPreferred = (preferredOrigin ?: song) to alternative
                                    if (music.play(resolved, session.resumePositionMs.takeIf { it > 0 })) {
                                        music.showMessage("已按歌名、歌手和时长匹配到${alternative.platform.title}版本")
                                        return@launch
                                    }
                                    pendingPreferred = null
                                    alternativeFailure = music.message
                                }
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (error: Exception) { alternativeFailure = error.message.orEmpty().take(160) }
                        }
                        failure = "已匹配${alternative.platform.title}的${alternative.artist}版本，但解析失败：$alternativeFailure"
                    } else {
                        failure = "$failure；未找到歌名、歌手及可用时长均匹配的其他平台版本"
                    }
                }
                if (requestGeneration == generation && activeSession === session)
                    music.showMessage("音源解析未成功：$failure。请检查云端音源清单、有效 HTTPS 脚本和播放授权")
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
        if (original.duration > 0 && candidate.duration > 0) {
            val tolerance = maxOf(2500L, (original.duration * 0.03).toLong())
            if (kotlin.math.abs(original.duration - candidate.duration) > tolerance) return false
        }
        return true
    }

    private suspend fun findVerifiedAlternative(original: MusicTrack): MusicTrack? {
        for (platform in Platform.entries.filterNot { it == original.platform }) {
            try {
                val candidates = MusicApi.search(platform, original.title, 1).items
                candidates.firstOrNull { verifiedVersionMatch(original, it) }?.let { return it }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* A failed catalog endpoint must not stop the remaining providers. */ }
        }
        return null
    }

}
