package com.apple.android.music

import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.neoruaa.glasmio.core.*
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class DisplayRefreshStatus(val supported: List<Int> = emptyList(),
    val reported: Float = 0f, val requested: Float = 0f)
internal val LocalDisplayRefreshStatus = compositionLocalOf<State<DisplayRefreshStatus>> {
    mutableStateOf(DisplayRefreshStatus())
}
internal val LocalAppFrameRate = compositionLocalOf { 0f }
internal val LocalAppRefreshPreference = compositionLocalOf { LyricDisplayPolicy.MAXIMUM_RATE }

private fun Display.Mode.info() = LyricDisplayPolicy.Mode(modeId, physicalWidth, physicalHeight, refreshRate)

private fun Context.refreshActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.takeUnless { it === this }?.refreshActivity()
    else -> null
}

@Composable
internal fun rememberAppRefreshRate(preference: Int): State<DisplayRefreshStatus> {
    val view = LocalView.current
    val activity = (LocalActivity.current as? ComponentActivity) ?: view.context.refreshActivity()
    val status = remember(view) { mutableStateOf(DisplayRefreshStatus()) }
    if (activity != null) {
        WindowRefreshRequest(activity.window, view, activity, preference, status)
    }
    return status
}

/** CurrentMusicX RefreshRateControl: vote for the closest same-resolution mode in a resumed window. */
@Composable
private fun WindowRefreshRequest(window: Window, view: View, activity: ComponentActivity?, preference: Int,
                                 status: MutableState<DisplayRefreshStatus>? = null) {
    DisposableEffect(window, view, activity, preference) {
        val original = window.attributes.readFrameRate()
        // Compose owns the vote on its view. A separate vote on the native window decor
        // also covers nested graphics layers and native content that redraw independently.
        val decor = window.decorView
        val priorNativeRate = if (Build.VERSION.SDK_INT >= 35)
            runCatching { decor.requestedFrameRate }.getOrDefault(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT)
        else 0f
        fun restore() {
            setWindowRate(window, original)
            setNativeFrameRate(decor, priorNativeRate)
        }
        fun update() {
            val display = view.display ?: activity?.display
            val resumed = activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != false
            if (display == null) {
                status?.value = DisplayRefreshStatus()
                restore()
                return
            }
            val current = display.mode.info()
            val supported = display.supportedModes.map { it.info() }
            val target = if (resumed && view.isAttachedToWindow)
                LyricDisplayPolicy.preferredMode(current, supported, preference) else null
            status?.value = DisplayRefreshStatus(LyricDisplayPolicy.supportedRates(current, supported),
                display.refreshRate, target?.hz ?: 0f)
            if (target == null) restore() else {
                setWindowRate(window, WindowRate(target.hz, target.id, false))
                applyNativeFrameRate(decor, target.hz)
            }
        }
        val manager = view.context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = update()
            override fun onDisplayRemoved(displayId: Int) = update()
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == (view.display ?: activity?.display)?.displayId) update()
            }
        }
        val observer = LifecycleEventObserver { _, _ -> update() }
        val attach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = update()
            override fun onViewDetachedFromWindow(v: View) {
                if (status != null) status.value = status.value.copy(requested = 0f)
                restore()
            }
        }
        activity?.lifecycle?.addObserver(observer)
        view.addOnAttachStateChangeListener(attach)
        manager?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        update()
        onDispose {
            manager?.unregisterDisplayListener(listener)
            view.removeOnAttachStateChangeListener(attach)
            activity?.lifecycle?.removeObserver(observer)
            restore()
        }
    }
}

private data class WindowRate(val hz: Float, val mode: Int, val balanced: Boolean)

private fun WindowManager.LayoutParams.readFrameRate() = WindowRate(preferredRefreshRate, preferredDisplayModeId,
    if (Build.VERSION.SDK_INT >= 35) isFrameRatePowerSavingsBalanced else true)

private fun WindowManager.LayoutParams.changeFrameRate(value: WindowRate): Boolean {
    if (readFrameRate() == (if (Build.VERSION.SDK_INT >= 35) value else value.copy(balanced = true))) return false
    preferredRefreshRate = value.hz
    preferredDisplayModeId = value.mode
    if (Build.VERSION.SDK_INT >= 35) isFrameRatePowerSavingsBalanced = value.balanced
    return true
}

private fun setWindowRate(window: Window, value: WindowRate) {
    runCatching {
        val params = window.attributes
        if (params.changeFrameRate(value)) window.attributes = params
    }.onFailure { android.util.Log.w("NailongRefreshRate", "Display preference unavailable", it) }
}

/** Compose owns the hierarchy's vote. Native views embedded in it vote separately on ARR devices. */
internal fun Modifier.appFrameRate(hz: Float): Modifier =
    if (Build.VERSION.SDK_INT >= 35 && hz.isFinite() && hz > 0f) preferredFrameRate(hz) else this

