package com.apple.android.music

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/** Glasmio/COUI share these semantic surface/content roles only on brush controls. */
internal data class BrushControlColors(val surface: Color, val content: Color, val favorite: Color)

internal val LocalBrushControlColors = staticCompositionLocalOf<BrushControlColors?> { null }

internal fun brushColorsFor(luminance: Double): BrushControlColors {
    val surface = Color(0xFF202024).copy(alpha = BrushContrastPolicy.controlVeil(luminance).toFloat())
    return BrushControlColors(surface,
        Color.White.copy(alpha = BrushContrastPolicy.iconAlpha(luminance).toFloat()), Color(0xFFFF4D6D))
}

internal fun brushColorsFor(background: Color): BrushControlColors =
    brushColorsFor(BrushContrastPolicy.luminance(background.toArgb()))
