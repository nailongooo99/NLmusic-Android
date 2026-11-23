package com.apple.android.music

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import android.media.AudioManager
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.mutableFloatStateOf
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * The LX Mobile playback chain uses react-native-track-player (Android: ExoPlayer), not
 * android.media.MediaPlayer. Keep local SAF URIs and HTTPS media in the same buffered player,
 * but let DefaultDataSource choose ContentDataSource vs. HTTP for each URI.
 * All methods must be called on the main thread (including MediaSession callbacks).
 */
@OptIn(UnstableApi::class)
class AudioPlayer(private val context: Context, private val library: UserData) {
    private var engine: ExoPlayer? = null
    // LX playerEvent.ts starts a 25-second loading watchdog; HTTP read timeouts alone
    // do not catch a server that connects but keeps the player buffering indefinitely.
    private val bufferingHandler = Handler(Looper.getMainLooper())
    private var bufferingTimeout: Runnable? = null
    private fun clearBufferingTimeout() {
        bufferingTimeout?.let(bufferingHandler::removeCallbacks)
        bufferingTimeout = null
    }
    private var queueState by mutableStateOf<List<MusicTrack>>(emptyList())
    val queue: List<MusicTrack> get() = queueState
    private var modeState by mutableStateOf(library.playMode())
    val mode: PlaybackMode get() = modeState
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    var volume by mutableFloatStateOf(readVolume())
        private set

