package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.suqi8.coui.kmp.basic.IntentSlider
import io.github.suqi8.coui.kmp.basic.IntentSliderDefaults
import io.github.suqi8.coui.kmp.basic.IntentSliderPlaybackState
import io.github.suqi8.coui.kmp.basic.IntentSliderSize
import kotlin.math.roundToInt

/** One pending gesture per actual source and displayed queue item; never seek a
 * different track after auto-next, a page swipe or a source replacement. */
@Composable
internal fun BrushSeekBar(song: MusicTrack, player: AudioPlayer, colors: BrushControlColors, enabled: Boolean) {
    val source = player.track
    val current = player.queueOriginTrack?.sameSong(song) == true
    val duration = if (current) player.duration.coerceAtLeast(0) else 0
    val canSeek = enabled && current && player.canSeekCurrent() && !MusicRuntime.resolving && duration > 0
    var pending by remember(song.libraryKey, source?.libraryKey, source?.playableUri, canSeek) { mutableStateOf<Float?>(null) }
    val position = pending?.let { (it * duration).roundToInt() }
        ?: if (current) player.position.coerceIn(0, duration) else 0
    val ratio = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val finish = {
        val target = pending
        pending = null
        if (target != null && canSeek && player.queueOriginTrack?.sameSong(song) == true &&
            player.track?.playableUri == source?.playableUri && player.canSeekCurrent()) {
            player.seekTo((target.coerceIn(0f, 1f) * player.duration).roundToInt())
        }
    }
    Column(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(18.dp))
        .padding(horizontal = 12.dp, vertical = 4.dp)) {
        if (LocalColorOsFluidStyle.current) {
            IntentSlider(value = ratio, onValueChange = { if (canSeek) pending = it },
                enabled = canSeek, modifier = Modifier.fillMaxWidth(), showThumb = true,
                materialBackdrop = false, size = IntentSliderSize.Default,
                playbackState = if (current && player.playing) IntentSliderPlaybackState.Playing else IntentSliderPlaybackState.Paused,
                colors = IntentSliderDefaults.intentSliderColors(backgroundColor = Color(0xFF92929B),
                    progressColor = colors.content, secondaryProgressColor = Color(0xFF92929B),
                    thumbColor = colors.content), onValueChangeFinished = finish)
        } else {
            GlasmioSlider(value = ratio, onValueChange = { if (canSeek) pending = it },
                modifier = Modifier.fillMaxWidth(), enabled = canSeek, backdrop = emptyBackdrop(),
                contrastInk = colors.content, onValueChangeFinished = finish, onValueChangeCancelled = { pending = null })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(brushSeekTime(position), color = colors.content, style = AppTypography.caption2)
            Text(brushSeekTime(duration), color = colors.content, style = AppTypography.caption2)
        }
    }
}
private fun brushSeekTime(ms: Int) = "%d:%02d".format(java.util.Locale.ROOT, ms / 60_000, ms / 1000 % 60)
