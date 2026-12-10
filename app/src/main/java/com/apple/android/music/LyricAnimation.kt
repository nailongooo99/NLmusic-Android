package com.apple.android.music

/** Independent NLmusic presentation profiles; keep the existing Glasmio / COUI host. */
enum class LyricAnimation(val label: String, val decorationLabel: String) {
    CLASSIC("经典", "显示歌词间奏提示"),
    RUSH("Rush", "显示背景律动"),
    AMLL("AMLL", "显示柔光"),
    AURORA("虹光", "显示虹光"),
    RINGS("52Hz", "显示扩散年轮"),
    WAVE("动感波光", "显示波光"),
    VINYL("黑胶唱片", "显示唱臂"),
    JUMP("跳一跳", "显示跳跃动效");

    companion object {
        fun fromStored(value: String): LyricAnimation =
            entries.firstOrNull { it.name == value } ?: CLASSIC
    }
}
