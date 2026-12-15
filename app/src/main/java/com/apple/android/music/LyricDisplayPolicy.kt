package com.apple.android.music

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** Pure policies shared by the UI, window adapter and offline regression tests. */
internal object LyricDisplayPolicy {
    data class Mode(val id: Int, val width: Int, val height: Int, val hz: Float)

    const val MAXIMUM_RATE = -1
    fun normalizeRate(hz: Int): Int = hz.takeIf { it == MAXIMUM_RATE || it in 1..1000 } ?: 0

    fun normalizePlayerFontSize(size: Int): Int = size.coerceIn(1, 200)

    private fun available(current: Mode, modes: List<Mode>): List<Mode> =
        (modes + current).filter { it.width == current.width && it.height == current.height &&
            it.hz.isFinite() && it.hz >= 1f && it.hz <= 1000f }
            .distinctBy { it.id }

    fun supportedRates(current: Mode, modes: List<Mode>): List<Int> =
        available(current, modes).map { it.hz.roundToInt() }.distinct().sorted()

    /** Based on CurrentMusicX's same-resolution mode selection. 0 means no explicit refresh-rate vote.
     * If a fold/external display lacks a saved rate, choose the closest advertised mode. */
    fun preferredMode(current: Mode, modes: List<Mode>, requestedHz: Int): Mode? {
        val candidates = available(current, modes)
        val rate = normalizeRate(requestedHz)
        return if (rate == 0) null
        else if (rate == MAXIMUM_RATE) candidates.maxWithOrNull(compareBy<Mode> { it.hz }.thenBy { it.id == current.id })
        else candidates.minWithOrNull(compareBy<Mode> { abs(it.hz - rate) }.thenBy { it.id != current.id }.thenByDescending { it.hz })
    }

    // LazyListState also reports scrolls triggered by animateScrollToItem.
    fun pauseLyricMotion(dragging: Boolean, scrolling: Boolean, touchScroll: Boolean): Boolean =
        dragging || (touchScroll && scrolling)

    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    fun normalizeColor(value: String): String =
        value.trim().uppercase(java.util.Locale.ROOT).takeIf { it.matches(Regex("#[0-9A-F]{6}")) } ?: "auto"
    fun fallbackColor(systemDark: Boolean): Int = if (systemDark) WHITE else BLACK

    private fun linear(channel: Int): Double {
        val s = channel / 255.0
        return if (s <= .04045) s / 12.92 else ((s + .055) / 1.055).pow(2.4)
    }
    private fun luminance(rgb: Int): Double = .2126 * linear(rgb ushr 16 and 255) +
        .7152 * linear(rgb ushr 8 and 255) + .0722 * linear(rgb and 255)

    /** Choose black/white by contrast, ignoring transparent pixels. A small hysteresis
     * avoids flashing when the region is close to the black/white crossover. */
    fun contrastColor(pixels: IntArray, previous: Int? = null): Int? {
        val opaque = pixels.filter { (it ushr 24) >= 240 }
        if (opaque.isEmpty() || opaque.size * 2 < pixels.size) return null
        val median = opaque.map(::luminance).sorted().let { values ->
            (values[(values.size - 1) / 2] + values[values.size / 2]) / 2.0
        }
        return when {
            previous == BLACK && median >= .16 -> BLACK
            previous == WHITE && median <= .20 -> WHITE
            median >= .179 -> BLACK
            else -> WHITE
        }
    }
}
