package com.apple.android.music

import android.os.Build
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

internal val LocalPredictiveBack = compositionLocalOf { false }
internal val LocalTransparentBackgroundControls = compositionLocalOf { false }

/** API 33 only delivers completion; API 34+ delivers the platform's actual gesture stream.
 * No hidden APIs or OEM-specific reflection. Children (dialogs, player, search) register last.
 * Only commit on normal flow completion; cancellation settles back to the same content.
 */
@Composable
internal fun NLBackHandler(
    enabled: Boolean = true,
    onProgress: (Float) -> Unit = {},
    onEvent: (suspend (BackEventCompat) -> Unit)? = null,
    onGestureEnd: ((Boolean) -> Unit)? = null,
    resetOnCommit: Boolean = true,
    ownerKey: Any? = null,
    onBack: () -> Unit,
) {
    val predictive = LocalPredictiveBack.current && Build.VERSION.SDK_INT >= 34
    val enabledNow by rememberUpdatedState(enabled)
    val predictiveNow by rememberUpdatedState(predictive)
    val back by rememberUpdatedState(onBack)
    val currentOwner by rememberUpdatedState(ownerKey)
    val progress by rememberUpdatedState(onProgress)
    val event by rememberUpdatedState(onEvent)
    val gestureEnd by rememberUpdatedState(onGestureEnd)
    val resetCommit by rememberUpdatedState(resetOnCommit)
    val scope = rememberCoroutineScope()
    var settling by remember { mutableStateOf<Job?>(null) }

    BackHandler(enabled = enabled && !predictive) { if (enabledNow) back() }
    PredictiveBackHandler(enabled = enabled && predictive) { events ->
        settling?.cancel()
        val initialOwner = currentOwner
        var last = 0f
        var lastTime = 0L
        var velocity = 0f
        var committed = false
        try {
            if (!enabledNow || !predictiveNow || initialOwner != currentOwner) throw CancellationException("Back owner changed")
            events.collect {
                if (!enabledNow || !predictiveNow || initialOwner != currentOwner) throw CancellationException("Back owner changed")
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    val sample = it.progress.coerceIn(0f, 1f)
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (lastTime > 0L && now > lastTime) {
                        val instant = (sample - last) * 1000f / (now - lastTime)
                        velocity = (.65f * velocity + .35f * instant).coerceIn(-4f, 4f)
                    }
                    last = sample
                    lastTime = now
                    progress(last)
                    event?.invoke(it)
                }
            }
            if (enabledNow && predictiveNow && initialOwner == currentOwner) {
                committed = true
                back()
            }
        } finally {
            gestureEnd?.invoke(committed)
            if (!committed && last > 0f && enabledNow && predictiveNow && initialOwner == currentOwner && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                // Like CurrentMusicX: recover the original layer smoothly on a cancelled swipe.
                settling = scope.launch {
                    Animatable(last).animateTo(0f, spring(dampingRatio = 1f, stiffness = 500f), initialVelocity = velocity.coerceAtMost(0f)) { progress(value) }
                    progress(0f)
                }
            } else if (!committed || resetCommit) progress(0f)
        }
    }
    LaunchedEffect(ownerKey) {
        settling?.cancel()
        if (resetCommit) progress(0f)
    }
    LaunchedEffect(enabled, predictive) {
        if (!predictive || !enabled && resetCommit) {
            settling?.cancel()
            progress(0f)
        }
    }
}
