package com.apple.android.music

/** Signed bounded consumption; the remainder belongs to the scrolling child. */
internal object CouiScrollPolicy {
    fun heightAfter(before: Float, limit: Float, delta: Float): Float =
        if (!before.isFinite() || !limit.isFinite() || limit >= 0f || limit == -Float.MAX_VALUE) before
        else (before + delta).coerceIn(limit, 0f)
    fun consumed(before: Float, limit: Float, delta: Float): Float = heightAfter(before, limit, delta) - before
}
