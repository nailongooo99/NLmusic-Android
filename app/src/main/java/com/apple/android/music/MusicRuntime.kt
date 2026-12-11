package com.apple.android.music

import org.json.JSONObject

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
    fun onSourceRunPolicyChanged() {
        if (resolving) {
            requestGeneration++
            request?.cancel(); request = null
            previewJob?.cancel(); previewJob = null
            previewRecovery?.complete = true
            resolving = false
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
    private var backgroundWarmup: Job? = null
    // Service-only process starts must not assume a foreground Activity exists.
    var isForeground by mutableStateOf(false)
        private set

    fun onForegroundChanged(context: Context, foreground: Boolean) {
        isForeground = foreground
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
    }
    private var requestGeneration = 0L
    private var activeSession: PlaybackRecoverySession? = null
    private var preferredOrigin: MusicTrack? = null
    private var pendingPreferred: Pair<MusicTrack, MusicTrack>? = null
    private class PreviewRecovery(val origin: MusicTrack) {
        val tried = linkedSetOf<Platform>()
        var firstSample: MusicTrack? = null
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
                    resetPreview(song)
                    resolving = false
                }
                onPreviewReady = onPreviewReady@{ ready, actual ->
                    if (ready.platform == Platform.QISHUI) {
                        // The public H5 route is a preview; never try to turn it into a full track
                        // by bypassing the provider's authorization.
                        val kind = runCatching { JSONObject(ready.extra).optString("qishuiStreamKind") }.getOrDefault("")
                        if (kind == "public-preview" || PreviewDurationPolicy.isPreview(actual, ready.duration))
                            showMessage("汽水音乐 · 平台公开试听")
                        return@onPreviewReady false
                    }
                    val preview = previewRecovery
                    if (preview != null && !preview.complete &&
                        activeSession?.trackKey == "${ready.platform.key}:${ready.id}" &&
                        PreviewDurationPolicy.isPreview(actual, preview.origin.duration) &&
                        SafeNet.validAudio(ready.playableUri)) {
                        if (preview.firstSample?.playableUri == ready.playableUri && preview.candidate == null && previewJob?.isActive == true) return@onPreviewReady true
                        if (preview.firstSample == null) preview.firstSample = ready
                        preview.tried.add(ready.platform)
                        preview.candidate = null
                        pendingPreferred = null
                        tryAnotherPreviewPlatform(context.applicationContext, this, preview)
                        true
                    } else false
                }
                onPreviewInterrupted = {
                    // An explicit play/pause during a lookup must not start a new stream behind the user's back.
                    previewRecovery?.let { if (it.firstSample != null && !it.complete) it.complete = true }
                    if (previewJob != null) { previewJob?.cancel(); previewJob = null; resolving = false }
                }
                onPlaybackReady = { ready ->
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
            }

    /** Background resolver shares CurrentMusicX's one-next-track policy and existing LX sources.
     * Do not mutate playback state, queue, recovery sessions or a user's source priority. */
    private suspend fun resolveForNextTrack(context: Context, song: MusicTrack): MusicTrack? {
        if (song.playableUri.startsWith("content://") || (song.platform != Platform.QISHUI &&
                !user(context).hasCustomAudioSources && SafeNet.validAudio(song.playableUri))) return song
        if (!NextTrackPolicy.canPreload(context, user(context).settings.preloadOnMetered)) return null
        InteractionNetworkGate.awaitIdle()
        if (song.platform == Platform.QISHUI) return withContext(Dispatchers.IO) {
            // Preload only public preview data; private account streams must be freshly authorized.
            if (MusicAccountVault.qishuiSession() != null) null else QishuiProvider.publicPreview(song)
        }
        val pref = user(context).settings
        if (!user(context).hasCustomAudioSources && pref.musicSource == "Current平台直连" && song.platform == Platform.NETEASE) {
            for (quality in (if (pref.preferHighQuality) PlaybackRecoverySession(song.libraryKey).qualities(pref.quality, true)
                    else listOf(pref.quality, "320K", "128K").distinct())) {
                try { return CurrentMusicServices.resolveNetEase(song, quality) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Try the next available source. */ }
            }
        }
        try {
            if (resolving) return null
            val qualities = PlaybackRecoverySession(song.libraryKey).qualities(pref.quality, pref.preferHighQuality)
            return sources(context).resolve(song.copy(playableUri = ""), qualities.first(),
                fallbackQualities = qualities.drop(1))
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
        val library = user(context)
        val original = library.withLibraryCover(song)
        val preferred = library.preferredFor(original)?.takeIf { verifiedVersionMatch(original, it) }
        val selected = preferred?.let { track ->
            library.withLibraryCover(track).let { it.copy(cover = original.cover.ifBlank { it.cover }) }
        } ?: original
        preferredOrigin = original
        pendingPreferred = null
        resetPreview(original)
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
        music.cancelSpeculativeSourceLookup()
        RuntimeLog.event("playback.resolve", "generation=$generation platform=${song.platform.key} start")
        if (song.playableUri.isNotBlank() && (song.playableUri.startsWith("content://") ||
                (song.platform != Platform.QISHUI && !user(app).hasCustomAudioSources))) {
            resolving = false
            if (music.play(song, queueOrigin = origin)) return // Existing local files or previously cached online links.
            if (song.playableUri.startsWith("content://")) return
            // A malformed/stale saved HTTPS link must not prevent a fresh LX URL lookup.
            session.rejectFailedStream(song.playableUri, 0)
        }
        resolving = true
        music.showMessage("正在解析音乐音源…")
        request = scope.launch {
            try {
                withTimeout(SourceResolutionPolicy.PLAYBACK_MS) {
                if (song.platform == Platform.QISHUI) {
                    val cookie = MusicAccountVault.qishuiSession()
                    val preview = withContext(Dispatchers.IO) {
                        QishuiProvider.stream(song, cookie, user(app).settings.quality)
                    }
                    if (requestGeneration != generation || activeSession !== session ||
                        MusicAccountVault.qishuiSession() != cookie) return@withTimeout
                    if (preview == null || preview.playableUri in session.rejectedUrls ||
                        !music.play(preview, session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin)) {
                        music.showMessage("汽水音乐未提供可播放的授权音频，请检查账号、网络或平台授权")
                    } else {
                        val kind = runCatching { JSONObject(preview.extra).optString("qishuiStreamKind") }.getOrDefault("")
                        music.showMessage(if (kind == "entitled-clear") "汽水音乐 · 平台授权音频" else "汽水音乐 · 平台公开试听")
                    }
                    return@withTimeout
                }
                val settings = user(app).settings
                val cached = if (user(app).hasCustomAudioSources) null else withContext(Dispatchers.IO) {
                    MusicResourceCache.cachedTrack(app, song, settings.quality, settings.musicSource)
                }
                if (cached != null && cached.playableUri !in session.rejectedUrls &&
                    music.play(cached.copy(cover = song.cover.ifBlank { cached.cover }),
                        session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin)) return@withTimeout
                val remote = remote(app)
                var failure = remote.lastRefreshIssue.ifBlank { "音源没有返回有效的播放链接" }
                val qualities = session.qualities(settings.quality, settings.preferHighQuality)
                suspend fun resolveNailong(candidate: MusicTrack, quality: String): MusicTrack? =
                    withTimeoutOrNull(SourceResolutionPolicy.LOOKUP_MS) {
                        sources(app).resolve(candidate.copy(playableUri = ""), quality, session.rejectedUrls,
                            fallbackQualities = qualities.filterNot { it == quality })
                    }.also {
                        if (it == null) failure = "本轮音源解析超时或没有返回可用地址"
                    }
                if (!user(app).hasCustomAudioSources && settings.musicSource == "Current平台直连" &&
                    song.platform == Platform.NETEASE) {
                    for (quality in qualities) {
                        try {
                            val current = withTimeoutOrNull(12_000L) { CurrentMusicServices.resolveNetEase(song, quality) }
                            if (requestGeneration != generation || activeSession !== session) return@withTimeout
                            if (current != null && current.playableUri !in session.rejectedUrls &&
                                music.play(current, session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin)) return@withTimeout
                            failure = music.message.ifBlank { "Current 平台直连音源不可用" }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (error: Exception) { failure = SourceResolutionPolicy.safeDiagnostic(error.message) }
                    }
                }
                try {
                    val resolved = resolveNailong(song, qualities.first())
                    if (resolved != null) {
                        if (requestGeneration != generation || activeSession !== session) return@withTimeout
                        if (music.play(resolved, session.resumePositionMs.takeIf { it > 0 }, queueOrigin = origin)) return@withTimeout
                        failure = music.message
                        session.rejectFailedStream(resolved.playableUri, music.position)
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { failure = SourceResolutionPolicy.safeDiagnostic(error.message) }
                // LX refreshes stale media URLs before giving up. A cached cloud
                // source index can also become outdated without any CDN playback
                // failure; refresh it ONCE after source resolution itself fails.
                if (requestGeneration == generation && activeSession === session && user(app).allowsCloudAudioSources &&
                    session.shouldRefreshIndex(indexIsEmpty = true)) {
                    // A new revision can contain the same URL with new script bytes.
                    if (remote.refresh(interactive = true, force = true)) {
                        for (quality in session.qualities(user(app).settings.quality, user(app).settings.preferHighQuality).take(1)) {
                            try {
                                val resolved = resolveNailong(song, quality)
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
                    music.showMessage("原平台解析未成功：${SourceResolutionPolicy.safeDiagnostic(failure)}；正在核对其他平台的歌曲版本…")
                    val alternatives = findVerifiedAlternatives(origin, song)
                    if (alternatives.isEmpty()) failure = "$failure；未找到歌名、歌手及有效时长均匹配的其他平台版本"
                    for (alternative in alternatives) {
                        if (requestGeneration != generation || activeSession !== session) return@withTimeout
                        var alternativeFailure = "没有返回可播放链接"
                        for (quality in qualities.take(1)) {
                            try {
                                val resolved = resolveNailong(alternative, quality) ?: continue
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
                RuntimeLog.event("playback.resolve", "generation=$generation overall timeout")
                if (requestGeneration == generation && activeSession === session)
                    music.showMessage("音源解析已达到总时限，请检查网络或音源后重试；可在关于软件导出运行日志")
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                if (requestGeneration == generation && activeSession === session)
                    music.showMessage("音源解析失败：${error.message?.take(160) ?: "请检查音源和网络"}")
            } finally {
                // A cancelled previous lookup must never clear a newer song's loading state.
                RuntimeLog.event("playback.resolve", "generation=$generation finished current=${requestGeneration == generation}")
                if (requestGeneration == generation) {
                    resolving = false
                    request = null
                }
            }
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
            resolving = true
            music.showMessage("检测到约30秒或44秒试听，正在尝试其他平台的相同歌曲…")
            try {
                val first = preview.firstSample ?: return@launch
                val platforms = (listOf(Platform.QQ) + Platform.entries).distinct()
                    .filterNot { it in preview.tried || it == first.platform }
                for (platform in platforms) {
                    // Original platform + at most three alternate platform attempts.
                    if (preview.tried.size - 1 >= PreviewDurationPolicy.MAX_OTHER_PLATFORMS) break
                    preview.tried.add(platform)
                    InteractionNetworkGate.awaitIdle()
                    val resolved = try {
                        withTimeoutOrNull(SourceResolutionPolicy.LOOKUP_MS) {
                            val alternative = MusicApi.search(platform, "${preview.origin.title} ${preview.origin.artist}", 1)
                                .items.firstOrNull { verifiedVersionMatch(preview.origin, it) ||
                                    it.sameSong(preview.origin) && it.duration > 31_000L } ?: return@withTimeoutOrNull null
                            val settings = user(context).settings
                            val result = sources(context).resolve(alternative.copy(playableUri = ""),
                                settings.quality.lowercase(Locale.ROOT), setOf(first.playableUri))
                            result
                        }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { null }
                    if (previewRecovery !== preview || preview.complete || generation != requestGeneration) return@launch
                    if (resolved != null) {
                        preview.candidate = resolved
                        activeSession = PlaybackRecoverySession("${resolved.platform.key}:${resolved.id}")
                        if (music.play(resolved, 0, queueOrigin = preview.origin)) return@launch
                        preview.candidate = null
                    }
                }
                if (previewRecovery === preview && !preview.complete && generation == requestGeneration) {
                    preview.complete = true
                    pendingPreferred = null
                    activeSession = PlaybackRecoverySession("${first.platform.key}:${first.id}")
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
        val (title, artists) = recordingKey(original)
        if (title.isEmpty() || artists.isEmpty() || original.duration <= 0 ||
            original.playableUri.startsWith("content://")) return matches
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
