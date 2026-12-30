package com.apple.android.music

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import android.media.AudioManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.content.Intent
import androidx.compose.runtime.mutableFloatStateOf
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

// [PERF-P0-3] Coalesce window for playback-queue persistence; writes never run on a media callback.
private const val QUEUE_PERSIST_DELAY_MS = 6_000L

/**
 * The LX Mobile playback chain uses react-native-track-player (Android: ExoPlayer), not
 * android.media.MediaPlayer. Keep local SAF URIs and HTTPS media in the same buffered player,
 * but let DefaultDataSource choose ContentDataSource vs. HTTP for each URI.
 * All methods must be called on the main thread (including MediaSession callbacks).
 */
@OptIn(UnstableApi::class)
class AudioPlayer(private val context: Context, private val library: UserData) {
    private var engine: ExoPlayer? = null
    private val hapticSlots = java.util.IdentityHashMap<ExoPlayer, io.github.currencortex.music.core.media.MusicHapticTimeline>()
    private val hapticDriver by lazy { runCatching { io.github.currencortex.music.core.media.MusicHapticDriver(context) }.getOrNull() }
    private var hapticDeck: ExoPlayer? = null
    private var hapticPeriod: Any? = null
    private var lastHapticFrameAt = 0L
    private var hapticStarted = false
    private val hapticTick = object : Runnable {
        override fun run() {
            if (!hapticStarted) return
            val opts = AdaptiveAudioPreferences.effective()
            val deck = engine
            val allowed = opts.enabled && opts.haptics && opts.hapticStrength > 0 &&
                deck?.isPlaying == true && deck.volume > 0f &&
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0
            if (deck !== hapticDeck) {
                hapticDeck?.let { hapticSlots[it]?.stopPolling() }
                hapticDriver?.stop(); hapticDeck=deck; hapticPeriod=null; lastHapticFrameAt=0
            }
            if (allowed && deck != null) {
                val timeline=deck.currentTimeline
                val period=if(!timeline.isEmpty && deck.currentPeriodIndex in 0 until timeline.periodCount)
                    timeline.getUidOfPeriod(deck.currentPeriodIndex) else null
                if(period!=hapticPeriod) { hapticDriver?.stop();hapticPeriod=period;lastHapticFrameAt=0 }
                val frame=hapticSlots[deck]?.poll(deck.currentPosition*1000L,period)
                if(frame!=null) {
                    hapticDriver?.play(frame,opts,deck.volume)
                    lastHapticFrameAt=SystemClock.elapsedRealtime()
                } else if(lastHapticFrameAt!=0L && SystemClock.elapsedRealtime()-lastHapticFrameAt>350L) hapticDriver?.stop()
            } else {
                hapticDeck?.let { hapticSlots[it]?.stopPolling() }
                hapticDriver?.stop();lastHapticFrameAt=0
            }
            bufferingHandler.postDelayed(this,if(allowed) 10L else 250L)
        }
    }
    private fun startHaptics() {
        if (!hapticStarted) { hapticStarted=true;bufferingHandler.post(hapticTick) }
    }
    private fun stopHaptics() {
        hapticStarted=false;bufferingHandler.removeCallbacks(hapticTick)
        hapticDriver?.stop();hapticDeck=null;hapticPeriod=null;lastHapticFrameAt=0
    }
    internal val lyricRhythmAnalyzer = com.github.mytv.music.playback.RhythmAnalyzer()
    private var lyricRhythmSource = com.github.mytv.music.playback.SOURCE_PRIMARY
    private val platformReporter = PlatformPlaybackReporter(context.applicationContext)
    private val qishuiReporter = QishuiPlaybackReporter(context.applicationContext)
    // LX playerEvent.ts starts a 25-second loading watchdog; HTTP read timeouts alone
    // do not catch a server that connects but keeps the player buffering indefinitely.
    private val bufferingHandler = Handler(Looper.getMainLooper())
    private var bufferingTimeout: Runnable? = null
    // Monotonic deadline, shared by the UI, player and background media-service tick.
    var sleepDeadline by mutableLongStateOf(0L)
        private set
    var sleepExtendToEnd by mutableStateOf(false)
        private set
    var sleepWaitingForEnd by mutableStateOf(false)
        private set
    private var sleepEndTrack: String? = null
    private var sleepEndLimit = 0L
    private val sleepTimerCallback = Runnable { checkSleepTimer() }
    fun scheduleSleepTimer(minutes: Int, extendToEnd: Boolean = false) {
        require(minutes in 1..1440)
        cancelSleepTimer()
        sleepExtendToEnd = extendToEnd
        sleepDeadline = SystemClock.elapsedRealtime() + minutes * 60_000L
        bufferingHandler.postDelayed(sleepTimerCallback, minutes * 60_000L)
    }
    fun cancelSleepTimer() {
        bufferingHandler.removeCallbacks(sleepTimerCallback)
        sleepDeadline = 0L
        sleepExtendToEnd = false
        sleepWaitingForEnd = false
        sleepEndTrack = null
        sleepEndLimit = 0L
    }
    internal fun checkSleepTimer() {
        val now = SystemClock.elapsedRealtime()
        if (sleepDeadline == 0L || now < sleepDeadline) return
        if (sleepExtendToEnd && !sleepWaitingForEnd && playing && track != null) {
            discardStage()
            sleepWaitingForEnd = true
            sleepEndTrack = track?.libraryKey
            sleepEndLimit = now + ((duration - position).coerceAtLeast(0) / playbackSpeedForSleep()).toLong() + 30_000L
            bufferingHandler.postDelayed(sleepTimerCallback, 1000L)
            return
        }
        if (sleepWaitingForEnd && playing && track?.libraryKey == sleepEndTrack && now < sleepEndLimit) {
            bufferingHandler.removeCallbacks(sleepTimerCallback)
            bufferingHandler.postDelayed(sleepTimerCallback, 1000L)
            return
        }
        finishSleepTimer()
    }
    private fun playbackSpeedForSleep(): Float = engine?.playbackParameters?.speed?.coerceAtLeast(.1f) ?: 1f
    private fun finishSleepTimer() {
        cancelSleepTimer()
        MusicRuntime.cancelPendingPlaybackForSleep()
        clearPreload()
        discardStage()
        pause()
        // Stop further reads while retaining Media3's position for an explicit resume.
        engine?.stop()
        showMessage("睡眠定时已结束，已停止播放")
        MediaPlaybackService.notifyPlayerChanged()
    }
    private fun clearBufferingTimeout() {
        bufferingTimeout?.let(bufferingHandler::removeCallbacks)
        bufferingTimeout = null
    }
    private var queueState by mutableStateOf<List<MusicTrack>>(emptyList())
    private var queueIdentity by mutableStateOf<MusicTrack?>(null)
    internal val queueOriginTrack: MusicTrack? get() = queueIdentity ?: track
    private var lastProgressWrite = 0L
    private var queueRevision = 0L
    private var persistedQueueRevision = -1L
    internal var queueGeneration: Long = 0L
        private set
    private fun markQueueChanged() { queueRevision++ }
    // [PERF-P0-3] Queue mutations only bump a dirty revision. Full JSON serialization and the
    // SharedPreferences write are coalesced by a main-looper debounce and executed on IO, so a
    // media listener callback never pays the O(n) cost of a long queue.
    private data class QueueSnapshot(
        val items: List<MusicTrack>, val current: MusicTrack?,
        val history: List<MusicTrack>, val pending: List<MusicTrack>, val revision: Long
    )
    private val queuePersistHandler = Handler(Looper.getMainLooper())
    private val queuePersistRunnable = Runnable { flushQueuePersist() }
    private var queuePersistScheduled = false
    private val queuePersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun persistQueueIfChanged() {
        if (persistedQueueRevision == queueRevision || queuePersistScheduled) return
        queuePersistScheduled = true
        queuePersistHandler.removeCallbacks(queuePersistRunnable)
        queuePersistHandler.postDelayed(queuePersistRunnable, QUEUE_PERSIST_DELAY_MS)
    }

