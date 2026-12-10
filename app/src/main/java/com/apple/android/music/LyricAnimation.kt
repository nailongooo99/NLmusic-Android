package com.apple.android.music

/** Persisted NLmusic choices mapped to the authorized myMusic stage registry. */
enum class LyricAnimation(val label: String, val decorationLabel: String) {
    CLASSIC("经典", "显示歌词间奏提示"),
    RUSH("Rush", "显示背景律动"),
    AMLL("AMLL", "显示柔光"),
    AURORA("虹光", "显示虹光"),
    RINGS("52Hz", "显示扩散年轮"),
    WAVE("动感波光", "显示波光"),
    VINYL("黑胶唱片", "显示唱臂"),
    JUMP("跳一跳", "显示跳跃动效"),
    MISIDE("MiSide 掉落", "显示掉落动画"),
    CINERAMA("巨幕", "显示巨幕动画"),
    STARDRIFT("星潮·银河", "显示星潮动画");

    val upstreamId: String get() = name.lowercase(java.util.Locale.ROOT)

    companion object {
        fun fromStored(value: String): LyricAnimation =
            entries.firstOrNull { it.name == value } ?: CLASSIC
    }
}
