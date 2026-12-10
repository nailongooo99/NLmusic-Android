package com.github.mytv.music.ui.player

import kotlin.math.exp

/** 帧循环还没画过任何一帧。 */
internal const val NO_FRAME_NS = Long.MIN_VALUE

/** 电视上的帧间隔上限：30 帧。 */
internal const val TV_FRAME_INTERVAL_NS = 1_000_000_000L / 30

/**
 * 限帧：离上次推进不到 [minIntervalNanos] 的帧跳过，0 表示不限。留 1/8 的余量，垂直同步时间戳有抖动时
 * 60Hz 上也稳定地隔一帧画一帧（30 帧），不会偶尔拖成隔两帧；50Hz 上是 25 帧，120Hz 上隔三帧画一帧。
 */
internal fun backdropFrameDue(frameNanos: Long, lastNanos: Long, minIntervalNanos: Long): Boolean =
    lastNanos == NO_FRAME_NS || frameNanos - lastNanos >= minIntervalNanos - minIntervalNanos / 8

/** 与帧率无关的一阶平滑；上升和回落用不同的时间常数（秒）。 */
internal fun follow(current: Float, target: Float, dt: Float, up: Float, down: Float): Float {
    val tau = if (target > current) up else down
    return current + (target - current) * (1f - exp(-dt / tau))
}

/**
 * 几个帧循环共用的限帧节拍。各自按 [backdropFrameDue] 限到 30 帧的话相位会错开（背景画偶数帧、封面画奇数帧），
 * 叠起来窗口还是每个垂直同步都要重画。同一帧里（同一个 frameTimeNanos）第一个问到的决定这一帧画不画，后面的沿用，
 * 所有循环就落在同一批垂直同步上。只在主线程的帧回调里用。
 */
internal class FrameGate(private val minIntervalNanos: Long) {
    private var decidedFor = NO_FRAME_NS
    private var decision = false
    private var drawnAt = NO_FRAME_NS

    fun due(frameNanos: Long): Boolean {
        if (frameNanos != decidedFor) {
            decidedFor = frameNanos
            decision = backdropFrameDue(frameNanos, drawnAt, minIntervalNanos)
            if (decision) drawnAt = frameNanos
        }
        return decision
    }
}

/** 电视上背景、封面旋转和逐字歌词共用的 30 帧节拍：运动都按真实帧间隔积分，少画一半帧不改变速度，只省 GPU。 */
internal val TvFrameGate = FrameGate(TV_FRAME_INTERVAL_NS)
