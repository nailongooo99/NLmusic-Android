package com.apple.android.music

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** A bounded, silent preparation check. It does not touch the active player,
 * audio focus, playback statistics or a remote stream's persistent cache. */
@OptIn(UnstableApi::class)
internal object SourceMediaCheck {
    private val permits = Semaphore(2)

    enum class Result {
        FULL, PREVIEW, INVALID, TIMEOUT, NETWORK_ERROR, AUTH_ERROR, FORMAT_ERROR, PLAYER_ERROR;
        fun quarantineKind() = when (this) {
            TIMEOUT, NETWORK_ERROR -> FailedAudioAddresses.Kind.TEMP_NETWORK
            AUTH_ERROR -> FailedAudioAddresses.Kind.AUTH
            FORMAT_ERROR -> FailedAudioAddresses.Kind.FORMAT
            INVALID -> FailedAudioAddresses.Kind.INVALID_MEDIA
            else -> FailedAudioAddresses.Kind.UNKNOWN
        }
    }
    suspend fun ready(context: Context, song: MusicTrack): Boolean = check(context, song) == Result.FULL
    suspend fun check(context: Context, song: MusicTrack): Result = permits.withPermit {
        val uri = song.playableUri
        RuntimeLog.count("mediaChecks")
        if (!uri.startsWith("content://") && !SafeNet.validAudio(uri)) return@withPermit Result.INVALID
        val cacheOnly = runCatching { org.json.JSONObject(song.extra).optBoolean("nlmusicCachedOnly") }.getOrDefault(false)
        val cache = if (cacheOnly) withContext(Dispatchers.IO) { MusicResourceCache.audioCache(context) } else null
        withContext(Dispatchers.Main.immediate) {
            val data: DataSource.Factory = if (cache != null) CacheDataSource.Factory().setCache(cache)
                else DefaultDataSource.Factory(context, SourceTransport.mediaFactory(5_000, 8_000, song.platform))
            val player = ExoPlayer.Builder(context)
                .setLoadControl(DefaultLoadControl.Builder()
                    .setBufferDurationsMs(1000, 2500, 500, 500)
                    .setTargetBufferBytes(1024 * 1024).build())
                .setMediaSourceFactory(DefaultMediaSourceFactory(data))
                .build()
            try {
                player.playWhenReady = false
                player.volume = 0f
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                withTimeoutOrNull(SourceResolutionPolicy.MEDIA_MS) {
                    suspendCancellableCoroutine<Result> { result ->
                        fun finish(value: Result) {
                            if (result.isActive) result.resume(value)
                        }
                        player.addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(state: Int) {
                                if (state == Player.STATE_READY) {
                                    val hasAudio = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                                    val actual = player.duration
                                    val preview = (!uri.startsWith("content://") || PlaybackRecoveryFiles.isUri(uri)) && actual != C.TIME_UNSET &&
                                        actual > 0 && PreviewDurationPolicy.isPreview(actual, song.duration)
                                    val buffered = player.bufferedPosition > 0 || player.totalBufferedDuration > 0
                                    finish(when {
                                        !hasAudio || !buffered -> Result.INVALID
                                        preview || PlaybackSources.isPreview(song) -> Result.PREVIEW
                                        (!uri.startsWith("content://") || PlaybackRecoveryFiles.isUri(uri)) &&
                                            song.duration > 0 && (actual == C.TIME_UNSET || actual <= 0L) -> Result.INVALID
                                        (!uri.startsWith("content://") || PlaybackRecoveryFiles.isUri(uri)) &&
                                            song.duration >= 30_000L && actual < song.duration * 0.80 -> Result.INVALID
                                        else -> Result.FULL
                                    })
                                } else if (state == Player.STATE_ENDED) finish(Result.INVALID)
                            }
                            override fun onPlayerError(error: PlaybackException) {
                                val http = generateSequence(error as Throwable) { it.cause?.takeUnless { cause -> cause === it } }
                                    .take(8).filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                                    .firstOrNull()?.responseCode
                                RuntimeLog.error("source.media", "platform=" + song.platform.key +
                                    " address=" + RuntimeLog.sourceId(song.playableUri) +
                                    " error=" + error.errorCodeName + " HTTP=" + (http ?: "-"), error)
                                finish(when {
                                    http == 401 || http == 403 -> Result.AUTH_ERROR
                                    http == 429 || (http != null && http >= 500) -> Result.NETWORK_ERROR
                                    http != null -> Result.INVALID
                                    LxHttpPolicy.failure(error).startsWith("NETWORK_") -> Result.NETWORK_ERROR
                                    error.errorCodeName.contains("DECOD", true) || error.errorCodeName.contains("FORMAT", true) -> Result.FORMAT_ERROR
                                    else -> Result.PLAYER_ERROR
                                })
                            }
                        })
                        player.setMediaItem(MediaItem.Builder().setUri(Uri.parse(uri)).apply {
                            val format = runCatching { org.json.JSONObject(song.extra).optString("nlmusicArchiveFormat") }.getOrDefault("")
                            if (uri.startsWith("content://") && format.isNotBlank()) setMimeType(DownloadRules.mime(format))
                            if (Uri.parse(uri).path.orEmpty().endsWith(".m3u8", true)) setMimeType(MimeTypes.APPLICATION_M3U8)
                        }.build())
                        player.prepare()
                    }
                } ?: Result.TIMEOUT
            } finally { player.release() }
        }
    }
}
