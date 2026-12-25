package com.apple.android.music

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * iOS-style navigation order for the three existing Glasmio tabs and their drill-down pages.
 * A detail page is pushed from its owning tab; About -> legal documents is a second push.
 * Identity is separate from order so changing a playlist title does not animate a new page.
 */
internal data class MusicPageDestination(
    val key: String,
    val tab: String,
    val title: String,
    val secondary: String? = null,
    val collection: MusicCollection? = null,
) {
    val order: Int get() {
        val tabIndex = when (tab) {
            "home" -> 0
            "brush" -> 1
            "mine" -> 2
            else -> 3
        }
        val depth = when {
            secondary in setOf("disclaimer", "license", "privacy") -> 3
            secondary in setOf("settings:xiaomiIsland", "settings:colorOsIsland", "backup", "storage", "networkUsage", "downloads", "about", "album", "neteaseTasks") -> 2
            secondary != null || collection != null -> 1
            else -> 0
        }
        return tabIndex * 10 + depth
    }
}

internal fun musicDestination(
    tab: String, secondary: String?, collection: MusicCollection?
): MusicPageDestination = when {
    collection != null -> MusicPageDestination(
        "collection:${collection.platform.key}:${collection.kind}:${collection.id}",
        tab, collection.name, collection = collection)
    secondary != null -> MusicPageDestination("secondary:$secondary", tab, when (secondary) {
        "listenSave" -> "边听边存"
        "myDownloads" -> "我的下载"
        "settings:theme" -> "主题设置"
        "settings:display" -> "主题设置"
        "settings:playback" -> "播放设置"
        "settings:xiaomiIsland" -> "小米超级岛歌词（试验性）"
        "settings:colorOsIsland" -> "ColorOS锁屏岛歌词（试验性）"
        "settings:search" -> "搜索设置"
        "settings:data" -> "数据与软件"
        "backup" -> "备份管理"
        "storage" -> "存储空间管理"
        "networkUsage" -> "网络用量统计"
        "downloads" -> "下载设置"
        "stats" -> "听歌统计"
        "about" -> "关于软件"
        "disclaimer" -> "免责声明"
        "license" -> "开源协议"
        "privacy" -> "隐私政策"
        "network" -> "音源设置"
        "accounts" -> "账号设置"
        "neteaseTasks" -> "网易云任务"
        "neteaseCloud" -> "网易云音乐云盘"
        "kugouCloud" -> "酷狗音乐云盘"
        "artist" -> "歌手主页"
        "album" -> "专辑详情"
        else -> "设置"
    }, secondary = secondary)
    else -> MusicPageDestination("tab:$tab", tab, when (tab) {
        "home" -> "Nailong Music"
        "brush" -> "刷歌"
        "mine" -> "我的"
        else -> "设置"
    })
}

/** Parent hierarchy shared by ordinary Back and predictive preview. */
internal fun musicBackSecondary(secondary: String?): String? = when (secondary) {
    "disclaimer", "license", "privacy" -> "about"
    "neteaseTasks" -> "accounts"
    "settings:xiaomiIsland", "settings:colorOsIsland" -> "settings:playback"
    "backup", "storage", "networkUsage", "downloads", "about" -> "settings:data"
    else -> null
}

/** Committed scene history. Gesture preview never mutates this stack.
 * Existing route setters are observed at the composition commit boundary. */
internal class MusicSceneStack(initial: MusicPageDestination) {
    private var stack by mutableStateOf(seed(initial))
    private fun root(page: MusicPageDestination) = page.secondary == null && page.collection == null
    private fun seed(page: MusicPageDestination): List<MusicPageDestination> {
        val home = musicDestination("home", null, null)
        val tab = musicDestination(page.tab, null, null)
        val parents = if (tab.key == home.key) listOf(home) else listOf(home, tab)
        if (root(page)) return parents
        val secondaryParent = musicBackSecondary(page.secondary)
        return parents + listOfNotNull(secondaryParent?.let { musicDestination(page.tab, it, null) }, page)
    }
    fun record(page: MusicPageDestination) {
        val previous = stack.last()
        if (previous.key == page.key) { stack = stack.dropLast(1) + page; return }
        if (root(page) || previous.tab != page.tab) { stack = seed(page); return }
        val existing = stack.indexOfLast { it.key == page.key }
        stack = if (existing >= 0) stack.take(existing) + page else stack + page
        if (stack.size > 64) stack = stack.take(1) + stack.takeLast(63)
    }
    fun parentOf(page: MusicPageDestination): MusicPageDestination? =
        if (stack.last().key == page.key) stack.getOrNull(stack.lastIndex - 1)
        else null
}
