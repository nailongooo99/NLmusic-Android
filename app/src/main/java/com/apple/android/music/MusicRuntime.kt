package com.apple.android.music

import org.json.JSONObject

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.async
import android.net.ConnectivityManager
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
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
    fun onPreviewPreferenceChanged() {
        val music = audio ?: return
        val context = appContext ?: return
        if (music.disallowedPreview() && (music.playing || music.buffering)) {
            val origin = music.queueOriginTrack ?: return
            music.pause()
            selectSong(context, origin)
        }
    }
    internal fun onAccountSessionChanged(provider: MusicAccountProvider) {
        cancelSourceInspection()
        PlaybackTaskPriority.preempt()
        // All pending resolutions may depend on provider sessions, including alternative sources.
        cancelPendingPlaybackForSleep()
        pendingRequestKey = null
        queueFill?.cancel(); queueFill = null
        data?.brushFeedMemory?.clear()
        val platform = when (provider) {
            MusicAccountProvider.NETEASE -> Platform.NETEASE
            MusicAccountProvider.QQ -> Platform.QQ
            MusicAccountProvider.KUGOU -> Platform.KUGOU
            MusicAccountProvider.QISHUI -> Platform.QISHUI
        }
        audio?.invalidateAccountPlayback(platform)
    }
    fun onSourceRunPolicyChanged() {
        cancelSourceInspection()
        PlaybackTaskPriority.preempt()
        FailedAudioAddresses.clear()
        if (resolving) {
            requestGeneration++
            request?.cancel(); request = null
            previewJob?.cancel(); previewJob = null
            previewRecovery?.complete = true
            resolving = false
            ListenSave.resumeAfterPlayback()
            audio?.showMessage("音源运行逻辑已更新，请重新选择歌曲")
        }
        audio?.updateNextTrackSettings()
    }
    private var data: UserData? = null
    private var audio: AudioPlayer? = null
    private var cloud: RemoteSources? = null
    private var engine: UserApiEngine? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var request: Job? = null
    var resolutionPhase by mutableStateOf("正在获取音源")
        private set
    internal fun reportResolutionPhase(track: MusicTrack, phase: String) {
        scope.launch {
            if (resolving && pendingRequestKey == track.libraryKey) {
                resolutionPhase = when {
                    phase.contains("检测") || phase.contains("校验") || phase.contains("质量") -> "正在检测音质与媒体地址"
                    phase.contains("备用") -> "正在尝试备用线路"
                    else -> "正在获取音源 · $phase"
                }
            }
        }
    }
    private var pendingRequestKey by mutableStateOf<String?>(null)
    internal fun isResolvingTrack(song: MusicTrack): Boolean = resolving && pendingRequestKey == song.libraryKey
    internal fun correlationFor(song: MusicTrack): String? =
        requestGeneration.toString().takeIf { isResolvingTrack(song) }
    private var lastDuplicateNoticeAt = 0L
    private var backgroundWarmup: Job? = null
    private var startupCloudRefresh: Job? = null
    private var networkSampler: Job? = null
    /** Once per process launch; do not block first paint or refresh on every recomposition. */
    fun refreshCloudAtStartup(context: Context) {
        if (startupCloudRefresh != null) return
        val app = context.applicationContext
        startupCloudRefresh = scope.launch {
            val remote = remote(app)
            remote.refresh(interactive = true, force = true)
        }
    }
    // Service-only process starts must not assume a foreground Activity exists.
    var isForeground by mutableStateOf(false)
        private set

    fun onForegroundChanged(context: Context, foreground: Boolean) {
        isForeground = foreground
        val appContext = context.applicationContext
        if (networkSampler?.isActive != true) networkSampler = scope.launch(Dispatchers.IO) {
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                runCatching { NetworkTrafficLedger.sample(appContext) }
                delay(15_000)
            }
        }
        if (!foreground) data?.takeIf { it.dataLoaded }?.globalBackup?.onBackground()
        RuntimeLog.event("lifecycle", "foreground=$foreground")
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
            if (user(app).allowsCloudAudioSources) remote(app).refresh()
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
    internal fun cancelPendingPlaybackForSleep() {
        backgroundWarmup?.cancel(); backgroundWarmup = null
        requestGeneration++
        request?.cancel(); request = null
        previewJob?.cancel(); previewJob = null
        previewRecovery?.complete = true
        activeSession = null
        pendingPreferred = null
        resolving = false
        ListenSave.resumeAfterPlayback()
    }
    private var requestGeneration = 0L
    private var activeSession: PlaybackRecoverySession? = null
    private var preferredOrigin: MusicTrack? = null
    private var pendingPreferred: Pair<MusicTrack, MusicTrack>? = null
    private class PreviewRecovery(val origin: MusicTrack) {
        val tried = linkedSetOf<Platform>()
        var firstSample: MusicTrack? = null
        var firstSampleSixSeconds = false
        var candidate: MusicTrack? = null
        var complete = false
        var attempt = 0L
    }
    private var previewRecovery: PreviewRecovery? = null
    private var previewJob: Job? = null

    private fun resetPreview(origin: MusicTrack) {
        previewJob?.cancel(); previewJob = null
        previewRecovery = PreviewRecovery(origin)
    }


    var resolving by mutableStateOf(false)
        private set

    // A graphics-driver crash cannot be caught in-process; an unfinished session
    // locks the next launch to Glasmio's non-sampling material until manual retry.
    var glassCompatibilityFallback by mutableStateOf(false)
    var glassStartupReady by mutableStateOf(false)
    var couiBlurReady by mutableStateOf(false)
    var couiCompatibilityFallback by mutableStateOf(false)
    var couiRetryBlocked by mutableStateOf(false)
    // Startup animation/first-screen faults are independent of the glass render guard.
    var startupCompatibilityFallback by mutableStateOf(false)
    var startupEmergencyMode by mutableStateOf(false)

    fun preselectCurrentService(context: Context) {
        scope.launch(Dispatchers.IO) { runCatching { CurrentMusicServices.selectBestServer(context.applicationContext) } }
    }

    internal fun pauseForLibraryRestore() {
        cancelPendingPlaybackForSleep()
        audio?.cancelSpeculativeSourceLookup()
        audio?.pause()
    }

    /** Avoid first-use Media3 construction from Activity lifecycle callbacks. */
    fun persistExistingPlayerProgress() { runCatching { audio?.persistExitProgress() } }

    @Synchronized fun user(context: Context): UserData =
        data ?: UserData(context.applicationContext).also { data = it; appContext = context.applicationContext }

    @Synchronized fun remote(context: Context): RemoteSources =
        cloud ?: RemoteSources(context.applicationContext).also { cloud = it }

    @Synchronized fun sources(context: Context): UserApiEngine =
        engine ?: UserApiEngine(context.applicationContext, remote(context), user(context))
            .also { engine = it }

    @Synchronized fun player(context: Context): AudioPlayer =
        (audio ?: AudioPlayer(context.applicationContext, user(context)).also {
            audio = it
            PlaybackNetwork.observe(context) { audio?.updateNextTrackSettings() }
        })
            .apply {
                onTrackRequest = { song, validated -> playOrResolve(context.applicationContext, song, validated) }
                onResolveNextTrack = { song -> resolveForNextTrack(context.applicationContext, song) }
                onTransitionPromoted = { song ->
                    // A dual-player transition changes the business track without a new playOrResolve.
                    requestGeneration++
                    request?.cancel(); request = null
                    activeSession = PlaybackRecoverySession("${song.platform.key}:${song.id}")
                    preferredOrigin = null; pendingPreferred = null
                    resetPreview(song)
                    resolving = false
                    ListenSave.resumeAfterPlayback()
                }
                onPreviewReady = onPreviewReady@{ ready, actual ->
                    if (request?.isActive == true && pendingRequestKey != ready.libraryKey &&
                        activeSession?.trackKey != ready.libraryKey) return@onPreviewReady false
                    val preview = previewRecovery
                    val catalogDuration = maxOf(ready.duration, preview?.origin?.duration ?: 0L)
                    val sixSeconds = PreviewDurationPolicy.isSixSecond(actual, catalogDuration)
                    val knownPreview = PlaybackSources.isPreview(ready) || PreviewDurationPolicy.isPreview(actual, catalogDuration)
                    val allow = user(context).settings.allowPreviewPlayback
                    // Once the bounded six-second recovery is exhausted, allow the already
                    // available sample to play. Explicit provider previews still obey settings.
                    if (preview?.complete == true && knownPreview && allow) return@onPreviewReady false
                    if (PlaybackSources.isPreview(ready) && !allow) {
                        showMessage("平台仅提供试听，当前设置不允许试听")
                        return@onPreviewReady true
                    }
                    if (knownPreview && allow && PlaybackSources.isPreview(ready)) {
                        showMessage("${ready.platform.title} · 平台试听")
                        return@onPreviewReady false
                    }
                    if (preview != null && !preview.complete &&
                        activeSession?.trackKey == "${ready.platform.key}:${ready.id}" &&
                        knownPreview && SafeNet.validAudio(ready.playableUri)) {
                        if (preview.firstSample?.playableUri == ready.playableUri && preview.candidate == null && previewJob?.isActive == true) return@onPreviewReady true
                        if (preview.firstSample == null) {
                            preview.firstSample = ready
                            preview.firstSampleSixSeconds = sixSeconds
                        }
                        preview.tried.add(ready.platform)
                        preview.candidate = null
                        pendingPreferred = null
                        tryAnotherPreviewPlatform(context.applicationContext, this, preview)
                        true
                    } else if (!allow && knownPreview) {
                        showMessage("当前设置不允许试听片段，请重新选择可用音源")
                        true
                    } else false
                }
                onPreviewInterrupted = {
                    // An explicit play/pause during a lookup must not start a new stream behind the user's back.
                    if (request?.isActive == true) {
                        requestGeneration++
                        request?.cancel()
                        request = null
                        pendingRequestKey = null
                        activeSession = null
                        pendingPreferred = null
                        resolving = false
                        ListenSave.resumeAfterPlayback()
                    }
                    previewRecovery?.let { if (it.firstSample != null && !it.complete) it.complete = true }
                    if (previewJob != null) { previewJob?.cancel(); previewJob = null; resolving = false }
                }
                onPlaybackReady = onPlaybackReady@{ ready ->
                    failedQueueKeys.clear()
                    val isSample = PlaybackSources.isPreview(ready) || PreviewDurationPolicy.isPreview(duration.toLong(),
                        maxOf(ready.duration, queueOriginTrack?.duration ?: 0L))
                    if (isSample) {
                        pendingPreferred = null
                        previewRecovery?.complete = true
                        return@onPlaybackReady
                    }
                    previewRecovery?.let { preview ->
                        if (preview.firstSample != null && !preview.complete && preview.candidate?.sameSong(ready) == true) {
                            preview.complete = true
                            preview.candidate = null
                            if (preview.origin.platform != ready.platform)
                                user(context).rememberPreferredSource(preview.origin, ready)
                            showMessage("已匹配${ready.platform.title}的可用播放版本")
                        }
                    }
                    pendingPreferred?.let { (origin, candidate) ->
                        if (candidate.sameSong(ready)) user(context).rememberPreferredSource(origin, candidate)
                        pendingPreferred = null
                    }
                }
                onRemotePlaybackFailure = { failed, diagnostic ->
                    // Only the currently selected track may continue a recovery chain.
                    // A newer selection invalidates all previous callbacks and coroutines.
                    val preview = previewRecovery
                    if (preview != null && !preview.complete && preview.firstSample != null &&
                        preview.candidate?.sameSong(failed) == true && preview.candidate?.playableUri == failed.playableUri) {
                        preview.candidate = null
                        tryAnotherPreviewPlatform(context.applicationContext, this, preview)
                    } else {
                    val session = activeSession
                    if (session != null && session.trackKey == "${failed.platform.key}:${failed.id}") {
                        FailedAudioAddresses.mark(failed)
                        RuntimeLog.event("playback.recovery", "request=$requestGeneration task=recovery rejected=" + RuntimeLog.sourceId(failed.playableUri) + " failures=" + session.failures)
                        val mayRetry = session.rejectFailedStream(failed.playableUri, position)
                        if (PlaybackRecoveryFiles.isUri(failed.playableUri)) {
                            resolveInternal(context.applicationContext, failed.copy(playableUri = ""), session, downloadOnlyRecovery = true)
                        } else if (mayRetry) {
                            showMessage("$diagnostic；正在刷新播放链接并尝试其他已配置音源…")
                            resolveInternal(context.applicationContext,
                                failed.copy(playableUri = ""), session)
                        } else {
                            showMessage("$diagnostic；已达到有限重试次数")
                            resolveInternal(context.applicationContext, failed.copy(playableUri = ""), session, downloadOnlyRecovery = true)
                        }
                    }
                    }
                }
            }

    /** Background resolver shares CurrentMusicX's one-next-track policy and existing LX sources.
     * Do not mutate playback state, queue, recovery sessions or a user's source priority. */
    private suspend fun resolveForNextTrack(context: Context, song: MusicTrack): MusicTrack? {
        if (resolving) return null
        val settings = user(context).settings
        val quality = PlaybackNetwork.expected(context, settings)
        val order = AudioQualityPolicy.attempts(quality, settings.preferAtmos)
        val copies = PlaybackSources.ordered(PlaybackSources.local(context, song), order)
        copies
            .forEach { copy ->
                if (copy.kind == PlaybackSources.LocalKind.ARCHIVE ||
                    AudioProbe.inspect(context, copy.track)?.format?.let { it != "未知" } == true) {
                    NextAddressDiagnostics.record("本地文件/完整缓存已验证")
                    return copy.track
                }
            }
        if (!NextTrackPolicy.canPreload(context, settings.preloadOnMetered)) return null
        val account = if (song.platform == Platform.QISHUI) MusicAccountVault.qishuiSession() ?: return null else null
        val revision = MusicAccountVault.sessionRevision
        fun stillAuthorized() = MusicAccountVault.sessionRevision == revision &&
            (song.platform != Platform.QISHUI || MusicAccountVault.qishuiSession() == account)
        InteractionNetworkGate.awaitIdle()
        return PlaybackTaskPriority.background {
            val candidate = PlaybackSources.online(context, song, order, emptySet())
            candidate?.takeIf { stillAuthorized() }
        }
    }

    private var queueFill: Job? = null
    internal fun completePlaylistQueue(context: Context, collection: MusicCollection, loaded: ResultPage<MusicTrack>, sort: PlaylistSort = PlaylistSort.DEFAULT) {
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
                music.extendQueue(next.items, sort)
                if (merged.page <= current.page || merged.items.size <= current.items.size) break
                current = merged
                delay(100)
            }
        }
    }

    private val failedQueueKeys = linkedSetOf<String>()

    fun playOrResolve(context: Context, song: MusicTrack, validatedNext: MusicTrack? = null) {
        if (player(context).blockLanPlayback()) return
        if (request?.isActive == true && pendingRequestKey == song.libraryKey) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastDuplicateNoticeAt >= 800L) {
                lastDuplicateNoticeAt = now
                player(context).showMessage("正在解析这首歌曲，请勿重复点击")
            }
            return
        }
        failedQueueKeys.clear()
        selectSong(context, song, validatedNext)
    }

    internal fun playSelectedSource(context: Context, origin: MusicTrack, candidate: MusicTrack) {
        if (player(context).blockLanPlayback()) return
        if (!user(context).settings.allowPreviewPlayback && PlaybackSources.isPreview(candidate)) {
            player(context).showMessage("当前设置不允许试听片段，正在查找完整音源")
            selectSong(context, origin)
            return
        }
        requestGeneration++
        request?.cancel(); request = null
        resolving = false
        PlaybackTaskPriority.preempt()
        cancelSourceInspection()
        ListenSave.resumeAfterPlayback()
        resetPreview(origin)
        preferredOrigin = origin
        pendingPreferred = null
        val session = PlaybackRecoverySession(candidate.libraryKey, maxStreamFailures = 5)
        activeSession = session
        failedQueueKeys.clear()
        val music = player(context)
        music.cancelSpeculativeSourceLookup()
        val position = music.position.takeIf { music.track?.let { it.sameSong(origin) || it.sameSong(candidate) } == true }
        if (!music.play(candidate, position, queueOrigin = origin)) {
            session.rejectFailedStream(candidate.playableUri, position ?: 0)
            resolveInternal(context.applicationContext, origin, session)
        }
    }

    private fun selectSong(context: Context, song: MusicTrack, validatedNext: MusicTrack? = null) {
        val original = user(context).withLibraryCover(song)
        val music = player(context)
        // A currently playing/transitioning older selection cannot auto-advance over
        // the user's newest choice. Same-track retries retain the current position logic.
        if (music.track?.libraryKey != original.libraryKey && (music.playing || music.buffering)) {
            music.cancelSpeculativeSourceLookup()
            music.pause()
        }
        preferredOrigin = original
        pendingPreferred = null
        resetPreview(original)
        val session = PlaybackRecoverySession(original.libraryKey, maxStreamFailures = 5)
        activeSession = session
        resolveInternal(context.applicationContext, original, session, validatedNext)
    }

    /** Resolve from the selected queue identity, never from stale account/CDN URLs.
     * A failed local file or CDN stream enters the same recovery chain.
     */
    private fun resolveInternal(context: Context, song: MusicTrack, session: PlaybackRecoverySession, validatedNext: MusicTrack? = null, downloadOnlyRecovery: Boolean = false) {
        val app = context.applicationContext
        val music = player(app)
        val origin = preferredOrigin ?: song
        val preparedAccount = if (origin.platform == Platform.QISHUI) MusicAccountVault.qishuiSession() else null
        val generation = ++requestGeneration
        val previous = request
        previous?.cancel()
        music.cancelSpeculativeSourceLookup()
        pendingRequestKey = origin.libraryKey
        resolutionPhase = "正在读取本地音频"
        resolving = true
        PlaybackTaskPriority.preempt()
        cancelSourceInspection()
        ListenSave.pauseForPlayback()
        music.showMessage(resolutionPhase)
        RuntimeLog.event("playback.resolve", "request=$generation task=foreground phase=local track=" + origin.libraryKey)
        request = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var sample: MusicTrack? = null
            fun current() = requestGeneration == generation && activeSession === session
            fun tryPlay(candidate: MusicTrack): Boolean {
                if (!current() || candidate.playableUri in session.rejectedUrls ||
                    (!user(app).settings.allowPreviewPlayback && PlaybackSources.isPreview(candidate))) return false
                if (FailedAudioAddresses.contains(candidate.libraryKey, candidate.playableUri) &&
                    !runCatching { org.json.JSONObject(candidate.extra).optBoolean("nlmusicCachedOnly") }.getOrDefault(false)) return false
                session.adoptAlternative(candidate)
                val metadata = runCatching { org.json.JSONObject(candidate.extra) }.getOrDefault(org.json.JSONObject())
                metadata.put("nlmusicPlaybackRequestId", generation.toString())
                val ok = music.play(candidate.copy(extra = metadata.toString()), session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin)
                if (!ok) {
                    session.rejectFailedStream(candidate.playableUri, 0)
                    FailedAudioAddresses.mark(candidate)
                }
                return ok
            }
            suspend fun tryDownloadFallback(): Boolean {
                if (!current() || !OfflineMode.online(app) ||
                    origin.playableUri.startsWith("content://") && !PlaybackRecoveryFiles.isUri(origin.playableUri) &&
                        !withContext(Dispatchers.IO) { ListenSave.isIndexedUri(app, origin) } ||
                    !session.beginDownloadFallback()) return false
                resolutionPhase = app.getString(R.string.playback_recovery_download)
                music.showMessage(resolutionPhase)
                val settings = user(app).settings
                val order = AudioQualityPolicy.attempts(PlaybackNetwork.expected(app, settings), settings.preferAtmos)
                val candidates = (listOf(origin, song) + listOfNotNull(user(app).preferredFor(origin)))
                    .distinctBy { it.libraryKey }.filter { it.sameSong(origin) || verifiedVersionMatch(origin, it) }
                return withTimeoutOrNull(150_000L) {
                    for (target in candidates) {
                        if (!current()) return@withTimeoutOrNull false
                        val candidate = SongDownloads.recoverPlayback(app, target.copy(playableUri = ""), order, session.rejectedUrls)
                        if (candidate != null && tryPlay(candidate)) return@withTimeoutOrNull true
                    }
                    false
                } == true
            }
            try {
                // LX-style latest selection wins. Allow the cancelled predecessor to clean
                // up its request; rapid taps within this short window never start network work.
                // Local lookup does not wait for a cancelled online parser.
                if (!current()) return@launch
                val played = !downloadOnlyRecovery && withTimeoutOrNull(SourceResolutionPolicy.PLAYBACK_MS) {
                    val settings = user(app).settings
                    val quality = PlaybackNetwork.expected(app, settings)
                    val order = AudioQualityPolicy.attempts(quality, settings.preferAtmos)
                    resolutionPhase = "正在检查本地与缓存音质"
                    val local = PlaybackSources.ordered(PlaybackSources.local(app, origin), order)
                    for (copy in local) {
                        if (!current()) return@withTimeoutOrNull false
                        resolutionPhase = if (copy.kind == PlaybackSources.LocalKind.CACHE) "正在读取完整播放缓存" else "正在读取本地音频"
                        RuntimeLog.event("playback.resolve", "request=$generation task=foreground cache=" + copy.kind + " hit=true")
                        if (tryPlay(copy.track)) return@withTimeoutOrNull true
                    }
                    if (!current()) return@withTimeoutOrNull false
                    if (!OfflineMode.online(app)) return@withTimeoutOrNull false
                    delay(120)
                    withTimeoutOrNull(1_500L) { previous?.join() }
                    if (!current()) return@withTimeoutOrNull false
                    // Only the player-owned speculative result is eligible; ordinary catalog URLs are never trusted.
                    val prepared = validatedNext?.takeIf {
                        it.sameSong(origin) && SafeNet.validAudio(it.playableUri) &&
                            (it.platform != Platform.QISHUI || (preparedAccount != null && MusicAccountVault.qishuiSession() == preparedAccount))
                    }
                    if (prepared != null && tryPlay(prepared)) return@withTimeoutOrNull true
                    // Only the known authorized platform route can supply private streams.
                    resolutionPhase = "正在获取音源并检测音质"
                    if (!song.sameSong(origin) && verifiedVersionMatch(origin, song)) {
                        val sameCandidate = PlaybackSources.online(app, song, order, session.rejectedUrls)
                        if (sameCandidate != null && tryPlay(sameCandidate)) return@withTimeoutOrNull true
                    }
                    val full = PlaybackSources.online(app, origin, order, session.rejectedUrls) {
                        if (sample == null) sample = it
                    }
                    if (full != null && tryPlay(full)) return@withTimeoutOrNull true
                    if (!current()) return@withTimeoutOrNull false
                    // Refresh once on failure, using new script bytes rather than stale URLs.
                    if (sample == null && origin.platform != Platform.BILIBILI && origin.platform != Platform.QISHUI && origin.platform != Platform.NETEASE &&
                        user(app).allowsCloudAudioSources && session.shouldRefreshIndex(true) &&
                        remote(app).refresh(interactive = true, force = true)) {
                        val refreshed = PlaybackSources.online(app, origin, order, session.rejectedUrls)
                        if (refreshed != null && tryPlay(refreshed)) return@withTimeoutOrNull true
                    }
                    if (origin.platform != Platform.BILIBILI) {
                        resolutionPhase = "正在尝试备用线路"
                        if (session.beginCrossPlatformFallback()) {
                            val remembered = user(app).preferredFor(origin)?.takeIf { verifiedVersionMatch(origin, it) }
                            val alternatives = (listOfNotNull(remembered) + findVerifiedAlternatives(origin, song))
                                .distinctBy { it.platform }.take(PreviewDurationPolicy.MAX_OTHER_PLATFORMS)
                            session.rememberAlternatives(alternatives)
                        }
                        while (true) {
                            val alternative = session.nextAlternative() ?: break
                            if (!current()) return@withTimeoutOrNull false
                            val candidate = withTimeoutOrNull(25_000L) {
                                PlaybackSources.online(app, alternative, order, session.rejectedUrls) {
                                    if (sample == null) sample = it
                                }
                            } ?: continue
                            pendingPreferred = origin to alternative
                            if (tryPlay(candidate)) return@withTimeoutOrNull true
                            pendingPreferred = null
                        }
                    }
                    false
                } == true
                if (played || !current()) return@launch
                if (((sample == null || !user(app).settings.allowPreviewPlayback) && tryDownloadFallback()) || !current()) return@launch
                // A full-track result is preferred; explicit public preview is the final audio fallback.
                val preview = if (user(app).settings.allowPreviewPlayback)
                    sample ?: withTimeoutOrNull(10_000L) { PlaybackSources.preview(origin) } else null
                if (preview != null && tryPlay(preview)) {
                    previewRecovery?.complete = true
                    music.showMessage("完整音源暂不可用，正在播放平台提供的试听")
                    return@launch
                }
                if (current()) skipUnavailable(app, origin, session)
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                RuntimeLog.error("playback.resolve", "platform=${origin.platform.key}", error)
                if (current()) {
                    val recovered = try { tryDownloadFallback() }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (fallbackError: Exception) {
                            RuntimeLog.error("playback.downloadFallback", "platform=${origin.platform.key}", fallbackError)
                            false
                        }
                    if (!recovered && current()) skipUnavailable(app, origin, session)
                }
            } finally {
                if (requestGeneration == generation) {
                    resolving = false
                    pendingRequestKey = null
                    request = null
                    ListenSave.resumeAfterPlayback()
                    RuntimeLog.event("playback.resolve", "request=$generation task=foreground phase=finished failures=" + session.failures)
                }
            }
        }
        request?.start()
    }

    private fun skipUnavailable(context: Context, origin: MusicTrack, session: PlaybackRecoverySession) {
        if (activeSession !== session) return
        failedQueueKeys.add(origin.libraryKey)
        val music = player(context)
        RuntimeLog.event("playback.failed", "request=$requestGeneration stage=$resolutionPhase streamFailures=" + session.failures + " " + RuntimeLog.counts() + " track=" + origin.libraryKey)
        music.showMessage("没有符合当前播放设置的可用音源：${origin.title}")
        if (failedQueueKeys.size >= 3) {
            music.showMessage("连续三首歌曲无法播放，已停止自动跳歌，请检查音源或网络")
            return
        }
        val next = music.nextAfterFailure(origin, failedQueueKeys)
        if (next != null) scope.launch {
            kotlinx.coroutines.yield()
            if (activeSession === session) selectSong(context, next)
        }
    }

    /** Called only after Media3 reports actual duration. Never infer preview length
     * from a URL, byte count, or catalog metadata alone. The original sample stays
     * available until a verified alternate is actually READY. */
    private fun tryAnotherPreviewPlatform(context: Context, music: AudioPlayer, preview: PreviewRecovery) {
        previewJob?.cancel()
        val generation = requestGeneration
        val attempt = ++preview.attempt
        previewJob = scope.launch {
            // Do not release ExoPlayer synchronously inside its own READY/error callback.
            kotlinx.coroutines.yield()
            if (previewRecovery !== preview || preview.complete || generation != requestGeneration) return@launch
            resolutionPhase = "正在获取音源"
            resolving = true
            music.showMessage(if (preview.firstSampleSixSeconds) "检测到约6秒音频，正在尝试其他平台的相同歌曲…"
                else "检测到平台试听，正在尝试其他平台的相同歌曲…")
            try {
                val first = preview.firstSample ?: return@launch
                val platforms = (listOf(Platform.QQ) + Platform.entries).distinct()
                    .filterNot { it in preview.tried || it == first.platform || it == Platform.BILIBILI }
                for (platform in platforms) {
                    // Original platform + at most three alternate platform attempts.
                    if (preview.tried.size - 1 >= PreviewDurationPolicy.MAX_OTHER_PLATFORMS) break
                    preview.tried.add(platform)
                    val resolved = try {
                        withTimeoutOrNull(25_000L) {
                            val alternative = MusicApi.search(platform, "${preview.origin.title} ${preview.origin.artist}", 1)
                                .items.firstOrNull { verifiedVersionMatch(preview.origin, it) } ?: return@withTimeoutOrNull null
                            val settings = user(context).settings
                            val result = PlaybackSources.online(context, alternative,
                                AudioQualityPolicy.attempts(PlaybackNetwork.expected(context, settings), settings.preferAtmos),
                                setOf(first.playableUri))
                            result
                        }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { null }
                    if (previewRecovery !== preview || preview.complete || generation != requestGeneration) return@launch
                    if (resolved != null && (user(context).settings.allowPreviewPlayback || !PlaybackSources.isPreview(resolved))) {
                        preview.candidate = resolved
                        activeSession = PlaybackRecoverySession("${resolved.platform.key}:${resolved.id}")
                        if (music.play(resolved, 0, queueOrigin = preview.origin)) return@launch
                        preview.candidate = null
                    }
                }
                if (previewRecovery === preview && !preview.complete && generation == requestGeneration) {
                    preview.complete = true
                    pendingPreferred = null
                    val exhausted = PlaybackRecoverySession(first.libraryKey)
                    activeSession = exhausted
                    if (!user(context).settings.allowPreviewPlayback && OfflineMode.online(context) && exhausted.beginDownloadFallback()) {
                        resolutionPhase = context.getString(R.string.playback_recovery_download)
                        music.showMessage(resolutionPhase)
                        val settings = user(context).settings
                        val order = AudioQualityPolicy.attempts(PlaybackNetwork.expected(context, settings), settings.preferAtmos)
                        val candidate = try {
                            withTimeoutOrNull(150_000L) {
                                SongDownloads.recoverPlayback(context, preview.origin.copy(playableUri = ""), order)
                            }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (error: Exception) { null }
                        if (previewRecovery !== preview || generation != requestGeneration) return@launch
                        if (candidate != null) {
                            exhausted.adoptAlternative(candidate)
                            if (music.play(candidate, 0, queueOrigin = preview.origin)) return@launch
                            exhausted.rejectFailedStream(candidate.playableUri, 0)
                        }
                    }
                    if (!user(context).settings.allowPreviewPlayback) {
                        skipUnavailable(context, preview.origin, exhausted)
                        return@launch
                    }
                    if (music.track?.sameSong(first) == true && music.track?.playableUri == first.playableUri) {
                        previewJob = null
                        music.playCurrent()
                    } else music.play(first, 0, queueOrigin = preview.origin)
                    music.showMessage("其他音源未找到更长的可用版本，继续播放原试听音频")
                }
            } finally {
                if (previewRecovery === preview && generation == requestGeneration && preview.attempt == attempt) {
                    resolving = false
                    previewJob = null
                }
            }
        }
    }

    private fun normalizeMatchText(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("[\\s\\p{Punct}，。！？…·・、：；“”‘’（）【】《》〈〉—]+"), "")

    private fun normalizedArtists(value: String): List<String> = value
        .split(Regex("(?i)\\s*(?:、|,|，|/|&|\\+|;|；|\\||\\bfeat\\.?\\b|\\bft\\.?\\b)\\s*"))
        .map(::normalizeMatchText).filter(String::isNotBlank).distinct().sorted()

    internal fun recordingKey(track: MusicTrack): Pair<String, List<String>> =
        normalizeMatchText(track.title) to normalizedArtists(track.artist)

    internal fun verifiedVersionMatch(original: MusicTrack, candidate: MusicTrack): Boolean {
        if (candidate.platform == original.platform || original.playableUri.startsWith("content://") ||
            candidate.playableUri.startsWith("content://")) return false
        val identity = recordingKey(original)
        if (identity.first.isBlank() || identity.second.isEmpty() || identity != recordingKey(candidate)) return false
        if (original.duration <= 0 || candidate.duration <= 0) return false
        val tolerance = maxOf(2500L, (original.duration * 0.03).toLong())
        if (kotlin.math.abs(original.duration - candidate.duration) > tolerance) return false
        val versionWords = listOf("live", "现场", "演唱会", "翻唱", "cover", "伴奏", "instrumental", "karaoke", "remix", "混音", "重制", "remaster", "acoustic", "纯音乐", "demo")
        fun versionTags(track: MusicTrack): Set<String> {
            val album = runCatching { org.json.JSONObject(track.extra).optString("albumName") }.getOrDefault("")
            val text = (track.title + " " + album).lowercase(Locale.ROOT)
            return versionWords.filter { it in text }.toSet()
        }
        if (versionTags(original) != versionTags(candidate)) return false
        // ISRC is optional. Keep both JSON construction and field access inside
        // the guard: malformed metadata (or the JVM Android JSON stub) must not
        // abort matching or discard the already verified title/artist/duration.
        fun isrc(track: MusicTrack): String = runCatching {
            org.json.JSONObject(track.extra).optString("isrc").trim()
                .takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
        }.getOrDefault("")
        val isrcA = isrc(original)
        val isrcB = isrc(candidate)
        if (isrcA.isNotBlank() && isrcB.isNotBlank() && !isrcA.equals(isrcB, true)) return false
        return true
    }

    internal suspend fun findVerifiedAlternatives(original: MusicTrack, attempted: MusicTrack = original): List<MusicTrack> {
        val matches = mutableListOf<MusicTrack>()
        if(original.platform==Platform.BILIBILI) return matches
        // A remembered alternate may be stale. Always allow the original source again.
        if (!attempted.sameSong(original)) matches.add(original.copy(playableUri = ""))
        val (title, artists) = recordingKey(original)
        if (title.isEmpty() || artists.isEmpty() || original.duration <= 0 ||
            original.playableUri.startsWith("content://")) return matches
        val platforms = Platform.entries.filterNot { it == Platform.BILIBILI || it == original.platform || it == attempted.platform }
        val found = kotlinx.coroutines.coroutineScope {
            val permits = kotlinx.coroutines.sync.Semaphore(3)
            platforms.map { platform -> async {
                permits.withPermit {
                    try {
                        val candidates = withTimeoutOrNull(6_000L) {
                            MusicApi.search(platform, "${original.title} ${original.artist}", 1).items.take(40)
                        }.orEmpty()
                        candidates.filter { verifiedVersionMatch(original, it) }.take(2)
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { emptyList() }
                }
            } }.map { it.await() }.flatten()
        }
        matches.addAll(found)
        return matches.distinctBy { "${it.platform.key}:${it.id}" }.take(8)
    }

}