internal fun applyNativeFrameRate(view: View, hz: Float) {
    if (Build.VERSION.SDK_INT < 35) return
    setNativeFrameRate(view, if (hz > 0f) hz else View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT)
}

private fun setNativeFrameRate(view: View, rate: Float) {
    if (Build.VERSION.SDK_INT >= 35) {
        runCatching { if (view.requestedFrameRate != rate) view.requestedFrameRate = rate }
    }
}

/** Native Glasmio dialogs follow the same window policy as the Activity. */
@Composable
internal fun ApplyDialogRefreshRate() {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    val activity = (LocalActivity.current as? ComponentActivity) ?: view.context.refreshActivity()
    WindowRefreshRequest(window, view, activity, LocalAppRefreshPreference.current)
}

/** A visible desktop lyric overlay is an independent WindowManager window. */
internal fun applyDesktopWindowFrameRate(params: WindowManager.LayoutParams, view: View,
                                         preference: Int, active: Boolean): Boolean {
    val display = view.display
    val target = if (active && display != null)
        LyricDisplayPolicy.preferredMode(display.mode.info(), display.supportedModes.map { it.info() }, preference)
    else null
    applyNativeFrameRate(view, target?.hz ?: 0f)
    return params.changeFrameRate(target?.let { WindowRate(it.hz, it.id, false) } ?: WindowRate(0f, 0, true))
}

private fun Float.rateText(): String =
    if (abs(this - roundToInt()) < .01f) roundToInt().toString()
    else String.format(java.util.Locale.ROOT, "%.2f", this)

internal fun rateLabel(hz: Int): String = when (hz) {
    LyricDisplayPolicy.MAXIMUM_RATE -> "最高支持刷新率"
    0 -> "跟随系统"
    else -> "${hz} Hz"
}

/** CurrentMusicX refresh slider: preview while dragging, commit only at release.
 * Rendering uses the existing AppSlider (COUI / Glasmio), not Miuix controls. */
@Composable
internal fun RefreshRatePreferenceRow(selected: Int, onSelected: (Int) -> Unit) {
    val status by LocalDisplayRefreshStatus.current
    val choices = remember(status.supported) { listOf(0) + status.supported + LyricDisplayPolicy.MAXIMUM_RATE }
    val chosenIndex = choices.indexOf(selected).takeIf { it >= 0 }
        ?: if (status.supported.isEmpty()) choices.lastIndex else
            (1 until choices.lastIndex).minBy { abs(choices[it] - selected) }
    var draft by remember(choices, selected) { mutableFloatStateOf(chosenIndex.toFloat()) }
    val index = draft.roundToInt().coerceIn(choices.indices)
    fun commit(value: Float) {
        val next = value.roundToInt().coerceIn(choices.indices)
        draft = next.toFloat()
        if (choices[next] != selected) onSelected(choices[next])
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(androidx.compose.ui.res.stringResource(R.string.localized_f48164ea8a34), style = AppTypography.body)
        Text(rateLabel(choices[index]), style = AppTypography.subheadline)
        if (choices.size > 1) {
            AppSlider(value = draft, onValueChange = { draft = it },
                valueRange = 0f..choices.lastIndex.toFloat(),
                onValueChangeFinished = { commit(draft) },
                onValueChangeCancelled = { draft = chosenIndex.toFloat() },
                modifier = Modifier.fillMaxWidth().semantics {
                    stateDescription = rateLabel(choices[index])
                    setProgress { target ->
                        if (!target.isFinite()) false else { commit(target); true }
                    }
                })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(androidx.compose.ui.res.stringResource(R.string.localized_ccc7d7c559b7), style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
                Text(rateLabel(choices.last()), style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
            }
        }
        if (selected > 0 && selected !in status.supported && status.supported.isNotEmpty())
            Text("已保存 ${selected} Hz；当前屏幕不支持，将使用最接近的模式。", style = AppTypography.caption2,
                color = LocalGlassColors.current.secondaryContent)
        Text(if (status.reported > 0f) "屏幕当前 ${status.reported.rateText()} Hz · 请求 ${status.requested.takeIf { it > 0f }?.rateText() ?: "—"} Hz"
            else "正在读取屏幕刷新率…", style = AppTypography.caption2, color = LocalGlassColors.current.secondaryContent)
        if (status.supported.isNotEmpty())
            Text("屏幕支持 ${status.supported.joinToString(" / ")} Hz", style = AppTypography.caption2,
                color = LocalGlassColors.current.secondaryContent)
        Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_e175ca803825), style = AppTypography.caption2,
            color = LocalGlassColors.current.secondaryContent)
    }
}
