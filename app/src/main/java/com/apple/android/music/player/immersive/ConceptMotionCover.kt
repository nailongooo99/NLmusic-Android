package com.apple.android.music

import android.graphics.Matrix
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** Optional, authenticated provider motion artwork. Missing media, decoder errors,
 * reduced motion or backgrounding all retain the static album palette composition.
 * This decoder has no audio track, notification, session or audio focus.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun ConceptMotionCover(song: MusicTrack, palette: ImmersiveArtworkPolicy.Palette,
    enabled: Boolean, running: Boolean, fadeFraction: Float, modifier: Modifier = Modifier) {
    if (!enabled || song.platform != Platform.NETEASE || song.playableUri.startsWith("content://")) return
    val context = LocalContext.current.applicationContext
    val motionUrl by produceState<String?>(null, song.libraryKey) {
        val session = MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE)
        if (session != null) {
            try {
                val url = runInterruptible(Dispatchers.IO) { NeteaseAccountSession(context, session).dynamicCover(song.id) }
                if (MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE) == session) value = url
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { value = null }
        } else {
            value = null
        }
    }
    val url = motionUrl ?: return
    key(url) {
        ConceptMotionDecoder(context, url, palette, running, fadeFraction, modifier)
    }
}

// Keep early returns outside Compose's inline key lambda. An unavailable decoder
// simply leaves the static artwork visible; there is no non-local return target.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun ConceptMotionDecoder(context: android.content.Context, url: String,
    palette: ImmersiveArtworkPolicy.Palette, running: Boolean, fadeFraction: Float, modifier: Modifier) {
    var firstFrame by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var videoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    val decoder = remember(context, url) {
        runCatching {
            ExoPlayer.Builder(context).build().apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
                setAudioAttributes(AudioAttributes.DEFAULT, false)
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(url))
            }
        }.getOrNull()
    } ?: return
    DisposableEffect(decoder) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { firstFrame = true }
            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
            override fun onPlayerError(error: PlaybackException) { failed = true; firstFrame = false }
        }
        decoder.addListener(listener)
        decoder.prepare()
        onDispose {
            decoder.removeListener(listener)
            decoder.clearVideoSurface()
            decoder.release()
        }
    }
    LaunchedEffect(decoder, running, failed) { decoder.playWhenReady = running && !failed }
    if (!failed) Box(modifier) {
        AndroidView(factory = { viewContext ->
            TextureView(viewContext).also { view ->
                decoder.setVideoTextureView(view)
            }
        }, update = { view ->
            view.alpha = if (firstFrame) 1f else 0f
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            if (w > 0 && h > 0 && videoSize.width > 0 && videoSize.height > 0) {
                val ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                val viewRatio = w / h
                view.setTransform(Matrix().apply {
                    setScale(maxOf(1f, ratio / viewRatio), maxOf(1f, viewRatio / ratio), w / 2, h / 2)
                })
            }
        }, modifier = Modifier.matchParentSize())
        // Keep the video fully visible above the transport, then blend into the
        // album-derived control surface. Static artwork remains until first frame.
        if (firstFrame) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, (fadeFraction.coerceIn(.25f, .95f)*.58f) to Color.Transparent,
            fadeFraction.coerceIn(.25f, .95f) to Color(palette.middle), 1f to Color(palette.bottom))))
    }
}
