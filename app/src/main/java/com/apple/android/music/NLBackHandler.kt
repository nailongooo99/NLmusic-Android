package com.apple.android.music

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.collect

internal val LocalPredictiveBack = compositionLocalOf { true }
internal val LocalTransparentBackgroundControls = compositionLocalOf { false }

/** Only commit navigation on gesture completion; cancellation restores the original screen. */
@Composable
internal fun NLBackHandler(enabled: Boolean = true, onProgress: (Float) -> Unit = {}, onBack: () -> Unit) {
    val predictive = LocalPredictiveBack.current
    val back = rememberUpdatedState(onBack)
    val progress = rememberUpdatedState(onProgress)
    if (predictive) {
        PredictiveBackHandler(enabled = enabled) { events ->
            try {
                events.collect { progress.value(it.progress.coerceIn(0f, 1f)) }
                back.value()
            } finally { progress.value(0f) }
        }
    } else BackHandler(enabled = enabled) { back.value() }
}
