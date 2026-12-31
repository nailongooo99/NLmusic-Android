package com.apple.android.music

import kotlinx.coroutines.sync.Mutex

data class QishuiListeningMode(val key: String, val title: String, val cover: String = "", val modeName: String = key, val group: String = "")
internal val QISHUI_FEED_MODES = listOf(
    "default" to "默认推荐", "familiar" to "熟悉模式", "fresh" to "探索推荐"
)
internal val QISHUI_BASE_MODES = QISHUI_FEED_MODES.map { QishuiListeningMode(it.first, it.second) }
internal object QishuiScenePolicy {
    private val pattern = Regex("scene:[0-9]{1,18}:[A-Za-z0-9_-]{1,80}")
    fun key(id: Long, name: String): String? = "scene:$id:$name".takeIf { pattern.matches(it) }
    fun id(key: String): Long? = key.takeIf { pattern.matches(it) }?.split(':')?.get(1)?.toLongOrNull()
}
internal fun sameQishuiMode(left: String, right: String): Boolean =
    left == right || QishuiScenePolicy.id(left)?.let { it == QishuiScenePolicy.id(right) } == true

internal fun normalizeQishuiFeedMode(value: String): String =
    value.takeIf { mode -> QISHUI_FEED_MODES.any { it.first == mode } || QishuiScenePolicy.id(mode) != null } ?: "default"

/** One logical account-scoped feed; requests cannot race across pager lifetimes. */
internal class QishuiFeedSession(mode: String, val startedAt: Long = System.currentTimeMillis() / 1000L) {
    val mode = normalizeQishuiFeedMode(mode)
    val selectedAtMs = System.currentTimeMillis()
    val mutex = Mutex()
    val seen = LinkedHashSet<String>()
    var requests: Int = 0
        internal set
    var hasMore: Boolean = true
        internal set
}