    /** Called on the main looper; captures a cheap snapshot, then serializes on IO. */
    private fun flushQueuePersist(final: Boolean = false) {
        if (lanGuestActive) return
        queuePersistScheduled = false
        queuePersistHandler.removeCallbacks(queuePersistRunnable)
        if (persistedQueueRevision == queueRevision) return
        val snapshot = QueueSnapshot(queue.toList(), queueIdentity ?: track,
            shuffleHistory.toList(), shufflePending, queueRevision)
        queuePersistScope.launch {
            val ok = runCatching {
                library.savePlaybackQueue(snapshot.items, snapshot.current, snapshot.history, snapshot.pending)
            }.isSuccess
            if (ok && !final) withContext(Dispatchers.Main.immediate) {
                if (persistedQueueRevision < snapshot.revision) persistedQueueRevision = snapshot.revision
            }
        }
    }
    internal fun extendQueue(items: List<MusicTrack>, sort: PlaylistSort = PlaylistSort.DEFAULT) {
        val existing = queue.mapTo(HashSet()) { "${it.platform.key}:${it.id}" }
        val added = items.filter { existing.add("${it.platform.key}:${it.id}") }
        if (added.isEmpty()) return
        queueState = sortPlaylist(queue + added, sort)
        if (mode == PlaybackMode.SHUFFLE) shufflePending = shufflePending + added.shuffled()
        markQueueChanged()
    }
    val queue: List<MusicTrack> get() = queueState
    private var modeState by mutableStateOf(library.playMode())
    val mode: PlaybackMode get() = modeState
    private var brushOrderOwner: Any? = null
    private val automaticMode: PlaybackMode get() =
        if (brushOrderOwner != null) PlaybackMode.ORDER else mode

    internal fun enterBrushOrder(owner: Any) {
        val changed = brushOrderOwner == null
        brushOrderOwner = owner
        if (changed) { discardStage(); clearPreload(); schedulePreload() }
    }
    internal fun leaveBrushOrder(owner: Any) {
        if (brushOrderOwner !== owner) return
        brushOrderOwner = null
        secondPrepared = null
        secondAttemptKey = null
        discardStage(); clearPreload(); schedulePreload()
    }
    internal fun canSeekCurrent(): Boolean =
        engine?.let { it.playbackState == Player.STATE_READY && it.isCurrentMediaItemSeekable } == true
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val bluetoothDisconnectHandler = Handler(Looper.getMainLooper())
    // A delayed focus recovery must never override a subsequent user/system command.
    private var playbackCommandRevision = 0L
    private var lastConcurrentFocusRecovery = -10_000L

    private fun playbackDiagnostic(player: ExoPlayer): String =
        "ready=${player.playWhenReady} playing=${player.isPlaying} state=${player.playbackState} " +
            "suppression=${player.playbackSuppressionReason} positionMs=${player.currentPosition} " +
            "concurrent=${library.settings.simultaneousPlayback} audioMode=${runCatching { audioManager.mode }.getOrDefault(-1)} " +
            "volume=${runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)}"

