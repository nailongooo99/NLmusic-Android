package com.apple.android.music

internal object PreviewLyricsPolicy {
    fun clip(lines: List<LyricLine>, start: Long, length: Long, actual: Long): List<LyricLine> {
        if (start < 0 || length <= 0 || length > 600_000 || actual <= 0 ||
            kotlin.math.abs(length - actual) > 1500 || start > Long.MAX_VALUE - length) return emptyList()
        val end = start + minOf(length, actual)
        return lines.mapNotNull { line ->
            if (line.startMs !in start until end) return@mapNotNull null
            if (!line.hasTimedWords) return@mapNotNull line.copy(startMs = line.startMs - start, words = emptyList())
            val words = line.words.filter { it.startMs in start until end }.map {
                it.copy(startMs = it.startMs - start, durationMs = it.durationMs.coerceIn(0, end - it.startMs))
            }
            if (words.isEmpty()) null else line.copy(startMs = line.startMs - start,
                text = words.joinToString("") { it.text }, words = words,
                translation = if (words.size == line.words.size) line.translation else "",
                romanization = if (words.size == line.words.size) line.romanization else "")
        }
    }
}
