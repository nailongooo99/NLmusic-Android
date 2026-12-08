package com.apple.android.music

import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView

internal val LocalTapHaptics = staticCompositionLocalOf { true }

@Composable
internal fun ApplySystemTapFeedbackSetting(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        val previous = view.isHapticFeedbackEnabled
        view.isHapticFeedbackEnabled = enabled && previous
        onDispose { view.isHapticFeedbackEnabled = previous }
    }
}

@Composable
internal fun rememberTapFeedback(): () -> Unit {
    val view = LocalView.current
    val enabled = rememberUpdatedState(LocalTapHaptics.current)
    return { if (enabled.value) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
}

@Composable
internal fun ModifierTapFeedback(onClick: (() -> Unit)?): (() -> Unit)? {
    val feedback = rememberTapFeedback()
    return onClick?.let { action -> { feedback(); action() } }
}
