package com.apple.android.music

/** Positive values delay lyrics. Negative values advance them. Never change cached originals. */
internal fun shiftedLyrics(lines: List<LyricLine>, offsetMs: Int): List<LyricLine> {
    if (offsetMs == 0) return lines
    val delta = offsetMs.coerceIn(-60000, 60000).toLong()
    return lines.map { line ->
        line.copy(startMs = line.startMs + delta,
            words = line.words.map { word -> word.copy(startMs = word.startMs + delta) })
    }
}
