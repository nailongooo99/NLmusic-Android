package com.apple.android.music

import kotlin.math.abs
import kotlin.math.roundToLong

internal data class PlaybackUiAnchor(val positionMs: Long, val realtimeMs: Long,
    val advancing: Boolean, val speed: Float, val durationMs: Long, val revision: Long) {
    fun at(nowMs: Long): Long {
        val elapsed = (nowMs - realtimeMs).coerceAtLeast(0L)
        val delta = if (advancing) (elapsed * speed.toDouble()).roundToLong() else 0L
        val end = if (durationMs > 0L) durationMs else Int.MAX_VALUE.toLong()
        return (positionMs + delta).coerceIn(0L, end)
    }
}

/** Preserve seek discontinuities and pause immediately; absorb ordinary sample jitter. */
internal class PlaybackUiClock(initial: PlaybackUiAnchor) {
    private var anchor = initial
    private var correctionMs = 0L
    private fun corrected(nowMs: Long): Long {
        val fraction = ((nowMs - anchor.realtimeMs) / 200.0).coerceIn(0.0, 1.0)
        val end = if (anchor.durationMs > 0L) anchor.durationMs else Int.MAX_VALUE.toLong()
        return (anchor.at(nowMs) + (correctionMs * fraction).roundToLong()).coerceIn(0L, end)
    }
    fun position(nowMs: Long): Int = corrected(nowMs).toInt()
    fun synchronize(sample: PlaybackUiAnchor) {
        val predicted = corrected(sample.realtimeMs)
        val error = sample.positionMs - predicted
        val continuous = sample.revision == anchor.revision && sample.advancing && anchor.advancing &&
            sample.speed == anchor.speed && abs(error) <= 180L
        if (continuous) {
            // Apply a bounded correction over the next sample interval, not as a visible jump.
            val limit = (sample.speed * 100f).toLong().coerceIn(0L, 48L)
            correctionMs = error.coerceIn(-limit, limit)
            anchor = sample.copy(positionMs = predicted)
        } else {
            correctionMs = 0L
            anchor = sample
        }
    }
}
