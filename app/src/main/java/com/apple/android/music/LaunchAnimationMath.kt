package com.apple.android.music

/** Pure geometry helpers; all invalid or unmeasured dimensions are filtered before shaders. */
internal object LaunchAnimationMath {
    /** A null result means: draw the opaque base only; NEVER create a zero-radius shader. */
    fun gradientRadius(width: Int, height: Int): Float? {
        if (width <= 0 || height <= 0) return null
        val radius = maxOf(width, height).toFloat() * 0.65f
        return radius.takeIf { it > 0f && it.isFinite() }
    }

    fun targetScale(targetWidth: Float, targetHeight: Float, textWidth: Float, textHeight: Float): Float {
        if (!targetWidth.isFinite() || !targetHeight.isFinite() ||
            !textWidth.isFinite() || !textHeight.isFinite() ||
            targetWidth <= 0f || targetHeight <= 0f ||
            textWidth <= 0f || textHeight <= 0f) return 1f
        return minOf(targetWidth / textWidth, targetHeight / textHeight).coerceIn(0.18f, 1.4f)
    }
}
