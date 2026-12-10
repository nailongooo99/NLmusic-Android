package com.github.mytv.music.ui.player

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import com.apple.android.music.ArtworkCache
import com.apple.android.music.blurArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class LyricFontRuntime(val family: FontFamily, val typeface: Typeface)

internal fun TextStyle.withLyricFont(family: FontFamily?): TextStyle =
    if (family == null) this else copy(fontFamily = family)

internal fun styledLyricTypeface(font: LyricFontRuntime?, weight: Int): Typeface {
    val base = font?.typeface ?: Typeface.DEFAULT
    return when {
        Build.VERSION.SDK_INT >= 28 -> Typeface.create(base, weight, false)
        weight >= 600 -> Typeface.create(base, Typeface.BOLD)
        else -> base
    }
}

internal fun lyricAnchorError(itemOffset: Int, itemSize: Int, viewportStartOffset: Int,
                              viewportHeight: Int, anchor: Float): Float =
    itemOffset + itemSize / 2f - (viewportStartOffset + viewportHeight * anchor)

internal suspend fun softBlurredCover(context: Context, url: String, sigmaFraction: Float): ImageBitmap? =
    withContext(Dispatchers.Default) {
        // Android 13+ uses the original RenderEffect path. This is only a defensive fallback.
        ArtworkCache.load(url, thumbnailPx = 128)?.let { blurArtwork(it).asImageBitmap() }
    }
