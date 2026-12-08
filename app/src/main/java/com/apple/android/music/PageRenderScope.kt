package com.apple.android.music

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.neoruaa.glasmio.core.LocalGlasmioMotionAllowed
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Scope of visual work, distinct from playback, downloading and page data. */
internal val LocalPageRenderActive = compositionLocalOf { true }
internal val LocalPageMotionAllowed = compositionLocalOf { true }

@Composable
internal fun MusicPageRenderScope(active: Boolean, transitioning: Boolean = false,
                                  motionAllowed: Boolean = true,
                                  content: @Composable () -> Unit) {
    val owner = rememberRenderLifecycleOwner(maxLifecycle = when {
        active && !transitioning -> Lifecycle.State.RESUMED
        transitioning -> Lifecycle.State.STARTED
        else -> Lifecycle.State.CREATED
    })
    val visible = active && !transitioning
    CompositionLocalProvider(LocalLifecycleOwner provides owner,
        LocalPageRenderActive provides visible,
        LocalPageMotionAllowed provides (visible && motionAllowed),
        LocalGlasmioMotionAllowed provides (visible && motionAllowed), content = content)
}

/** Observe scroll/animation endpoints. Optional animations and live iOS refraction
 * may resume after the same short idle delay; audio and business state are unaffected. */
@Composable
internal fun rememberPageMotionAllowed(list: LazyListState, busy: () -> Boolean): State<Boolean> {
    val latestBusy = rememberUpdatedState(busy)
    val allowed = remember(list) { mutableStateOf(false) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress || latestBusy.value() }.collectLatest { moving ->
            allowed.value = false
            if (!moving) {
                delay(220L)
                allowed.value = true
            }
        }
    }
    return allowed
}

/** Cap a child scene by the real activity lifecycle, using the same registry
 * mechanism as the bundled Glasmio scaffold. */
@Composable
private fun rememberRenderLifecycleOwner(maxLifecycle: Lifecycle.State): LifecycleOwner {
    val parent = LocalLifecycleOwner.current
    val owner = remember(parent) {
        object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
    }
    DisposableEffect(owner, parent, maxLifecycle) {
        fun update() {
            if (owner.registry.currentState != Lifecycle.State.DESTROYED) {
                owner.registry.currentState = minOf(parent.lifecycle.currentState, maxLifecycle)
            }
        }
        val observer = LifecycleEventObserver { _, _ -> update() }
        parent.lifecycle.addObserver(observer)
        update()
        onDispose { parent.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(owner) {
        onDispose {
            if (owner.registry.currentState >= Lifecycle.State.CREATED)
                owner.registry.currentState = Lifecycle.State.DESTROYED
        }
    }
    return owner
}
