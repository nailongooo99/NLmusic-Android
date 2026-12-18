/*
 * Copyright 2025 Kyant
 * Copyright 2026 Glasmio contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Adapted from AndroidLiquidGlass 2.0.1 generic capture/effect infrastructure.
 * Modified for Glasmio's owned namespace and Android material renderer.
 */

package io.github.neoruaa.glasmio.glass.render.effects

import android.util.LruCache
import androidx.annotation.FloatRange
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScope
import io.github.neoruaa.glasmio.glass.render.isRenderEffectSupported

private data class SimpleBlurKey(val radius: Float, val edge: TileMode)
private val simpleBlurCache = LruCache<SimpleBlurKey, BlurEffect>(32)

fun BackdropEffectScope.blur(
    @FloatRange(from = 0.0) radius: Float,
    edgeTreatment: TileMode = TileMode.Clamp
) {
    if (!isRenderEffectSupported()) return
    if (!radius.isFinite() || radius <= 0f) return

    if (edgeTreatment != TileMode.Clamp || renderEffect != null) {
        if (radius > padding) {
            padding = radius
        }
    }

    val input = renderEffect
    renderEffect = if (input == null) {
        val key = SimpleBlurKey(radius, edgeTreatment)
        synchronized(simpleBlurCache) {
            simpleBlurCache.get(key) ?: BlurEffect(radius, radius, edgeTreatment).also {
                simpleBlurCache.put(key, it)
            }
        }
    } else BlurEffect(input, radius, radius, edgeTreatment)
}
