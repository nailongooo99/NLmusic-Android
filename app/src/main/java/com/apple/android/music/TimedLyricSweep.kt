package com.apple.android.music

/** Media-time feathered highlight. Geometry is cached by each renderer, not rebuilt per frame.
 * Reference: CurrentMusicX AppleMusicWordMotion.kt / AppleMusicWordInk.kt (continuous
 * line sweep, half-em feather, independent timing for overlapping words). This adapter
 * uses NailongMusic's LX absolute cue times and existing paragraph layouts.
 */
internal class TimedLyricSweep(private val words: List<LyricWord>, private val widths: FloatArray,
                               val feather: Float) {
    init { require(words.size == widths.size && feather > 0f) }
    private val offsets = FloatArray(widths.size + 1).apply {
        for (i in widths.indices) this[i + 1] = this[i] + widths[i]
    }
    private val overlap = run {
        var latestEnd = Long.MIN_VALUE
        var intersects = false
        for (word in words) {
            if (word.startMs < latestEnd) intersects = true
            latestEnd = maxOf(latestEnd, word.startMs + word.durationMs.coerceAtLeast(0L))
        }
        intersects
    }
    private fun fraction(now: Long, word: LyricWord): Float = when {
        now < word.startMs -> 0f
        word.durationMs <= 0 -> 1f
        else -> ((now.toDouble() - word.startMs) / word.durationMs).toFloat().coerceIn(0f, 1f)
    }

    /** Bright at logical x <= edge, dim at x >= edge + feather. */
    fun lineEdge(now: Long): Float {
        var travel = 0f
        for (i in words.indices) {
            val t = fraction(now, words[i])
            val lead = if (i == 0) 1.5f * feather else 0f
            val tail = if (i == words.lastIndex) .5f * feather else 0f
            travel += (widths[i] + lead + tail) * t
            if (t < 1f) break
        }
        return travel - 2f * feather
    }

    /** Word-local edge, continuous across wraps and bidi runs. */
    fun edgeForWord(now: Long, lineEdge: Float, wordIndex: Int): Float =
        if (overlap) fraction(now, words[wordIndex]) * (widths[wordIndex] + 2f * feather) - 2f * feather
        else lineEdge - offsets[wordIndex]
}

/** Media-time lift and sustained emphasis, following CurrentMusicX's word-motion envelope. */
internal object TimedWordMotion {
    private fun smooth(x: Float): Float = x * x * (3f - 2f * x)

    fun envelope(now: Long, word: LyricWord): Float {
        if (word.durationMs <= 0 || now <= word.startMs) return 0f
        val elapsed = now - word.startMs
        val rise = (word.durationMs * .45f).coerceIn(60f, 460f)
        val release = (word.durationMs * .22f).coerceIn(100f, 280f)
        if (elapsed >= word.durationMs + release) return 0f
        return smooth((elapsed / rise).coerceIn(0f, 1f)) *
            (1f - smooth(((elapsed - word.durationMs) / release).coerceIn(0f, 1f)))
    }

    fun emphasis(word: LyricWord): Float {
        if (word.durationMs < 1000 || word.text.isBlank()) return 0f
        val count = word.text.codePointCount(0, word.text.length)
        return if (word.text.any { it in '\u3400'..'\u9fff' || it in '\u3040'..'\u30ff' ||
                it in '\uac00'..'\ud7af' } || count in 2..7) {
            (word.durationMs / 2200f).coerceAtMost(1f) * .055f
        } else 0f
    }
}
