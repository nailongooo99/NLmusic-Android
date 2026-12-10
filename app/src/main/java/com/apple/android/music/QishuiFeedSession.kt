package com.apple.android.music

internal val QISHUI_FEED_MODES = listOf(
    "default" to "默认推荐", "familiar" to "熟悉模式", "fresh" to "新鲜模式"
)
internal fun normalizeQishuiFeedMode(value: String): String =
    value.takeIf { mode -> QISHUI_FEED_MODES.any { it.first == mode } } ?: "default"

/** One logical feed session, with no credentials or fake playback reports stored. */
internal class QishuiFeedSession(mode: String, val startedAt: Long = System.currentTimeMillis() / 1000L) {
    val mode = normalizeQishuiFeedMode(mode)
    var requests: Int = 0
        internal set
    var hasMore: Boolean = true
        internal set
}
