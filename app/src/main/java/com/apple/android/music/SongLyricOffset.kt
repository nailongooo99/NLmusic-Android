package com.apple.android.music

internal fun lyricOffsetDescription(offsetMs: Int): String = when {
    offsetMs == 0 -> "当前：原始歌词时间"
    else -> "当前：${if (offsetMs < 0) "提前" else "延后"}${java.math.BigDecimal.valueOf(kotlin.math.abs(offsetMs.toLong()), 3).stripTrailingZeros().toPlainString()}秒"
}

/** Positive values delay lyrics. Negative values advance them. Never change cached originals. */
internal fun shiftedLyrics(lines: List<LyricLine>, offsetMs: Int): List<LyricLine> {
    if (offsetMs == 0) return lines
    val delta = offsetMs.coerceIn(-60000, 60000).toLong()
    return lines.map { line ->
        line.copy(startMs = line.startMs + delta,
            words = line.words.map { word -> word.copy(startMs = word.startMs + delta) })
    }
}


/** Same signed offset as shiftedLyrics, expressed on the clock for hot render paths.
 * Do not use this with already shifted lyrics. */
internal fun lyricTimelinePosition(positionMs: Long, offsetMs: Int): Long =
    positionMs.coerceIn(0L, Int.MAX_VALUE.toLong()) - offsetMs.coerceIn(-60000, 60000)
