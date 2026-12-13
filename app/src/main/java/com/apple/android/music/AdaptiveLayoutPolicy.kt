package com.apple.android.music

internal object ParallelPanePolicy {
    fun enabled(widthDp: Float, heightDp: Float, separating: Boolean, vertical: Boolean): Boolean =
        widthDp.isFinite() && heightDp.isFinite() && heightDp > 0f && widthDp >= 640f &&
            (if (separating) vertical else widthDp >= 840f || widthDp > heightDp)
}
