package com.apple.android.music

import android.graphics.Bitmap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/** Glasmio/COUI share these semantic surface/content roles only on brush controls. */
internal data class BrushControlColors(val surface: Color, val content: Color, val favorite: Color)

internal val LocalBrushControlColors = staticCompositionLocalOf<BrushControlColors?> { null }

internal data class BrushArtworkColors(val top: BrushControlColors, val bottom: BrushControlColors)

internal fun brushColorsFor(luminance: Double): BrushControlColors {
    val surface = BrushContrastPolicy.surface(luminance)
    val content = BrushContrastPolicy.foreground(surface)
    return BrushControlColors(Color(surface), Color(content),
        if (surface == BrushContrastPolicy.LIGHT_SURFACE) Color(0xFFAD2549) else Color(0xFFFF91A4))
}

internal fun brushColorsFor(background: Color): BrushControlColors =
    brushColorsFor(BrushContrastPolicy.luminance(background.toArgb()))

/** Sample the same cover used by the visible background once per cover/viewport change.
 * Called on Dispatchers.Default. The two bands approximate the top and bottom action areas.
 */
internal fun brushThemeColors(dark: Boolean): BrushControlColors =
    brushColorsFor(if (dark) 1.0 else 0.0)

internal fun sampleBrushArtwork(bitmap: Bitmap, viewportWidth: Float, viewportHeight: Float,
                               dark: Boolean = true): BrushArtworkColors {
    val fallback = brushThemeColors(dark)
    if (bitmap.width <= 0 || bitmap.height <= 0 || viewportWidth <= 0 || viewportHeight <= 0)
        return BrushArtworkColors(fallback, fallback)
    return try {
        val cropScale = maxOf(viewportWidth / bitmap.width, viewportHeight / bitmap.height)
        val visibleWidth = viewportWidth / cropScale
        val visibleHeight = viewportHeight / cropScale
        fun band(start: Double, end: Double): BrushControlColors {
            var sum = 0.0
            for (row in 0 until 5) {
                val y = start + (end - start) * (row + .5) / 5
                val sy = BrushContrastPolicy.sourceCoordinate(y, bitmap.height, visibleHeight.toDouble())
                for (column in 0 until 9) {
                    val x = (column + .5) / 9
                    val sx = BrushContrastPolicy.sourceCoordinate(x, bitmap.width, visibleWidth.toDouble())
                    sum += BrushContrastPolicy.luminance(BrushContrastPolicy.themed(bitmap.getPixel(sx, sy), y, dark))
                }
            }
            return brushColorsFor(sum / 45)
        }
        BrushArtworkColors(band(.06, .25), band(.68, .94))
    } catch (_: Exception) {
        BrushArtworkColors(fallback, fallback)
    }
}
