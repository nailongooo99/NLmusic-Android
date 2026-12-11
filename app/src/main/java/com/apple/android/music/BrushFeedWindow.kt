package com.apple.android.music

internal object BrushFeedWindow {
    /** Keep the playing item and 24 preceding items. Do not trim a stale selection. */
    fun dropCount(size: Int, selectedIndex: Int): Int =
        if (size <= 128 || selectedIndex !in 0 until size) 0 else (selectedIndex - 24).coerceAtLeast(0)
}
