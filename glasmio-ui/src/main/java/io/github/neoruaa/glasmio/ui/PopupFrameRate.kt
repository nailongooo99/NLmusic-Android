package io.github.neoruaa.glasmio.ui

import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.preferredFrameRate
import kotlin.math.abs

/** App-owned preference for native Popup windows, separate from the activity's Compose tree. */
val LocalGlasmioPopupFrameRate = compositionLocalOf { 0f }

@Composable
internal fun Modifier.glasmioPopupFrameRate(): Modifier {
    val hz = LocalGlasmioPopupFrameRate.current
    val view = LocalView.current
    DisposableEffect(view, hz) {
        val manager = view.context.getSystemService(WindowManager::class.java)
        val displayManager = view.context.getSystemService(DisplayManager::class.java)
        val originalViewRate = if (Build.VERSION.SDK_INT >= 35)
            runCatching { view.requestedFrameRate }.getOrDefault(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT)
        else 0f
        var original: Triple<Float, Int, Boolean>? = null
        fun apply(restore: Boolean) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 35) view.requestedFrameRate =
                    if (!restore && hz > 0f) hz else originalViewRate
                val root = view.rootView
                val params = root.layoutParams as? WindowManager.LayoutParams ?: return@runCatching
                // Never mutate the hosting Activity window from a popup.
                if (params.type !in WindowManager.LayoutParams.FIRST_SUB_WINDOW..WindowManager.LayoutParams.LAST_SUB_WINDOW)
                    return@runCatching
                if (original == null) original = Triple(params.preferredRefreshRate, params.preferredDisplayModeId,
                    if (Build.VERSION.SDK_INT >= 35) params.isFrameRatePowerSavingsBalanced else true)
                val display = view.display
                val current = display?.mode
                val mode = if (!restore && hz > 0f && display != null && current != null)
                    display.supportedModes.filter {
                        it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight &&
                            it.refreshRate.isFinite() && it.refreshRate > 0f
                    }
                        .minWithOrNull(compareBy<android.view.Display.Mode> { abs(it.refreshRate - hz) }
                            .thenBy { it.modeId != current.modeId }) else null
                val (rate, id, balanced) = mode?.let { Triple(it.refreshRate, it.modeId, false) }
                    ?: original ?: return@runCatching
                val changed = params.preferredRefreshRate != rate || params.preferredDisplayModeId != id ||
                    (Build.VERSION.SDK_INT >= 35 && params.isFrameRatePowerSavingsBalanced != balanced)
                if (changed) {
                    params.preferredRefreshRate = rate
                    params.preferredDisplayModeId = id
                    if (Build.VERSION.SDK_INT >= 35) params.isFrameRatePowerSavingsBalanced = balanced
                    manager?.updateViewLayout(root, params)
                }
            }
        }
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { apply(false) }
            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (view.isAttachedToWindow && view.display?.displayId == displayId) apply(false)
            }
        }
        view.addOnAttachStateChangeListener(listener)
        displayManager?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        if (view.isAttachedToWindow) apply(false)
        onDispose {
            displayManager?.unregisterDisplayListener(displayListener)
            view.removeOnAttachStateChangeListener(listener)
            if (view.isAttachedToWindow) apply(true)
        }
    }
    return if (Build.VERSION.SDK_INT >= 35 && hz > 0f) preferredFrameRate(hz) else this
}