    // System volume buttons are independent of playback position. This receiver reads
    // volume only when Android reports a change, even if music is paused.
    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == "android.media.VOLUME_CHANGED_ACTION") syncVolume()
        }
    }
    init {
        runCatching {
            context.applicationContext.registerReceiver(volumeReceiver,
                IntentFilter("android.media.VOLUME_CHANGED_ACTION"), Context.RECEIVER_EXPORTED)
        }.onFailure { Log.w("NailongPlayback", "Volume broadcast unavailable", it) }
    }
    private val shuffleHistory = ArrayDeque<MusicTrack>()
    private var shufflePending by mutableStateOf<List<MusicTrack>>(emptyList())
    private var restoredTrackKey: String? = null
    private var restoredPositionMs = 0
    private var startupResumeUnused = false

    private fun readVolume(): Float = runCatching {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }.getOrDefault(0f).coerceIn(0f, 1f)

    fun syncVolume() {
        val sampled = readVolume()
        if (volume != sampled) volume = sampled
    }

    fun changeVolume(value: Float) {
        val target = value.coerceIn(0f, 1f)
        runCatching {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, kotlin.math.round(target * max).toInt(), 0)
        }
        volume = readVolume()
    }

    fun setMode(next: PlaybackMode) {
        modeState = next
        library.savePlayMode(next)
        shuffleHistory.clear()
        shufflePending = if (next == PlaybackMode.SHUFFLE) queue.filterNot { song ->
            track?.let { song.sameSong(it) } == true }.shuffled() else emptyList()
    }

    fun upcoming(): List<MusicTrack> {
        val current = track ?: return queue
        val index = queue.indexOfFirst { it.sameSong(current) }
        if (index < 0) return queue
        return when (mode) {
            PlaybackMode.REPEAT_ONE -> listOf(queue[index])
            PlaybackMode.SHUFFLE -> shufflePending.filterNot { it.sameSong(current) }.ifEmpty { queue.filterNot { it.sameSong(current) } }
            PlaybackMode.REPEAT_ALL -> queue.drop(index + 1) + queue.take(index + 1)
            PlaybackMode.ORDER -> queue.drop(index + 1)
        }
    }

    fun removeQueueItem(song: MusicTrack) {
        queueState = queue.filterNot { it.sameSong(song) }
        shufflePending = shufflePending.filterNot { it.sameSong(song) }
        shuffleHistory.removeAll { it.sameSong(song) }
        // Removing a queue entry must not stop the track already playing.
        MediaPlaybackService.notifyPlayerChanged()
    }

    fun moveQueueItem(song: MusicTrack, direction: Int) {
        val index = queue.indexOfFirst { it.sameSong(song) }
        val target = index + direction
        if (index < 0 || target !in queue.indices) return
        queueState = queue.toMutableList().apply { add(target, removeAt(index)) }
    }

    fun requestTrack(song: MusicTrack) {
        val callback = onTrackRequest
        if (callback != null) callback(song)
        else if (song.playableUri.isNotBlank()) play(song)
        else showMessage("请返回应用以解析歌曲的音源")
    }
    var onTrackRequest: ((MusicTrack) -> Unit)? = null
    var onRemotePlaybackFailure: ((MusicTrack, String) -> Unit)? = null
    var onPlaybackReady: ((MusicTrack) -> Unit)? = null

    var track by mutableStateOf<MusicTrack?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var position by mutableIntStateOf(0)
        private set
    var duration by mutableIntStateOf(0)
        private set
    var message by mutableStateOf("")
        private set

    fun setQueue(items: List<MusicTrack>) {
        queueState = items.distinctBy { it.platform.key + ":" + it.id }
        shuffleHistory.clear()
        shufflePending = if (mode == PlaybackMode.SHUFFLE) queue.shuffled() else emptyList()
    }

    /** Restore only the compact player state; the last song never starts playing by itself. */
    fun restoreLastTrack(song: MusicTrack?) {
        if (track != null || song == null) return
        queueState = (library.recent.toList().ifEmpty { listOf(song) })
            .distinctBy { "${it.platform.key}:${it.id}" }
        track = song
        restoredTrackKey = "${song.platform.key}:${song.id}"
        restoredPositionMs = library.savedPosition(song.playableUri).coerceAtMost(song.duration
            .takeIf { it > 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: Int.MAX_VALUE)
        startupResumeUnused = restoredPositionMs > 0
        position = restoredPositionMs
        duration = song.duration.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        playing = false
        buffering = false
    }

    fun replaceQueueTrack(old: MusicTrack, replacement: MusicTrack) {
        val index = queue.indexOfFirst { it.sameSong(old) }
        queueState = if (index < 0) (listOf(replacement) + queue).distinctBy { "${it.platform.key}:${it.id}" }
            else queue.toMutableList().also { it[index] = replacement }
    }

    fun skip(direction: Int, automatic: Boolean = false) {
        val current = track ?: return
        // LX's single-repeat is an end-of-track policy, not a prohibition on manual skip.
        if (automatic && mode == PlaybackMode.REPEAT_ONE) {
            seekTo(0)
            playCurrent()
            return
        }
        val index = queue.indexOfFirst { it.sameSong(current) }
        val next = when {
            queue.isEmpty() -> null
            mode == PlaybackMode.SHUFFLE -> if (direction < 0) {
                if (shuffleHistory.isNotEmpty()) shuffleHistory.removeLast().also {
                    shufflePending = listOf(current) + shufflePending.filterNot { it.sameSong(current) }
                } else null
            } else {
                val remaining = shufflePending.filterNot { it.sameSong(current) }
                shufflePending = remaining.ifEmpty { queue.filterNot { it.sameSong(current) }.shuffled() }
                shufflePending.firstOrNull()
            }
            index < 0 -> if (direction > 0) queue.firstOrNull() else null
            mode == PlaybackMode.REPEAT_ALL -> queue[Math.floorMod(index + direction, queue.size)]
            else -> queue.getOrNull(index + direction)
        }
        if (next == null) {
            if (automatic && mode == PlaybackMode.SHUFFLE && queue.size == 1 && index == 0) {
                seekTo(0); playCurrent()
            } else if (!automatic) message = if (direction > 0) "已经是最后一首" else "已经是第一首"
            return
        }
        if (next.sameSong(current)) {
            library.statistics.restartSession()
            seekTo(0); playCurrent()
            return
        }
        if (mode == PlaybackMode.SHUFFLE && direction > 0) {
            shuffleHistory.addLast(current)
            if (shuffleHistory.size > 500) shuffleHistory.removeFirst()
        }
        requestTrack(next)
    }

    fun play(song: MusicTrack, resumePositionMs: Int? = null): Boolean {
        val uri = song.playableUri.trim()
        if (!(uri.startsWith("content://") || SafeNet.validHttps(uri))) {
            message = "播放地址无效：请选择已授权的本地文件或有效的 HTTPS 音源"
            return false
        }
        saveProgress()
        releaseEngine()
        val local = uri.startsWith("content://")
        return try {
            // LX Mobile's TrackPlayer sends a mobile User-Agent, not a forced platform
            // Referer. Third-party audio CDNs may reject a mismatched Referer with 403.
            val http = DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Linux; Android 10; Pixel 3) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/79.0.3945.79 Mobile Safari/537.36")
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(25_000)
                .setAllowCrossProtocolRedirects(false) // Never silently downgrade HTTPS.
                .setDefaultRequestProperties(if (local) emptyMap() else mapOf("Accept" to "*/*"))
            val data = DefaultDataSource.Factory(context, http)
            val cachedData: DataSource.Factory = if (local) data else CacheDataSource.Factory()
                .setCache(MusicResourceCache.audioCache(context))
                .setUpstreamDataSourceFactory(data)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            val player = ExoPlayer.Builder(context)
                .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
                .setMediaSourceFactory(DefaultMediaSourceFactory(cachedData))
                .setAudioAttributes(AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA).build(), !library.settings.simultaneousPlayback)
                .setHandleAudioBecomingNoisy(true)
                .build()
            engine = player
            track = song
            MusicRuntime.desktopLyrics(context).onTrackChanged(song)
            shufflePending = shufflePending.filterNot { it.sameSong(song) }
            position = 0
            duration = song.duration.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            playing = false
            buffering = true
            message = ""
            val resumeStartup = resumePositionMs == null && startupResumeUnused &&
                restoredTrackKey == "${song.platform.key}:${song.id}"
            val savedPosition = (resumePositionMs ?: if (resumeStartup) restoredPositionMs else 0)
                .coerceAtLeast(0)
            startupResumeUnused = false
            restoredTrackKey = null
            library.forgetExitProgress()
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
                        Log.w("NailongPlayback", "Buffering timed out for current track")
                        MediaPlaybackService.notifyPlayerChanged()
                        onRemotePlaybackFailure?.invoke(song, message)
                    }
                }
                bufferingTimeout = watchdog
                bufferingHandler.postDelayed(watchdog, 25_000L)
            }
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (engine !== player) return
                    buffering = state == Player.STATE_BUFFERING
                    if (state == Player.STATE_BUFFERING) armBufferingTimeout()
                    else clearBufferingTimeout()
                    when (state) {
                        Player.STATE_READY -> {
                            onPlaybackReady?.invoke(song)
                            val available = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
                            if (available != null) duration = available.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                            if (resumePending) {
                                resumePending = false
                                val safeResume = savedPosition.toLong().coerceAtMost(
                                    (available ?: Long.MAX_VALUE).let { if (it == Long.MAX_VALUE) it else (it - 1000L).coerceAtLeast(0) })
                                if (safeResume > 0) player.seekTo(safeResume)
                            }
                        }
                        Player.STATE_ENDED -> {
                            if (playing) library.statistics.observe(track, true)
                            library.statistics.restartSession()
                            playing = false
                            buffering = false
                            position = 0
                            library.forgetExitProgress()
                            MediaPlaybackService.notifyPlayerChanged()
                            skip(1, automatic = true)
                        }
                    }
                    MediaPlaybackService.notifyPlayerChanged()
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (engine !== player) return
                    if (playWhenReady && player.playbackState == Player.STATE_BUFFERING)
                        armBufferingTimeout()
                    else clearBufferingTimeout()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (engine !== player) return
                    if (playing != isPlaying) {
                        // Account for the final audible fraction on pause, focus loss
                        // or buffering without waiting for the next service tick.
                        if (playing) library.statistics.observe(track, true)
                        library.statistics.observe(track, isPlaying)
                    }
                    playing = isPlaying
                    if (isPlaying) buffering = false
                    MediaPlaybackService.notifyPlayerChanged()
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (engine !== player) return
                    playing = false
                    buffering = false
                    clearBufferingTimeout()
                    refreshProgress() // LX retries URLs from the current playback position.
                    message = describeFailure(error, local)
                    // Keep the diagnostic in logcat rather than erasing the underlying error.
                    Log.e("NailongPlayback", "${error.errorCodeName} status=${httpStatus(error)} local=$local", error)
                    MediaPlaybackService.notifyPlayerChanged()
                    if (!local && !recoveryNotified && error.errorCode in 2000..4999) {
                        recoveryNotified = true
                        onRemotePlaybackFailure?.invoke(song, message)
                    }
                }
            })
            val item = MediaItem.Builder().setUri(Uri.parse(uri)).apply {
                if (!local && Uri.parse(uri).path.orEmpty().endsWith(".m3u8", ignoreCase = true))
                    setMimeType(MimeTypes.APPLICATION_M3U8)
            }.build()
            player.setMediaItem(item)
            player.prepare()
            player.playWhenReady = true
            library.addRecent(song)
            MediaPlaybackService.start(context)
            MediaPlaybackService.notifyPlayerChanged()
            true
        } catch (error: Exception) {
            Log.e("NailongPlayback", "Failed to start ${if (local) "SAF" else "HTTPS"} playback", error)
            releaseEngine()
            message = "播放初始化失败：${error.message?.take(125) ?: "未知错误"}"
            false
        }
    }

    private fun describeFailure(error: PlaybackException, local: Boolean): String {
        val contextText = if (local) "本地文件" else "在线音源"
        val reason = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "服务器拒绝请求或音源链接已过期"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "网络连接中断或超时"
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> if (local) "文件已移动或读取授权失效" else "音频链接不存在"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "该文件的封装格式或解码器在当前设备上不可用"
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

    fun playCurrent() {
        val player = engine ?: return
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
        MediaPlaybackService.notifyPlayerChanged()
    }

    fun toggle() {
        val player = engine
        if (player == null) {
            track?.let(::requestTrack)
            return
        }
        if (player.isPlaying || player.playWhenReady) pause() else playCurrent()
    }

    fun pause() {
        saveProgress()
        library.statistics.finish()
        engine?.pause()
        buffering = false
        MediaPlaybackService.notifyPlayerChanged()
    }

    /** The foreground media service is the only recurring caller of this method.
     * Explicit seek, pause and lifecycle saves may also request an immediate sample. */
    fun refreshProgress() {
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
        library.statistics.observe(track, engine?.isPlaying == true)
    }

    /** Side-effect-free clock for the optional desktop lyric window. Never posts UI state. */
    fun positionForLyrics(): Int = engine?.let { player ->
        if (player.playbackState != Player.STATE_IDLE && player.currentPosition >= 0L)
            player.currentPosition.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        else position
    } ?: position

    fun updateAudioFocusPreference() {
        engine?.setAudioAttributes(AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(),
            !library.settings.simultaneousPlayback)
    }

    fun seekTo(ms: Int) {
        val target = if (duration > 0) ms.coerceIn(0, duration) else ms.coerceAtLeast(0)
        engine?.seekTo(target.toLong())
        position = target
        MediaPlaybackService.notifyPlayerChanged()
    }

    fun saveProgress() {
        // Preserve millisecond-accurate recovery even though visible UI updates are bucketed.
        refreshProgress()
        position = positionForLyrics()
    }

    fun persistExitProgress() {
        saveProgress()
        library.saveExitProgress(track?.playableUri.orEmpty(), position)
    }

    private fun releaseEngine() {
        library.statistics.finish()
        clearBufferingTimeout()
        engine?.release()
        engine = null
        playing = false
        buffering = false
        position = 0
        duration = 0
    }

    fun release() {
        persistExitProgress()
        library.statistics.finish()
        MusicRuntime.desktopLyrics(context).onTrackChanged(null)
        releaseEngine()
        track = null
        onTrackRequest = null
        onRemotePlaybackFailure = null
        onPlaybackReady = null
    }
}
