package com.github.mytv.music.ui

data class LyricWord(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    /** 同一时间戳的最后一层文本（翻译；只有两层时也可能是罗马音）：QQ、酷我、网易云都按原文、罗马音、翻译的顺序写。 */
    val translation: String = "",
    /** 同一时间戳有三层时中间那层（罗马音），或者打开“自动转写”后补上的罗马音；没有就是空串。 */
    val romanization: String = "",
)

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val raw: String,
    val synced: Boolean,
)

