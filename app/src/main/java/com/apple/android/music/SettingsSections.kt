package com.apple.android.music

internal val settingsSections = listOf("theme" to "主题设置",
    "playback" to "播放设置", "search" to "搜索设置", "data" to "数据与软件")
internal fun settingsSectionTitle(section: String?): String = when (section) {
    "xiaomiIsland" -> "小米超级岛歌词（试验性）"
    "colorOsIsland" -> "ColorOS锁屏岛歌词（试验性）"
    else -> settingsSections.firstOrNull { it.first == (if (section == "display") "theme" else section) }?.second ?: "设置"
}

internal fun settingsSectionIcon(section: String): String = when (section) {
    "theme" -> "paintbrush"
    "display" -> "display"
    "playback" -> "play.circle"
    "search" -> "magnifyingglass"
    "data" -> "externaldrive"
    else -> "gearshape"
}
