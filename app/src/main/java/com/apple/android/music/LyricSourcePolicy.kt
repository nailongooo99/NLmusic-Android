package com.apple.android.music

internal object LyricSourcePolicy {
    const val AUTO = "自动择优·逐字优先"
    const val NATIVE = "平台原生歌词"
    const val CURRENT = "CurrentMusic歌词"
    const val NETEASE = "网易云歌词"
    const val LOCAL = "本地内嵌歌词"
    const val PUBLIC = "LRCLIB歌词"
    val choices = listOf(AUTO, NATIVE, CURRENT, NETEASE, LOCAL, PUBLIC)
    fun normalize(value: String) = value.takeIf { it in choices } ?: AUTO

    // A partial word timeline does not win over a substantially more complete
    // line timeline. Only actual, complete word timing counts.
    fun realWords(lines: List<LyricLine>) = lines.count { it.hasTimedWords }
    fun preferred(candidates: List<List<LyricLine>>): Int {
        val longest = candidates.maxOfOrNull { it.size } ?: return -1
        val last = candidates.maxOfOrNull { it.lastOrNull()?.startMs ?: 0L } ?: 0L
        val eligible = candidates.indices.filter { i ->
            val rows = candidates[i]
            rows.isNotEmpty() && rows.size * 2 >= longest &&
                (last <= 30_000L || (rows.last().startMs >= last * 3 / 4))
        }
        return eligible.firstOrNull { i -> realWords(candidates[i]) > 0 &&
            realWords(candidates[i]) * 2 >= candidates[i].size }
            ?: eligible.firstOrNull() ?: -1
    }
}
