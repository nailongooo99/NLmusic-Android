package com.apple.android.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.render.Backdrop

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerSourceSpeedRow(
    player: AudioPlayer, backdrop: Backdrop, user: UserData,
    modifier: Modifier = Modifier, showFavorite: Boolean = true,
    compactToolbar: Boolean = false, trailing: @Composable () -> Unit = {},
    onSource: () -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    var effects by remember { mutableStateOf(false) }
    val ink = LocalBrushControlColors.current?.content ?: androidx.compose.ui.graphics.Color.White.copy(alpha = .85f)
    FlowRow(modifier = modifier,
        horizontalArrangement = if (compactToolbar) Arrangement.spacedBy(4.dp, Alignment.End)
            else Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (player.track?.platform in setOf(Platform.NETEASE, Platform.KUGOU)) {
            AppIconButton(onClick = { effects = true }, backdrop = backdrop, size = 44.dp, sampleBackdrop = !compactToolbar) {
                AppIcon("slider.horizontal.3", "音效选择", size = 20.dp)
            }
        }
        if (compactToolbar) AppIconButton(onClick = onSource, size = 44.dp, backdrop = backdrop, sampleBackdrop = false) {
            AppIcon("waveform", "音源优选", tint = ink, size = 20.dp)
        } else AppButton(onClick = onSource) { Text("音源优选") }
        AppIconButton(onClick = { choosing = true }, backdrop = backdrop, size = 44.dp, sampleBackdrop = !compactToolbar) {
            AppIcon("speedometer", "倍速播放 ${player.playbackSpeed}x", size = 20.dp)
        }
        (player.queueOriginTrack ?: player.track)?.let { song ->
            val favorite = user.isFavorite(song)
            if (showFavorite) AppIconButton(onClick = { user.addFavorite(song) }, size = 44.dp, backdrop = backdrop) {
                AppIcon(if (favorite) "heart.fill" else "heart",
                    if (favorite) "取消收藏" else "收藏",
                    tint = if (favorite) androidx.compose.ui.graphics.Color(0xFFFF4D6D)
                        else androidx.compose.ui.graphics.Color.White.copy(alpha = .7f))
            }
            PlayerDownloadAction(song, user, backdrop)
        }
        trailing()
    }
    if (effects) VendorEffectsDialog { effects = false }
    if (choosing) AppAlertDialog(onDismissRequest = { choosing = false }, title = "倍速播放",
        message = "当前 ${player.playbackSpeed}x") {
        AdaptiveChoiceRows(listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f), 3, 76) { speed, modifier ->
            AppButton(onClick = { player.changePlaybackSpeed(speed); choosing = false }, modifier = modifier) {
                Text("${if (speed == 1f || speed == 2f) speed.toInt().toString() else speed.toString()}x${if (speed == player.playbackSpeed) "  ✓" else ""}")
            }
        }
    }
}

/** Keep native Glasmio/COUI buttons; adapt the count to actual scaled content width. */
@Composable
internal fun <T> AdaptiveChoiceRows(
    choices: List<T>, maxColumns: Int, minCellDp: Int,
    item: @Composable (T, Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = ((maxWidth.value + 6f) / (minCellDp * fontScale + 6f))
            .toInt().coerceIn(1, maxColumns)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in choices.chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (choice in row) item(choice, Modifier.weight(1f))
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
