package com.apple.android.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One shared speed chooser for the direct player actions. */
@Composable
internal fun PlaybackSpeedDialog(player: AudioPlayer, onClose: () -> Unit) {
    AppAlertDialog(onDismissRequest = onClose, title = "倍速播放", message = "当前 ${player.playbackSpeed}x") {
        AdaptiveChoiceRows(listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f), 3, 76) { speed, modifier ->
            AppButton(onClick = { player.changePlaybackSpeed(speed); onClose() }, modifier = modifier) {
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
