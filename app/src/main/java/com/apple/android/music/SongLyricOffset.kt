package com.apple.android.music

/** Positive values delay lyrics. Negative values advance them. Never change cached originals. */
internal fun shiftedLyrics(lines: List<LyricLine>, offsetMs: Int): List<LyricLine> {
    if (offsetMs == 0) return lines
    val delta = offsetMs.coerceIn(-60000, 60000).toLong()
    return lines.map { line ->
        line.copy(startMs = (line.startMs + delta).coerceAtLeast(0L),
            words = line.words.map { word ->
                val start = word.startMs + delta
                val end = start + word.durationMs
                word.copy(startMs = start.coerceAtLeast(0L),
                    durationMs = (end.coerceAtLeast(0L) - start.coerceAtLeast(0L)).coerceAtLeast(0L))
            })
    }
}