    private fun recoverUnexpectedConcurrentFocusLoss(player: ExoPlayer) {
        if (!library.settings.simultaneousPlayback || audioManager.mode != AudioManager.MODE_NORMAL) return
        val now = SystemClock.elapsedRealtime()
        if (!ConcurrentFocusRecoveryPolicy.cooledDown(now, lastConcurrentFocusRecovery)) return
        lastConcurrentFocusRecovery = now
        val revision = playbackCommandRevision
        bluetoothDisconnectHandler.postDelayed({
            if (engine !== player || revision != playbackCommandRevision) return@postDelayed
            if (!ConcurrentFocusRecoveryPolicy.mayRecover(true, true,
                    library.settings.simultaneousPlayback, audioManager.mode == AudioManager.MODE_NORMAL,
                    player.playWhenReady, player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING,
                    disallowedPreview() || library.backupRestoring || library.globalBackup.restoring || lanGuestActive))
                return@postDelayed
            // Only a Media3 focus-loss callback can schedule this. Never recover a
            // noisy-route event, remote pause, explicit pause or service teardown.
            updateAudioFocusPreference()
            RuntimeLog.event("playback.focus", "recover stale focus loss ${playbackDiagnostic(player)}")
            player.play()
        }, 350L)
    }
    private val bluetoothDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            RuntimeLog.event("playback.route", "addedTypes=${addedDevices.joinToString(",") { it.type.toString() }}")
        }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            RuntimeLog.event("playback.route", "removedTypes=${removedDevices.joinToString(",") { it.type.toString() }}")
            if (removedDevices.none(::isBluetoothOutput)) return
            // Let Android finish its route switch first. Some vendor stacks briefly report
            // the old and new Bluetooth endpoints as separate remove/add callbacks.
            bluetoothDisconnectHandler.postDelayed({
                val anotherBluetoothOutput = runCatching {
                    audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any(::isBluetoothOutput)
                }.getOrDefault(false)
                if (!anotherBluetoothOutput && library.settings.pauseOnBluetoothDisconnect && playing) {
                    RuntimeLog.event("playback.route", "pause: Bluetooth output disconnected")
                    pause()
                    message = "蓝牙耳机已断开，已暂停播放"
                }
            }, 300L)
        }
    }
    init {
        runCatching { audioManager.registerAudioDeviceCallback(bluetoothDeviceCallback, Handler(Looper.getMainLooper())) }
            .onFailure { Log.w("NailongPlayback", "Bluetooth route callback unavailable", it) }

    }

    private fun isBluetoothOutput(device: AudioDeviceInfo): Boolean = when (device.type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST -> true
        else -> false
    }

    fun updateBluetoothDisconnectListener() {
        // The listener reads the latest UserData setting on each disconnect; this method
        // exists so Settings can apply the change without recreating the media player.
        bluetoothDisconnectHandler.removeCallbacksAndMessages(null)
    }
    private val shuffleHistory = ArrayDeque<MusicTrack>()
    private var shufflePending by mutableStateOf<List<MusicTrack>>(emptyList())
    private var restoredTrackKey: String? = null
    private var restoredPositionMs = 0
    private var startupResumeUnused = false

    fun setMode(next: PlaybackMode) {
        discardStage()
        modeState = next
        library.savePlayMode(next)
        markQueueChanged()
        shuffleHistory.clear()
        shufflePending = if (next == PlaybackMode.SHUFFLE) queue.filterNot { song ->
            (queueIdentity ?: track)?.let { song.sameSong(it) } == true }.shuffled() else emptyList()
        clearPreload()
        schedulePreload()
    }

    private fun ensureShufflePrediction() {
        if (mode != PlaybackMode.SHUFFLE) return
        val current = queueIdentity ?: track ?: return
        if (shufflePending.none { !it.sameSong(current) })
            shufflePending = queue.filterNot { it.sameSong(current) }.shuffled()
    }

    // Avoid allocating a complete upcoming queue on each playback progress tick.
    var pendingSearchTrack by mutableStateOf<MusicTrack?>(null)
        private set
    var searchPromotionTrack by mutableStateOf<MusicTrack?>(null)
        private set
    var searchPromotionOrigin by mutableStateOf<MusicTrack?>(null)
        private set

    fun finishSearchPromotion(expected: MusicTrack? = searchPromotionTrack) {
        if (expected != null && searchPromotionTrack?.sameSong(expected) == true) {
            searchPromotionTrack = null
            searchPromotionOrigin = null
        }
    }

    fun queueSearchNext(song: MusicTrack) {
        if ((queueIdentity ?: track)?.sameSong(song) == true) return
        finishSearchPromotion()
        pendingSearchTrack = song
        discardStage(); clearPreload(); schedulePreload()
    }

    fun playQueuedSearchNow(animatePromotion: Boolean = false) {
        if (blockLanPlayback()) return
        val next = pendingSearchTrack ?: return
        if (library.backupRestoring || library.globalBackup.restoring) return
        val current = queueIdentity ?: track
        if (animatePromotion) {
            searchPromotionOrigin = track
            searchPromotionTrack = next
        }
        pendingSearchTrack = null
        val reordered = queue.filterNot { it.sameSong(next) }.toMutableList()
        val index = reordered.indexOfFirst { current != null && it.sameSong(current) }
        reordered.add(if (index < 0) 0 else index + 1, next)
        queueState = reordered
        queueGeneration++
        markQueueChanged()
        requestTrack(next)
    }

    private fun nextCandidate(): MusicTrack? {
        pendingSearchTrack?.let { return it }
        val current = queueIdentity ?: track ?: return queue.firstOrNull()
        val index = queue.indexOfFirst { it.sameSong(current) }
        if (index < 0) return queue.firstOrNull()
        return when (automaticMode) {
            PlaybackMode.REPEAT_ONE -> current
            PlaybackMode.SHUFFLE -> shufflePending.firstOrNull { !it.sameSong(current) }
                ?: queue.firstOrNull { !it.sameSong(current) }
            PlaybackMode.REPEAT_ALL -> queue.getOrNull(index + 1) ?: queue.firstOrNull()
            PlaybackMode.ORDER -> queue.getOrNull(index + 1)
        }
    }

    fun upcoming(): List<MusicTrack> {
        val current = queueIdentity ?: track ?: return queue
        val index = queue.indexOfFirst { it.sameSong(current) }
        if (index < 0) return queue
        return when (automaticMode) {
            PlaybackMode.REPEAT_ONE -> listOf(queue[index])
            PlaybackMode.SHUFFLE -> shufflePending.filterNot { it.sameSong(current) }.ifEmpty { queue.filterNot { it.sameSong(current) } }
            PlaybackMode.REPEAT_ALL -> queue.drop(index + 1) + queue.take(index + 1)
            PlaybackMode.ORDER -> queue.drop(index + 1)
        }
    }

    internal fun nextAfterFailure(origin: MusicTrack, rejected: Set<String>): MusicTrack? {
        val index = queue.indexOfFirst { it.sameSong(origin) }
        val candidates = when {
            automaticMode == PlaybackMode.SHUFFLE -> shufflePending + queue
            index < 0 -> queue
            automaticMode == PlaybackMode.ORDER -> queue.drop(index + 1)
            else -> queue.drop(index + 1) + queue.take(index)
        }
        return candidates.firstOrNull { !it.sameSong(origin) && it.libraryKey !in rejected }
    }

    fun removeQueueItem(song: MusicTrack) {
        if (pendingSearchTrack?.sameSong(song) == true) pendingSearchTrack = null
        queueGeneration++
        queueState = queue.filterNot { it.sameSong(song) }
        markQueueChanged()
        shufflePending = shufflePending.filterNot { it.sameSong(song) }
        shuffleHistory.removeAll { it.sameSong(song) }
        // Removing a queue entry must not stop the track already playing.
        discardStage(); clearPreload(); schedulePreload()
        MediaPlaybackService.notifyPlayerChanged()
    }

    fun moveQueueItem(song: MusicTrack, direction: Int) {
        val index = queue.indexOfFirst { it.sameSong(song) }
        val target = index + direction
        if (index < 0 || target !in queue.indices) return
        queueGeneration++
        queueState = queue.toMutableList().apply { add(target, removeAt(index)) }
        markQueueChanged()
        discardStage(); clearPreload(); schedulePreload()
    }

    // LAN playback owns a separate Media3 engine configuration. Do not send LAN
    // credentials through the public source resolver, cache, history or reporters.
    internal var lanGuestActive by mutableStateOf(false)
        private set
    private var lanPreviousTrack: MusicTrack? = null
    private var lanPreviousOrigin: MusicTrack? = null
    internal fun blockLanPlayback(): Boolean {
        if (!lanGuestActive) return false
        showMessage(context.getString(R.string.lan_guest_blocked))
        return true
    }
    internal fun beginLanGuest() {
        if (lanGuestActive) return
        persistExitProgress()
        flushQueuePersist()
        lanPreviousTrack = track; lanPreviousOrigin = queueIdentity
        cancelSleepTimer()
        releaseEngine()
        lanGuestActive = true
    }
    internal var onLanGuestStop: (() -> Unit)? = null
    internal fun lanStartPcmService(): Boolean =
        lanGuestActive && MediaPlaybackService.start(context)

    /** Guest metadata is not routed through the source resolver or cache. */
    internal fun lanPcmState(song: MusicTrack?, desired: Int, start: Boolean) {
        if (!lanGuestActive) return
        val next = song?.copy(playableUri = "")
        if (track?.libraryKey != next?.libraryKey) {
            track = next; queueIdentity = next; lyricClockRevision++
        }
        duration = next?.duration?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0
        position = desired.coerceIn(0, if (duration > 0) duration else Int.MAX_VALUE)
        playing = start; buffering = false
        MediaPlaybackService.notifyPlayerChanged()
    }
    internal fun endLanGuest() {
        if (!lanGuestActive) return
        releaseEngine()
        track = lanPreviousTrack; queueIdentity = lanPreviousOrigin
        lanPreviousTrack = null; lanPreviousOrigin = null
        lanGuestActive = false
        playing = false; buffering = false
        position = track?.let { library.savedPosition(it) } ?: 0
        duration = track?.duration?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0
        MediaPlaybackService.notifyPlayerChanged()
    }

    fun requestTrack(song: MusicTrack) {
        if (blockLanPlayback()) return
        if (sleepWaitingForEnd) { finishSleepTimer(); return }
        if (library.backupRestoring || library.globalBackup.restoring) return
        val candidate = preloaded(song)
        val validated = freshPreloaded(song)
        val callback = onTrackRequest
        if (callback != null) callback(song, validated)
        else if (candidate.playableUri.isNotBlank()) play(candidate)
        else showMessage("请返回应用以解析歌曲的音源")
    }
    var onTrackRequest: ((MusicTrack, MusicTrack?) -> Unit)? = null
    var onRemotePlaybackFailure: ((MusicTrack, String) -> Unit)? = null
    var onPlaybackReady: ((MusicTrack) -> Unit)? = null
    var onPreviewReady: ((MusicTrack, Long) -> Boolean)? = null
    var onPreviewInterrupted: (() -> Unit)? = null
    var onResolveNextTrack: (suspend (MusicTrack) -> MusicTrack?)? = null
    var onTransitionPromoted: ((MusicTrack) -> Unit)? = null

    // Based on CurrentMusicX's one-cancellable-next-plan approach. The current stream
    // always owns priority; speculative resolution never replaces the playback session.
    private val nextScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var preloadJob: Job? = null
    private var preloadKey: String? = null
    private var preloadedTrack: MusicTrack? = null
    private var preloadedAt = 0L
    private var preloadedAccount: String? = null
    private var primaryAccountRevision = -1L
    private data class BrushPrepared(val track: MusicTrack, val at: Long, val plan: String)
    private var secondPrepared: BrushPrepared? = null
    private var secondPreloadJob: Job? = null
    private var secondAttemptKey: String? = null

    private fun brushPlan(): String {
        val s = library.settings
        return "$queueGeneration/${MusicAccountVault.sessionRevision}/${PlaybackNetwork.kind(context)}/" +
            "${PlaybackNetwork.expected(context, s)}/${s.preferAtmos}/${s.musicSource}/" +
            "${s.sourceRunMode}/${s.preloadNext}/${s.preloadOnMetered}/${s.allowPreviewPlayback}/" +
            library.customScriptUrls.toList().hashCode()
    }

    private fun freshSecond(song: MusicTrack): BrushPrepared? = secondPrepared?.takeIf {
        it.track.sameSong(song) && BrushPreloadPolicy.fresh(
            android.os.SystemClock.elapsedRealtime() - it.at,
            it.track.playableUri.startsWith("content://"),
            it.plan == brushPlan())
    }

    private fun freshPreloaded(song: MusicTrack): MusicTrack? = preloadedTrack?.takeIf {
        primaryAccountRevision == MusicAccountVault.sessionRevision &&
        it.sameSong(song) && (it.platform != Platform.QISHUI ||
            (preloadedAccount != null && preloadedAccount == MusicAccountVault.qishuiSession() &&
                android.os.SystemClock.elapsedRealtime() - preloadedAt < 45_000L))
    } ?: freshSecond(song)?.track

    /** Run only after the first predicted address/cache work has finished.
     * A second candidate is address-only, retained for the next foreground handoff. */
    private fun scheduleBrushSecond(active: ExoPlayer) {
        val eligible = brushOrderOwner != null && library.settings.preloadNext &&
            MusicRuntime.isForeground && active.isPlaying && !buffering &&
            !MusicRuntime.resolving && !InteractionNetworkGate.isBusy() &&
            NextTrackPolicy.canPreload(context, library.settings.preloadOnMetered) &&
            BrushPreloadPolicy.allow(active.currentPosition, active.bufferedPosition,
                active.duration, secondPreloadJob?.isActive == true)
        if (!eligible) {
            if (secondPreloadJob?.isActive == true) {
                secondPreloadJob?.cancel()
                secondAttemptKey = null
            }
            return
        }
        if (secondPreloadJob?.isActive == true || preloadJob?.isActive == true ||
            pendingSearchTrack != null) return
        val current = queueIdentity ?: track ?: return
        val index = queue.indexOfFirst { it.sameSong(current) }
        if (index < 0) return
        val first = queue.getOrNull(index + 1) ?: return
        if (freshPreloaded(first) == null) return
        val second = queue.getOrNull(index + 2) ?: return
        val plan = brushPlan()
        val attempt = "${current.libraryKey}/${second.libraryKey}/$plan"
        if (freshSecond(second) != null || secondAttemptKey == attempt) return
        secondAttemptKey = attempt
        secondPreloadJob = nextScope.launch {
            try {
                val resolved = onResolveNextTrack?.invoke(second) ?: return@launch
                currentCoroutineContext().ensureActive()
                if (brushOrderOwner != null && brushPlan() == plan &&
                    (queueIdentity ?: track)?.sameSong(current) == true) {
                    secondPrepared = BrushPrepared(resolved, android.os.SystemClock.elapsedRealtime(), plan)
                    NextAddressDiagnostics.record("刷歌后第二首地址已验证")
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* The foreground player retains priority. */ }
        }
    }
    private class StageGate { @Volatile var active = true }
    private data class StagedNext(val song: MusicTrack, val player: ExoPlayer, val gate: StageGate, var ready: Boolean = false)
    private var staged: StagedNext? = null
    private var failedStageKey: String? = null
    private var fadeStartTimeMs = 0L
    private fun stageKey(song: MusicTrack): String =
        "${song.platform.key}:${song.id}:${song.playableUri}"
    private data class Overlap(val outgoing: ExoPlayer, val incoming: StagedNext,
        val durationMs: Long, var elapsedMs: Long = 0, var lastTickMs: Long = 0,
        var promoted: Boolean = false)
    private var overlap: Overlap? = null
    private val transitionHandler = Handler(Looper.getMainLooper())
    private val fadeTicker = object : Runnable {
        override fun run() {
            updateFade()
            if (overlap != null) transitionHandler.postDelayed(this, 50L)
        }
    }

    fun userAllowsPreload(): Boolean = library.settings.preloadNext

    fun updateNextTrackSettings() {
        secondPrepared = null
        secondAttemptKey = null
        discardStage()
        clearPreload()
        schedulePreload()
    }

    internal fun invalidateAccountPlayback(platform: Platform) {
        secondPrepared = null
        secondAttemptKey = null
        cancelSpeculativeSourceLookup()
        // A media engine can retain the previous user's URL/headers. Never resume it
        // under the newly selected user, even if the track IDs happen to match.
        if ((track?.platform == platform && track?.playableUri?.startsWith("content://") != true) ||
            (queueIdentity?.platform == platform && track?.playableUri?.startsWith("content://") != true)) {
            releaseEngine()
            track = null
            queueIdentity = null
            VendorAudioEffects.onTrackChanged(context, null)
            MusicRuntime.desktopLyrics(context).onTrackChanged(null)
            library.forgetExitProgress()
        }
        if (queue.any { it.platform == platform } || pendingSearchTrack?.platform == platform)
            setQueue(queue.filterNot { it.platform == platform })
        markQueueChanged()
        MediaPlaybackService.notifyPlayerChanged()
    }

    internal fun cancelSpeculativeSourceLookup() {
        // Prevent a staged crossfade from promoting a stale next track after a new tap.
        discardStage()
        if (preloadJob?.isActive == true) {
            RuntimeLog.event("playback.preload", "cancelled for foreground playback")
        }
        clearPreload()
    }

    private var finalPredictionKey: String? = null
    private fun clearPreload() {
        finalPredictionKey = null
        failedStageKey = null
        preloadJob?.cancel()
        preloadJob = null
        if (secondPreloadJob?.isActive == true) secondAttemptKey = null
        secondPreloadJob?.cancel()
        secondPreloadJob = null
        preloadKey = null
        preloadedTrack = null
        preloadedAccount = null
        primaryAccountRevision = -1L
        preloadedAt = 0L
    }

    /** When disabled, only just-in-time transition preparation may resolve the next track. */
    private fun schedulePreload(justInTime: Boolean = false) {
        if (lanGuestActive) return
        if (MusicRuntime.resolving) return
        ensureShufflePrediction()
        val current = track ?: return
        val settings = library.settings
        if (!settings.preloadNext && !justInTime) return
        if (justInTime && !settings.preloadNext && settings.transitionMode == SongTransition.NONE) return
        val candidate = nextCandidate()?.takeUnless { it.sameSong(current) } ?: return
        val local = candidate.playableUri.startsWith("content://")
        // A repaired source is resolved against the original queue identity at handoff.
        if (!local && library.libraryAudioSource(candidate)?.let {
                MusicRuntime.verifiedVersionMatch(candidate, it)
            } == true) return
        if (!local && !NextTrackPolicy.canPreload(context, settings.preloadOnMetered)) return
        val identity = "${current.platform.key}:${current.id}/${candidate.platform.key}:${candidate.id}/${PlaybackNetwork.kind(context)}/${PlaybackNetwork.expected(context, settings)}/${settings.preferAtmos}/${settings.musicSource}/${settings.sourceRunMode.name}/${library.customScriptUrls.toList().hashCode()}"
        if (preloadKey == identity) return
        clearPreload()
        preloadKey = identity
        val resolver = onResolveNextTrack
        val account = if (candidate.platform == Platform.QISHUI) MusicAccountVault.qishuiSession() else null
        val accountRevision = MusicAccountVault.sessionRevision
        // Promote a verified second address when it becomes the immediate next one.
        freshSecond(candidate)?.let { prepared ->
            preloadedTrack = prepared.track
            preloadedAt = prepared.at
            preloadedAccount = account
            primaryAccountRevision = accountRevision
            secondPrepared = null
            return
        }
        NextAddressDiagnostics.record("已预测下一首，正在检查地址")
        preloadJob = nextScope.launch {
            try {
                // Resolve on the existing LX/CurrentMusic service chain; never change queue.
                val resolved = resolver?.invoke(candidate) ?: return@launch
                currentCoroutineContext().ensureActive()
                if (preloadKey != identity || track?.sameSong(current) != true ||
                    accountRevision != MusicAccountVault.sessionRevision ||
                    nextCandidate()?.sameSong(candidate) != true) return@launch
                if (resolved.platform == Platform.QISHUI &&
                    (account == null || MusicAccountVault.qishuiSession() != account)) return@launch
                preloadedTrack = resolved
                preloadedAt = android.os.SystemClock.elapsedRealtime()
                preloadedAccount = account
                primaryAccountRevision = accountRevision
                NextAddressDiagnostics.record("下一首地址已验证")
                if (resolved.platform != Platform.QISHUI && settings.preloadNext && MusicResourceCache.canCacheAudio(resolved) && SafeNet.validHttps(resolved.playableUri)) {
                    withContext(Dispatchers.IO) {
                        MusicResourceCache.registerAudio(context, resolved,
                            runCatching { org.json.JSONObject(resolved.extra).optString("nlmusicRequestedQuality") }.getOrDefault("")
                                .ifBlank { PlaybackNetwork.expected(context, settings) },
                            settings.musicSource, reusable = true)
                    }
                    // Brush mode only writes speculative bytes with enough foreground buffer.
                    val active = engine
                    if (brushOrderOwner == null || (active != null && active.isPlaying &&
                        BrushPreloadPolicy.allow(active.currentPosition, active.bufferedPosition,
                            active.duration, false)))
                        MusicResourceCache.prefetch(context, resolved.playableUri, settings.preloadOnMetered)
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* Preloading must never interrupt the active audio. */ }
        }
    }

    private fun preloaded(candidate: MusicTrack): MusicTrack =
        library.withLibraryCover(freshPreloaded(candidate) ?:
            if ((candidate.platform == Platform.QISHUI || library.hasCustomAudioSources) && !candidate.playableUri.startsWith("content://"))
                candidate.copy(playableUri = "") else candidate)

    /** A staged decoder can safely overlap only after Media3 declares it READY. */
    private fun tickTransition() {
        if (LanPcmBridge.room != null) { if (staged != null || overlap != null) discardStage(); return }
        if (sleepExtendToEnd && sleepDeadline > 0L &&
            sleepDeadline - SystemClock.elapsedRealtime() <= 15_000L) { discardStage(); return }
        if (pendingSearchTrack != null) { discardStage(); return }
        if (overlap != null) return // A dedicated 50-ms envelope ticker is already running.
        val current = engine ?: return
        val mode = library.settings.transitionMode
        if (mode == SongTransition.NONE || automaticMode == PlaybackMode.REPEAT_ONE ||
            !playing || current.playbackState != Player.STATE_READY) { discardStage(); return }
        val upcoming = nextCandidate()?.takeUnless { it.sameSong(track ?: return) }
        if (upcoming == null || library.libraryAudioSource(upcoming)?.let {
                MusicRuntime.verifiedVersionMatch(upcoming, it)
            } == true) { discardStage(); return }
        if (upcoming.platform == Platform.QISHUI) { discardStage(); return }
        if (staged != null && staged?.song?.sameSong(upcoming) != true) discardStage()
        val remaining = current.duration - current.currentPosition
        if (current.duration <= 2000L || remaining > 14_000L || remaining <= 0L) return
        if (InteractionNetworkGate.isBusy()) return
        val candidate = freshPreloaded(upcoming) ?: run {
            schedulePreload(justInTime = true)
            return
        }
        if (staged != null && staged?.song?.playableUri != candidate.playableUri) discardStage()
        if (stageKey(candidate) == failedStageKey) return
        if (!(candidate.playableUri.startsWith("content://") || SafeNet.validAudio(candidate.playableUri))) {
            schedulePreload(justInTime = true)
            return
        }
        if (!candidate.playableUri.startsWith("content://") &&
            !NextTrackPolicy.canPreload(context, library.settings.preloadOnMetered)) return
        val next = staged ?: stageNext(candidate)
        if (next?.ready != true) return
        val fadeMs = NextTrackPolicy.durationMs(mode, current.duration, next.player.duration)
        if (fadeMs > 0L && remaining <= fadeMs + 100L) startFade(current, next, fadeMs)
    }

    private fun stageNext(song: MusicTrack): StagedNext? = try {
        val gate = StageGate()
        val secondary = createEngine(song, requestAudioFocus = false, speculative = true, stageGate = gate)
        val next = StagedNext(song, secondary, gate)
        staged = next
        secondary.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (staged === next && state == Player.STATE_READY) {
                    // A preview must go through the regular fallback path instead of crossfade promotion.
                    if (!song.playableUri.startsWith("content://") &&
                        (PlaybackSources.isPreview(song) || PreviewDurationPolicy.isPreview(secondary.duration, song.duration))) {
                        failedStageKey = stageKey(song)
                        nextScope.launch { if (staged === next) discardStage() }
                    } else next.ready = true
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (staged === next) {
                    Log.w("NailongPlayback", "Next-track staging failed", error)
                    failedStageKey = stageKey(song)
                    discardStage()
                }
            }
        })
        secondary.volume = 0f
        secondary.setMediaItem(mediaItem(song))
        secondary.prepare()
        next
    } catch (error: Exception) {
        Log.w("NailongPlayback", "Next-track decoder unavailable", error)
        failedStageKey = stageKey(song)
        discardStage()
        null
    }

    private fun startFade(outgoing: ExoPlayer, incoming: StagedNext, fadeMs: Long) {
        if (overlap != null || engine !== outgoing) return
        incoming.player.volume = 0f
        overlap = Overlap(outgoing, incoming, fadeMs, lastTickMs = SystemClock.elapsedRealtime())
        fadeStartTimeMs = SystemClock.elapsedRealtime()
        incoming.player.play()
        transitionHandler.removeCallbacks(fadeTicker)
        transitionHandler.post(fadeTicker)
    }

    private fun updateFade() {
        val fade = overlap ?: return
        val now = SystemClock.elapsedRealtime()
        val delta = (now - fade.lastTickMs).coerceIn(0L, 250L)
        fade.lastTickMs = now
        if (!playing || !fade.incoming.player.isPlaying) {
            if (!playing) fade.incoming.player.pause()
            // Mirror CurrentMusicX: abandon this overlap if the incoming decoder
            // cannot become audible within 500 ms of current song progress.
            if (playing && now - fadeStartTimeMs > 1500L) {
                failedStageKey = stageKey(fade.incoming.song)
                discardStage()
            }
            return // Never fade a stalled incoming stream to silence.
        }
        fade.elapsedMs = (fade.elapsedMs + delta).coerceAtMost(fade.durationMs)
        val progress = fade.elapsedMs.toFloat() / fade.durationMs
        val (outGain, inGain) = NextTrackPolicy.gains(progress)
        fade.outgoing.volume = outGain
        fade.incoming.player.volume = inGain
        if (progress >= 0.5f && !fade.promoted) promoteIncoming(fade)
        if (progress >= 1f || fade.outgoing.playbackState == Player.STATE_ENDED)
            completeFade()
    }

    private fun promoteIncoming(fade: Overlap) {
        if (fade.promoted) return
        fade.promoted = true
        platformReporter.finish("change_queue")
        qishuiReporter.finish("change_queue")
        library.statistics.finish()
        library.statistics.restartSession()
        val next = fade.incoming
        next.gate.active = false
        engine = next.player
        lyricRhythmSource = 1 - lyricRhythmSource
        lyricRhythmAnalyzer.useSource(lyricRhythmSource)
        // Abandon the outgoing player's focus before the incoming one takes it.
        // Otherwise two players can interrupt each other during crossfade.
        fade.outgoing.setAudioAttributes(AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(), false)
        updateAudioFocusPreference()
        track = next.song
        VendorAudioEffects.onTrackChanged(context,next.song)
        queueIdentity = next.song
        markQueueChanged()
        position = next.player.currentPosition.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        duration = next.player.duration.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        playing = next.player.isPlaying
        if (playing) {
            ListenSave.onPlaying(context, next.song, library)
            preloadSourceInspection(context, next.song, library)
        }
        platformReporter.observe(next.song, playing, duration.toLong())
        qishuiReporter.observe(next.song, playing, position.toLong(), duration.toLong())
        buffering = false
        message = ""
        shufflePending = shufflePending.filterNot { it.sameSong(next.song) }
        library.forgetExitProgress()
        library.addRecent(next.song)
        MusicRuntime.desktopLyrics(context).onTrackChanged(next.song)
        onTransitionPromoted?.invoke(next.song)
        attachActiveListener(next.player, next.song, savedPosition = 0)
        onPlaybackReady?.invoke(next.song)
        MediaPlaybackService.notifyPlayerChanged()
    }

    private fun completeFade() {
        val fade = overlap ?: return
        if (!fade.promoted) promoteIncoming(fade)
        overlap = null
        transitionHandler.removeCallbacks(fadeTicker)
        staged = null
        hapticSlots.remove(fade.outgoing); fade.outgoing.release()
        engine?.volume = 1f
        schedulePreload()
    }

    /** Discard secondary resources without touching the actual current song. */
    private fun discardStage() {
        val fade = overlap
        overlap = null
        transitionHandler.removeCallbacks(fadeTicker)
        val next = staged
        staged = null
        if (fade?.promoted == true) {
            hapticSlots.remove(fade.outgoing); fade.outgoing.release()
        } else {
            next?.player?.let { hapticSlots.remove(it); it.release() }
        }
        engine?.volume = 1f
    }

    var track by mutableStateOf<MusicTrack?>(null)
        private set
    var playbackSpeed by mutableFloatStateOf(1f)
        private set
    fun changePlaybackSpeed(speed: Float) {
        if (speed !in listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)) return
        playbackSpeed = speed
        engine?.setPlaybackSpeed(speed)
        staged?.player?.setPlaybackSpeed(speed)
        overlap?.outgoing?.setPlaybackSpeed(speed)
        lyricClockRevision++
        RuntimeLog.event("playback.speed", "speed=$speed")
        MediaPlaybackService.notifyPlayerChanged()
    }

    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var position by mutableIntStateOf(0)
        private set
    // Visual clock invalidation only; never affects Media3 or the playback queue.
    internal var lyricClockRevision by mutableLongStateOf(0L)
        private set
    var duration by mutableIntStateOf(0)
        private set
    private var messageState by mutableStateOf("")
    // A burst of messages before the next Compose frame must not overwrite visible notices.
    private val statusEvents = Channel<String>(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    internal val statusMessages = statusEvents.receiveAsFlow()
    var message: String
        get() = messageState
        private set(value) {
            messageState = value
            if (value.isNotBlank()) RuntimeLog.event("playback.notice", RuntimeLogText.clean(value))
            statusEvents.trySend(value)
        }

    fun setQueue(items: List<MusicTrack>) {
        if (blockLanPlayback()) return
        finishSearchPromotion()
        pendingSearchTrack = null
        queueGeneration++
        queueState = items.distinctBy { it.platform.key + ":" + it.id }
        markQueueChanged()
        shuffleHistory.clear()
        shufflePending = if (mode == PlaybackMode.SHUFFLE) queue.shuffled() else emptyList()
        discardStage(); clearPreload(); schedulePreload()
    }

    /** Restore the previous queue without auto-playing unless the user explicitly opts in. */
    suspend fun restoreLastTrack(song: MusicTrack?) {
        if (track != null) return
        val recentSnapshot = library.recent.toList()
        val (savedTrack, savedQueue, savedShuffle) = withContext(Dispatchers.IO) {
            Triple(library.restoredQueueCurrent(), library.restoredQueue(),
                library.restoredShuffleHistory() to library.restoredShufflePending())
        }
        if (track != null) return
        val restored = savedTrack ?: song ?: return
        queueState = savedQueue.ifEmpty { recentSnapshot.ifEmpty { listOf(restored) } }
            .distinctBy { "${it.platform.key}:${it.id}" }
        track = restored
        queueIdentity = restored
        shuffleHistory.clear()
        shuffleHistory.addAll(savedShuffle.first)
        shufflePending = savedShuffle.second
        restoredTrackKey = "${restored.platform.key}:${restored.id}"
        restoredPositionMs = library.savedPosition(restored).coerceAtMost(restored.duration
            .takeIf { it > 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: Int.MAX_VALUE)
        startupResumeUnused = restoredPositionMs > 0
        position = restoredPositionMs
        duration = restored.duration.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        playing = false
        buffering = false
        if (library.settings.autoPlayOnLaunch && MusicRuntime.isForeground) toggle()
    }

    fun replaceQueueTrack(old: MusicTrack, replacement: MusicTrack) {
        queueGeneration++
        markQueueChanged()
        val index = queue.indexOfFirst { it.sameSong(old) }
        queueState = if (index < 0) (listOf(replacement) + queue).distinctBy { "${it.platform.key}:${it.id}" }
            else queue.toMutableList().also { it[index] = replacement }
        discardStage(); clearPreload(); schedulePreload()
    }

    fun skip(direction: Int, automatic: Boolean = false) {
        if (blockLanPlayback()) return
        if (sleepWaitingForEnd) { finishSleepTimer(); return }
        if (direction > 0 && pendingSearchTrack != null) { playQueuedSearchNow(); return }
        val current = queueIdentity ?: track ?: return
        // LX's single-repeat is an end-of-track policy, not a prohibition on manual skip.
        val effectiveMode = if (automatic || brushOrderOwner != null) automaticMode else mode
        if (automatic && effectiveMode == PlaybackMode.REPEAT_ONE) {
            seekTo(0)
            playCurrent()
            return
        }
        val index = queue.indexOfFirst { it.sameSong(current) }
        val next = when {
            queue.isEmpty() -> null
            effectiveMode == PlaybackMode.SHUFFLE -> if (direction < 0) {
                if (shuffleHistory.isNotEmpty()) shuffleHistory.removeLast().also {
                    shufflePending = listOf(current) + shufflePending.filterNot { it.sameSong(current) }
                } else null
            } else {
                ensureShufflePrediction()
                shufflePending.firstOrNull { !it.sameSong(current) }
            }
            index < 0 -> if (direction > 0) queue.firstOrNull() else null
            effectiveMode == PlaybackMode.REPEAT_ALL -> queue[Math.floorMod(index + direction, queue.size)]
            else -> queue.getOrNull(index + direction)
        }
        if (next == null) {
            if (automatic && effectiveMode == PlaybackMode.SHUFFLE && queue.size == 1 && index == 0) {
                seekTo(0); playCurrent()
            } else if (!automatic) message = if (direction > 0) "已经是最后一首" else "已经是第一首"
            return
        }
        if (next.sameSong(current)) {
            library.statistics.restartSession()
            seekTo(0); playCurrent()
            return
        }
        if (effectiveMode == PlaybackMode.SHUFFLE && direction > 0) {
            shuffleHistory.addLast(current)
            if (shuffleHistory.size > 500) shuffleHistory.removeFirst()
        }
        requestTrack(next)
    }

    /** Media3's player thread reads speculative chunks; gate only its HTTP source.
     * The active audible stream uses the original data source with zero extra waiting. */
    private class InteractionGatedDataSource(private val upstream: DataSource, private val gate: StageGate) : DataSource {
        override fun addTransferListener(transferListener: TransferListener) =
            upstream.addTransferListener(transferListener)
        override fun open(dataSpec: DataSpec): Long {
            if (gate.active) InteractionNetworkGate.awaitIdleOnWorker()
            return upstream.open(dataSpec)
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length <= 0) return 0
            return upstream.read(buffer, offset, if (gate.active) minOf(length, 8192) else length)
        }
        override fun getUri(): Uri? = upstream.uri
        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
        override fun close() = upstream.close()
    }

    private fun createEngine(song: MusicTrack, requestAudioFocus: Boolean,
                             speculative: Boolean = false, stageGate: StageGate = StageGate()): ExoPlayer {
        val local = song.playableUri.startsWith("content://")
        // LX's mobile User-Agent plus the existing download route's QQ referer,
        // scoped to QQ-owned CDN hosts only, not arbitrary configured sources.
        val http = SourceTransport.mediaFactory(10_000, 25_000, song.platform)
        // Only speculative streaming is throttled on gestures. The active player
        // must NEVER block inside a media read: that would make audio stutter.
        val upstream: DataSource.Factory = if (speculative) DataSource.Factory {
            InteractionGatedDataSource(http.createDataSource(), stageGate)
        } else http
        val data = DefaultDataSource.Factory(context, upstream)
        val cacheOnly = runCatching { org.json.JSONObject(song.extra).optBoolean("nlmusicCachedOnly") }.getOrDefault(false)
        val cachedData: DataSource.Factory = if (local || !MusicResourceCache.canCacheAudio(song)) data else CacheDataSource.Factory()
                .setCache(MusicResourceCache.audioCache(context))
                .apply {
                    if (!cacheOnly) {
                        setUpstreamDataSourceFactory(data)
                        setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                    }
                }
        AdaptiveAudioPreferences.init(context)
        val haptics = io.github.currencortex.music.core.media.MusicHapticTimeline()
        return ExoPlayer.Builder(context)
                .setRenderersFactory(LyricRhythmRenderers(context, lyricRhythmAnalyzer,
                    if (speculative) 1 - lyricRhythmSource else lyricRhythmSource, song.platform, song.id, haptics).setEnableDecoderFallback(true))
                .setMediaSourceFactory(DefaultMediaSourceFactory(cachedData))
                .setAudioAttributes(AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA).build(), requestAudioFocus)
                .setHandleAudioBecomingNoisy(true)
                .build().also { hapticSlots[it] = haptics; it.setPlaybackSpeed(playbackSpeed); startHaptics() }
    }

    private fun attachActiveListener(player: ExoPlayer, song: MusicTrack, savedPosition: Int) {
        val local = song.playableUri.startsWith("content://")
        var resumePending = savedPosition > 0
            var recoveryNotified = false
            fun armBufferingTimeout() {
                if (local || !player.playWhenReady || bufferingTimeout != null || recoveryNotified) return
                val watchdog = Runnable {
                    bufferingTimeout = null
                    if (engine === player && player.playWhenReady &&
                        player.playbackState == Player.STATE_BUFFERING && !recoveryNotified) {
                        recoveryNotified = true
                        refreshProgress()
                        message = "在线音源：缓冲超过 25 秒，请求新的可用播放链接"
                        RuntimeLog.event("playback.buffering", "watchdog 25000ms ${playbackDiagnostic(player)}")
                        Log.w("NailongPlayback", "Buffering timed out for current track")
                        MediaPlaybackService.notifyPlayerChanged()
                        onRemotePlaybackFailure?.invoke(song, message)
                    }
                }
                bufferingTimeout = watchdog
                bufferingHandler.postDelayed(watchdog, 25_000L)
            }
            player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
                override fun onAudioUnderrun(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                    bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                    if (engine === player) RuntimeLog.event("playback.underrun",
                        "bytes=$bufferSize bufferMs=$bufferSizeMs elapsedMs=$elapsedSinceLastFeedMs")
                }
                override fun onAudioSinkError(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                    audioSinkError: Exception) {
                    if (engine === player) RuntimeLog.error("playback.audio_sink", "audio sink error", audioSinkError)
                }
            })
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (engine !== player) return
                    RuntimeLog.event("playback.media3", "platform=${song.platform.key} state=$state")
                    buffering = state == Player.STATE_BUFFERING
                    if (state == Player.STATE_BUFFERING) armBufferingTimeout()
                    else clearBufferingTimeout()
                    when (state) {
                        Player.STATE_READY -> {
                            val available = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
                            if (available != null) duration = available.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                            if (!local && onPreviewReady?.invoke(song, available ?: 0L) == true) {
                                player.playWhenReady = false
                                MediaPlaybackService.notifyPlayerChanged()
                                return
                            }
                            onPlaybackReady?.invoke(song)
                            schedulePreload()
                            if (resumePending) {
                                resumePending = false
                                val safeResume = savedPosition.toLong().coerceAtMost(
                                    (available ?: Long.MAX_VALUE).let { if (it == Long.MAX_VALUE) it else (it - 1000L).coerceAtLeast(0) })
                                if (safeResume > 0) player.seekTo(safeResume)
                            }
                        }
                        Player.STATE_ENDED -> {
                            platformReporter.finish("finished")
                            qishuiReporter.finish("finished")
                            if (overlap != null) { completeFade(); return }
                            if (playing) library.statistics.observe(track, true, duration.toLong())
                            library.statistics.restartSession()
                            playing = false
                            buffering = false
                            position = 0
                            library.forgetExitProgress()
                            MediaPlaybackService.notifyPlayerChanged()
                            if (sleepDeadline > 0L && SystemClock.elapsedRealtime() >= sleepDeadline) {
                                finishSleepTimer()
                            } else skip(1, automatic = true)
                        }
                    }
                    MediaPlaybackService.notifyPlayerChanged()
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (engine !== player) return
                    val label = when (reason) {
                        Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "user_request"
                        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "audio_focus_loss"
                        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "audio_becoming_noisy"
                        Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE -> "remote"
                        else -> "other"
                    }
                    RuntimeLog.event("playback.intent", "ready=$playWhenReady reason=$reason/$label ${playbackDiagnostic(player)}")
                    if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                        recoverUnexpectedConcurrentFocusLoss(player)
                    else playbackCommandRevision++
                    if (playWhenReady && player.playbackState == Player.STATE_BUFFERING)
                        armBufferingTimeout()
                    else clearBufferingTimeout()
                }

                override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                    if (engine !== player) return
                    RuntimeLog.event("playback.suppression", "reason=$playbackSuppressionReason ${playbackDiagnostic(player)}")
                }

                override fun onVolumeChanged(volume: Float) {
                    if (engine === player && overlap == null)
                        RuntimeLog.event("playback.volume", "playerVolume=$volume")
                }

                override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                    if (engine === player) lyricClockRevision++
                }

                override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
                    if (engine === player) lyricClockRevision++
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (engine !== player) return
                    lyricClockRevision++
                    if (playing != isPlaying) {
                        // Account for the final audible fraction on pause, focus loss
                        // or buffering without waiting for the next service tick.
                        if (playing) library.statistics.observe(track, true, duration.toLong())
                        library.statistics.observe(track, isPlaying, duration.toLong())
                    }
                    playing = isPlaying
                    RuntimeLog.event("playback.media3", "platform=${song.platform.key} isPlaying=$isPlaying ${playbackDiagnostic(player)}")
                    platformReporter.observe(song, isPlaying, player.duration.takeIf { it > 0 } ?: duration.toLong())
                    qishuiReporter.observe(song, isPlaying, player.currentPosition.coerceAtLeast(0L),
                        player.duration.takeIf { it > 0L } ?: duration.toLong())
                    if (!isPlaying && overlap != null) staged?.player?.pause()
                    if (isPlaying) {
                        buffering = false
                        ListenSave.onPlaying(context, song, library)
                        preloadSourceInspection(context, song, library)
                    }
                    MediaPlaybackService.notifyPlayerChanged()
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (engine !== player) return
                    platformReporter.finish("change_queue")
                    qishuiReporter.finish("change_queue")
                    playing = false
                    buffering = false
                    clearBufferingTimeout()
                    refreshProgress() // LX retries URLs from the current playback position.
                    message = describeFailure(error, local)
                    // Keep the diagnostic in logcat rather than erasing the underlying error.
                    RuntimeLog.error("playback.media3", "platform=${song.platform.key} error=${error.errorCodeName} HTTP=${httpStatus(error)} local=$local", error)
                    Log.e("NailongPlayback", "${error.errorCodeName} status=${httpStatus(error)} local=$local", error)
                    if (!local) nextScope.launch(Dispatchers.IO) {
                        MusicResourceCache.invalidateAudioUrl(context, song.playableUri)
                    }
                    MediaPlaybackService.notifyPlayerChanged()
                    if (!recoveryNotified && error.errorCode in 2000..4999) {
                        recoveryNotified = true
                        val diagnostic = message
                        nextScope.launch {
                            kotlinx.coroutines.yield()
                            if (engine === player) onRemotePlaybackFailure?.invoke(song, diagnostic)
                        }
                    }
                }
            })
    }

    private fun mediaItem(song: MusicTrack): MediaItem {
        if (MusicResourceCache.canCacheAudio(song)) {
            val quality = runCatching { org.json.JSONObject(song.extra).optString("nlmusicRequestedQuality") }.getOrDefault("")
                .ifBlank { PlaybackNetwork.expected(context, library.settings) }
            val source = library.settings.musicSource
            val reusable = true
            nextScope.launch(Dispatchers.IO) { MusicResourceCache.registerAudio(context, song, quality, source, reusable) }
        }
        return MediaItem.Builder().setUri(Uri.parse(song.playableUri)).apply {
                val archivedFormat = runCatching { org.json.JSONObject(song.extra).optString("nlmusicArchiveFormat") }.getOrDefault("")
                if (song.playableUri.startsWith("content://") && archivedFormat.isNotBlank()) setMimeType(DownloadRules.mime(archivedFormat))
                if (!song.playableUri.startsWith("content://") && Uri.parse(song.playableUri).path.orEmpty().endsWith(".m3u8", ignoreCase = true))
                    setMimeType(MimeTypes.APPLICATION_M3U8)
            }.build()
    }

    fun play(song: MusicTrack, resumePositionMs: Int? = null, queueOrigin: MusicTrack = song): Boolean {
        if (blockLanPlayback()) return false
        if (library.backupRestoring || library.globalBackup.restoring) return false
        playbackCommandRevision++
        CrashReportStore.phase("audio.play.${song.platform.key}")
        RuntimeLog.track("playback.request", queueOrigin, "candidatePlatform=${song.platform.key} speed=$playbackSpeed resumeMs=${resumePositionMs ?: -1}")
        val uri = song.playableUri.trim()
        if (!(uri.startsWith("content://") || SafeNet.validAudio(uri))) {
            message = "播放地址无效：请选择已授权的本地文件或有效的公网 HTTP/HTTPS 音源"
            return false
        }
        if (!uri.startsWith("content://") && !library.settings.allowPreviewPlayback && PlaybackSources.isPreview(song)) {
            message = "当前设置不允许试听片段"
            return false
        }
        saveProgress()
        releaseEngine()
        if (resumePositionMs == null) library.statistics.restartSession()
        val local = uri.startsWith("content://")
        return try {
            val player = createEngine(song, requestAudioFocus = !library.settings.simultaneousPlayback)
            engine = player
            lyricRhythmAnalyzer.onNewSong()
            track = song
            VendorAudioEffects.onTrackChanged(context,song)
            RuntimeLog.track("playback.selected", song, "local=$local")
            if (queueIdentity?.sameSong(queueOrigin) != true) pendingSearchTrack = null
            queueIdentity = queueOrigin
            markQueueChanged()
            MusicRuntime.desktopLyrics(context).onTrackChanged(song)
            shufflePending = shufflePending.filterNot { it.sameSong(queueOrigin) }
            position = 0
            duration = song.duration.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            playing = false
            buffering = true
            message = ""
            val resumeStartup = resumePositionMs == null && library.settings.rememberProgress &&
                startupResumeUnused && restoredTrackKey == "${queueOrigin.platform.key}:${queueOrigin.id}"
            val savedPosition = (resumePositionMs ?: if (resumeStartup)
                library.savedPosition(queueOrigin).coerceAtMost(restoredPositionMs) else 0)
                .coerceAtLeast(0)
            startupResumeUnused = false
            restoredTrackKey = null
            library.saveExitProgress(queueOrigin, savedPosition)
            attachActiveListener(player, song, savedPosition)
            val item = mediaItem(song)
            player.setMediaItem(item)
            check(MediaPlaybackService.start(context)) { "系统限制后台媒体服务，请返回应用后重试" }
            player.prepare()
            player.playWhenReady = true
            library.addRecent(song)
            persistQueueIfChanged()
            MediaPlaybackService.notifyPlayerChanged()
            true
        } catch (error: Exception) {
            RuntimeLog.error("playback.media3", "platform=${song.platform.key} start failed local=$local", error)
            Log.e("NailongPlayback", "Failed to start ${if (local) "SAF" else "online"} playback", error)
            releaseEngine()
            message = "播放初始化失败：${error.message?.take(125) ?: "未知错误"}"
            false
        }
    }

    private fun describeFailure(error: PlaybackException, local: Boolean): String {
        val contextText = if (local) "本地文件" else "在线音源"
        val nonAudio = generateSequence<Throwable>(error) { it.cause }.take(8)
            .any { it is NonAudioResponseException }
        val reason = if (!local && nonAudio) "音源返回登录、授权或错误页面，并非音频文件"
            else when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "服务器拒绝请求或音源链接已过期"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "网络连接中断或超时"
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> if (local) "文件已移动或读取授权失效" else "音频链接不存在"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> if (local)
                "该文件的封装格式或解码器在当前设备上不可用"
                else "音源封装或编码不可用，将优先尝试标准音质与其他已配置音源"
            else -> "音频格式、读取权限或数据流异常"
        }
        val status = httpStatus(error)?.let { "；HTTP $it" }.orEmpty()
        return "$contextText：$reason$status（${error.errorCodeName}）"
    }

    /** Media3 wraps the actual HTTP status inside the decoder/source exception chain. */
    private fun httpStatus(error: Throwable): Int? {
        var cause: Throwable? = error
        repeat(8) {
            if (cause is HttpDataSource.InvalidResponseCodeException)
                return (cause as HttpDataSource.InvalidResponseCodeException).responseCode
            cause = cause?.cause ?: return null
        }
        return null
    }

    fun showMessage(text: String) { message = text }

    internal fun disallowedPreview(): Boolean {
        val current = track ?: return false
        return !current.playableUri.startsWith("content://") && PreviewDurationPolicy.shouldBlock(
            library.settings.allowPreviewPlayback, PlaybackSources.isPreview(current), duration.toLong(),
            maxOf(current.duration, queueOriginTrack?.duration ?: 0L))
    }

    fun playCurrent() {
        if (blockLanPlayback()) return
        if (library.backupRestoring || library.globalBackup.restoring) return
        if (disallowedPreview()) {
            queueOriginTrack?.let(::requestTrack)
            return
        }
        onPreviewInterrupted?.invoke()
        val player = engine ?: return
        playbackCommandRevision++
        updateAudioFocusPreference()
        RuntimeLog.event("playback.command", "resume ${playbackDiagnostic(player)}")
        if (!MediaPlaybackService.start(context)) { showMessage("系统限制后台媒体服务，请返回应用后重试"); return }
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
        if (overlap != null) {
            overlap?.outgoing?.play()
            staged?.player?.play()
        }
        MediaPlaybackService.notifyPlayerChanged()
    }

    fun toggle() {
        if (blockLanPlayback()) return
        val player = engine
        if (player == null) {
            (queueIdentity ?: track)?.let(::requestTrack)
            return
        }
        if (player.isPlaying || player.playWhenReady) pause() else playCurrent()
    }

    fun pause() {
        playbackCommandRevision++
        engine?.let { RuntimeLog.event("playback.command", "pause ${playbackDiagnostic(it)}") }
        if (lanGuestActive) { onLanGuestStop?.invoke(); return }
        onPreviewInterrupted?.invoke()
        persistExitProgress()
        library.statistics.finish()
        engine?.pause()
        platformReporter.finish("pause")
        if (overlap != null) {
            overlap?.outgoing?.pause()
            staged?.player?.pause()
        }
        buffering = false
        MediaPlaybackService.notifyPlayerChanged()
    }

    /** The foreground media service is the only recurring caller of this method.
     * Explicit seek, pause and lifecycle saves may also request an immediate sample. */
    fun refreshProgress() {
        if (lanGuestActive) {
            position = positionForLyrics()
            return
        }
        checkSleepTimer()
        engine?.let { player ->
            if (player.playbackState != Player.STATE_IDLE) {
                val sampled = when {
                    player.playbackState == Player.STATE_ENDED -> 0
                    player.currentPosition >= 0 -> player.currentPosition.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    else -> position
                }
                // Quantize global UI updates to 250ms, but always apply a real seek.
                // Karaoke reads its own interpolated clock and is not affected.
                if (kotlin.math.abs(sampled.toLong() - position.toLong()) >= 250L ||
                    player.playbackState == Player.STATE_ENDED) position = sampled
                val length = player.duration
                if (length != C.TIME_UNSET && length >= 0) {
                    val sampledDuration = length.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    if (duration != sampledDuration) duration = sampledDuration
                }
            }
        }
        library.statistics.observe(track, engine?.isPlaying == true, duration.toLong())
        platformReporter.observe(track, engine?.isPlaying == true, duration.toLong())
        qishuiReporter.observe(track, engine?.isPlaying == true, position.toLong(), duration.toLong())
        val now = android.os.SystemClock.elapsedRealtime()
        if (track != null && now - lastProgressWrite >= 15_000L) {
            lastProgressWrite = now
            library.saveExitProgress(queueIdentity ?: track, position)
            persistQueueIfChanged()
        }
        val active = engine
        // STATE_READY can occur while MusicRuntime is still finishing the foreground
        // resolution. Start the next plan as soon as the active audio is playing.
        if (library.settings.preloadNext && active?.isPlaying == true &&
            preloadKey == null && !MusicRuntime.resolving && !InteractionNetworkGate.isBusy()) {
            schedulePreload()
        }
        if (library.settings.preloadNext && active?.isPlaying == true &&
            active.duration > 2_000L && active.duration - active.currentPosition in 1L..10_000L &&
            !MusicRuntime.resolving && !InteractionNetworkGate.isBusy()) {
            ensureShufflePrediction()
            val next = nextCandidate()
            val key = next?.let { "${track?.libraryKey}/${it.libraryKey}" }
            if (key != null && finalPredictionKey != key && preloadJob?.isActive != true) {
                val prepared = next?.let(::freshPreloaded)
                if (prepared == null) {
                    clearPreload()
                    schedulePreload(justInTime = true)
                    finalPredictionKey = key
                } else if (staged?.ready == true || prepared.playableUri.startsWith("content://")) {
                    finalPredictionKey = key
                } else {
                    finalPredictionKey = key
                    // Near-end validation of the immediate next song has priority.
                    if (secondPreloadJob?.isActive == true) secondAttemptKey = null
                    secondPreloadJob?.cancel()
                    preloadJob = nextScope.launch {
                        val valid = AudioProbe.inspect(context, prepared)?.format?.let { it != "未知" } == true
                        if (valid && finalPredictionKey == key && preloadedTrack == prepared) {
                            preloadedAt = android.os.SystemClock.elapsedRealtime()
                            NextAddressDiagnostics.record("切歌前复核通过")
                        }
                        if (!valid && finalPredictionKey == key && preloadedTrack == prepared) {
                            NextAddressDiagnostics.record("切歌前复核失败，重新解析")
                            clearPreload()
                            schedulePreload(justInTime = true)
                            finalPredictionKey = key
                        }
                    }
                }
            }
        }
        if (active != null) scheduleBrushSecond(active)
        tickTransition()
    }

    /** Side-effect-free clock for the optional desktop lyric window. Never posts UI state. */
    fun positionForLyrics(): Int = engine?.let { player ->
        val sample = if (player.playbackState != Player.STATE_IDLE) player.currentPosition else -1L
        if (sample >= 0L) sample.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else position
    } ?: position

    /** Sample on the application looper at a low frequency; rendering interpolates locally. */
    internal fun lyricClockAnchor(nowMs: Long): PlaybackUiAnchor {
        val current = engine
        return PlaybackUiAnchor(positionForLyrics().toLong(), nowMs,
            current?.isPlaying == true, current?.playbackParameters?.speed ?: 1f,
            duration.toLong(), lyricClockRevision)
    }

    fun updateAudioFocusPreference() {
        val attributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build()
        val current = engine
        // Speculative/overlapping players must never own focus.
        overlap?.outgoing?.takeIf { it !== current }?.setAudioAttributes(attributes, false)
        staged?.player?.takeIf { it !== current }?.setAudioAttributes(attributes, false)
        current?.setAudioAttributes(attributes, !library.settings.simultaneousPlayback)
        RuntimeLog.event("playback.focus", "manageFocus=${!library.settings.simultaneousPlayback} " +
            "active=${current != null}")
    }

    fun seekTo(ms: Int) {
        if (blockLanPlayback()) return
        val target = if (duration > 0) ms.coerceIn(0, duration) else ms.coerceAtLeast(0)
        discardStage()
        engine?.seekTo(target.toLong())
        lyricClockRevision++
        position = target
        MediaPlaybackService.notifyPlayerChanged()
    }

    fun saveProgress() {
        // Preserve millisecond-accurate recovery even though visible UI updates are bucketed.
        refreshProgress()
        position = positionForLyrics()
    }

    fun persistExitProgress() {
        if (lanGuestActive) return
        saveProgress()
        library.saveExitProgress(queueIdentity ?: track, position)
        persistQueueIfChanged()
    }

    private fun releaseEngine() {
        playbackCommandRevision++
        engine?.let { RuntimeLog.event("playback.command", "release ${playbackDiagnostic(it)}") }
        platformReporter.finish("change_queue")
        qishuiReporter.finish("change_queue")
        clearPreload()
        discardStage()
        library.statistics.finish()
        clearBufferingTimeout()
        stopHaptics()
        engine?.let { hapticSlots.remove(it); it.release() }
        hapticSlots.clear()
        engine = null
        lyricRhythmAnalyzer.reset()
        lyricRhythmAnalyzer.clock.clear()
        playing = false
        buffering = false
        position = 0
        duration = 0
    }

    fun release() {
        cancelSleepTimer()
        persistExitProgress()
        // [PERF-P0-3] onStop/onDestroy final flush: cancel the debounce and write the last
        // revision on IO so no queue change is lost when the player is torn down.
        flushQueuePersist(final = true)
        library.statistics.finish()
        MusicRuntime.desktopLyrics(context).onTrackChanged(null)
        releaseEngine()
        bluetoothDisconnectHandler.removeCallbacksAndMessages(null)
        nextScope.cancel()
        runCatching { audioManager.unregisterAudioDeviceCallback(bluetoothDeviceCallback) }
        track = null
        VendorAudioEffects.onTrackChanged(context,null)
        onTrackRequest = null
        onRemotePlaybackFailure = null
        onPlaybackReady = null
        onPreviewReady = null
        onPreviewInterrupted = null
        onResolveNextTrack = null
        onTransitionPromoted = null
    }
}
