package com.apple.android.music

/** Preserve the matching line and the nearest nonempty line on each side. */
internal object LyricSearchContext {
    fun around(lines: List<String>, query: String): String? {
        val word = query.trim()
        if (word.isEmpty()) return null
        val clean = lines.map(String::trim).filter(String::isNotEmpty)
        val hit = clean.indexOfFirst { it.contains(word, ignoreCase = true) }
        if (hit < 0) return null
        return clean.subList((hit - 1).coerceAtLeast(0), (hit + 2).coerceAtMost(clean.size)).joinToString("\n")
    }
}
