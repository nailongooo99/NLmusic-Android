package com.apple.android.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.render.Backdrop

@Composable
internal fun PlayerSourceSpeedRow(player: AudioPlayer, backdrop: Backdrop, onSource: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    var effects by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (player.track?.platform in setOf(Platform.NETEASE, Platform.KUGOU)) {
            AppIconButton(onClick = { effects = true }, backdrop = backdrop) {
                AppIcon("slider.horizontal.3", "音效选择", size = 20.dp)
            }
        }
        AppButton(onClick = onSource) { Text("音源优选") }
        AppIconButton(onClick = { choosing = true }, backdrop = backdrop) {
            AppIcon("speedometer", "倍速播放 ${player.playbackSpeed}x", size = 20.dp)
        }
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
