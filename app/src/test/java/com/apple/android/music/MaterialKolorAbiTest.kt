package com.apple.android.music

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.ktx.blend
import com.materialkolor.ktx.darken
import com.materialkolor.ktx.lighten
import com.materialkolor.ktx.toColor
import com.materialkolor.ktx.toHct
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.hct.Hct
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeFidelity
import com.materialkolor.scheme.SchemeFruitSalad
import com.materialkolor.scheme.SchemeMonochrome
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeRainbow
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialKolorAbiTest {
    @Test
    fun coreColorExtensionsWorkWithTheSameEngineAsCoui() {
        // These are the five extensions already used by LyricVisualizer/RushPalette.
        val seed = Color(0xFF6750A4)
        val target = Color(0xFF256B58)
        val hct = seed.toHct()
        assertTrue(hct.tone in 0.0..100.0)
        assertEquals(seed.toArgb(), hct.toColor().toArgb())
        val paletteColor = Hct.from(hct.hue, hct.chroma, hct.tone).toColor()
        val colors = listOf(paletteColor, seed.blend(target, 0.25f),
            seed.darken(1.5f), seed.lighten(1.5f))
        assertTrue(colors.all { (it.toArgb() ushr 24) == 255 })
    }

    @Test
    fun couiColorEngineSupportsEveryPaletteInBothAppearanceModes() {
        val seed = Hct.fromInt(0xFF6750A4.toInt())
        val platform = DynamicScheme.Platform.PHONE
        val legacy = ColorSpec.SpecVersion.SPEC_2021
        for (dark in listOf(false, true)) {
            val schemes = mutableListOf<DynamicScheme>()
            for (spec in listOf(legacy, ColorSpec.SpecVersion.SPEC_2025)) {
                schemes += SchemeTonalSpot(seed, dark, 0.0, specVersion = spec, platform = platform)
                schemes += SchemeNeutral(seed, dark, 0.0, specVersion = spec, platform = platform)
                schemes += SchemeVibrant(seed, dark, 0.0, specVersion = spec, platform = platform)
                schemes += SchemeExpressive(seed, dark, 0.0, specVersion = spec, platform = platform)
            }
            schemes += SchemeRainbow(seed, dark, 0.0, specVersion = legacy, platform = platform)
            schemes += SchemeFruitSalad(seed, dark, 0.0, specVersion = legacy, platform = platform)
            schemes += SchemeMonochrome(seed, dark, 0.0, specVersion = legacy, platform = platform)
            schemes += SchemeFidelity(seed, dark, 0.0, specVersion = legacy, platform = platform)
            schemes += SchemeContent(seed, dark, 0.0, specVersion = legacy, platform = platform)
            assertEquals(13, schemes.size)
            for (scheme in schemes) {
                assertEquals(platform, scheme.platform)
                assertEquals(dark, scheme.isDark)
                val roles = listOf(scheme.primary, scheme.onPrimary, scheme.primaryFixed,
                    scheme.onPrimaryFixed, scheme.error, scheme.onError, scheme.errorContainer,
                    scheme.onErrorContainer, scheme.primaryContainer, scheme.onPrimaryContainer,
                    scheme.secondary, scheme.onSecondary, scheme.secondaryContainer,
                    scheme.onSecondaryContainer, scheme.tertiaryContainer, scheme.onTertiaryContainer,
                    scheme.background, scheme.onBackground, scheme.surface, scheme.onSurface,
                    scheme.surfaceVariant, scheme.surfaceContainer, scheme.surfaceContainerHigh,
                    scheme.surfaceContainerHighest, scheme.outline, scheme.outlineVariant,
                    scheme.onSurfaceVariant)
                assertTrue(roles.all { (it ushr 24) == 255 })
            }
        }
    }
}
