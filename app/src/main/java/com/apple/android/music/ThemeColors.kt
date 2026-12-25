package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.neoruaa.glasmio.core.LocalGlassColors
import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import io.github.neoruaa.glasmio.ui.GlasmioColorPicker
import io.github.neoruaa.glasmio.ui.GlasmioColorPickerLabels
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlassColors
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.suqi8.coui.kmp.theme.COUIThemeColor
import io.github.suqi8.coui.kmp.theme.COUIThemeColors
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController
import java.util.Locale

/** COUI 17 ThemeController/COUIThemeColor.fromColor and Glasmio semantic palette. */
internal object ThemeColors {
    val presets = listOf("默认白色", "奶龙黄", "酷安绿", "天空蓝", "自定义")
    fun valid(value: String) = Regex("^#[0-9a-fA-F]{6}$").matches(value.trim())
    fun normalize(value: String) = value.trim().takeIf(::valid)?.uppercase(Locale.ROOT) ?: "#0088FF"
    fun parse(value: String): Color = Color(android.graphics.Color.parseColor(normalize(value)))
    fun preset(p: Preferences): Color? = when (p.themeColor) {
        "奶龙黄" -> Color(0xFFFFD447)
        "酷安绿" -> Color(0xFF079A59)
        "天空蓝" -> Color(0xFF2586D3)
        "自定义" -> parse(p.customAccent)
        else -> null
    }
    @Composable
    fun controller(p: Preferences): ThemeController {
        val mode = if (p.monetEnabled) when (p.theme) {
            "亮色" -> ColorSchemeMode.MonetLight
            "暗色" -> ColorSchemeMode.MonetDark
            else -> ColorSchemeMode.MonetSystem
        } else when (p.theme) {
            "亮色" -> ColorSchemeMode.Light
            "暗色" -> ColorSchemeMode.Dark
            else -> ColorSchemeMode.System
        }
        return remember(mode, p.themeColor, p.monetWallpaper, p.customAccent) {
            val accent = preset(p)
            val light = io.github.suqi8.coui.kmp.theme.lightColorScheme()
            val dark = io.github.suqi8.coui.kmp.theme.darkColorScheme()
            ThemeController(colorSchemeMode = mode,
                lightColors = if (accent == null) light else light.copy(
                    backgroundWithCard = tint(light.backgroundWithCard, accent, false),
                    background = tint(light.background, accent, false),
                    card = tint(light.card, accent, false),
                    cardBackground = tint(light.cardBackground, accent, false)),
                darkColors = if (accent == null) dark else dark.copy(
                    backgroundWithCard = tint(dark.backgroundWithCard, accent, true),
                    background = tint(dark.background, accent, true),
                    card = tint(dark.card, accent, true),
                    cardBackground = tint(dark.cardBackground, accent, true)),
                themeColor = accent?.let { COUIThemeColor.fromColor(it) } ?: COUIThemeColors.Green,
                keyColor = if (p.monetEnabled && !p.monetWallpaper) parse(p.customAccent) else null)
        }
    }

    @Composable
    fun iosColors(p: Preferences, dark: Boolean): GlassColors {
        val dynamic = if (p.monetEnabled) controller(p).currentColors() else null
        val accent = dynamic?.primary ?: preset(p)
            ?: if (dark) Color(0xFF0091FF) else Color(0xFF0088FF)
        val base = defaultGlassColors(dark, accent)
        if (dynamic != null) return base.copy(
            groupedBackground = dynamic.backgroundWithCard,
            elevatedBackground = dynamic.cardBackground,
            container = dynamic.card,
            content = dynamic.labelPrimary,
            secondaryContent = dynamic.labelSecondary,
            tertiaryContent = dynamic.labelTertiary,
            prominentContainer = dynamic.containerTheme)
        return if (preset(p) == null) base else base.copy(
            groupedBackground = tint(base.groupedBackground, accent, dark),
            elevatedBackground = tint(base.elevatedBackground, accent, dark),
            container = tint(base.container, accent, dark))
    }

    fun tint(base: Color, accent: Color, dark: Boolean) = lerp(base, accent, if (dark) .11f else .07f)
}

@Composable
internal fun ThemeColorDialog(user: UserData, onDismiss: () -> Unit) {
    val current = user.settings
    var preset by remember { mutableStateOf(current.themeColor) }
    var monet by remember { mutableStateOf(current.monetEnabled) }
    var wallpaper by remember { mutableStateOf(current.monetWallpaper) }
    var hex by remember { mutableStateOf(current.customAccent) }
    var picker by remember { mutableStateOf(false) }
    val needsHex = if (monet) !wallpaper else preset == "自定义"
    AppAlertDialog(onDismissRequest = onDismiss, title = stringResource(R.string.theme_color_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!monet) {
                ThemeColors.presets.forEach { name ->
                    AppListRow(stringResource(when (name) {
                        "奶龙黄" -> R.string.theme_nailong
                        "酷安绿" -> R.string.theme_green
                        "天空蓝" -> R.string.theme_blue
                        "自定义" -> R.string.theme_custom
                        else -> R.string.theme_white
                    }), detail = if (preset == name) stringResource(R.string.ui_selected) else "",
                        onClick = { preset = name }, trailing = {
                            val preview = ThemeColors.preset(current.copy(themeColor = name, customAccent = hex))
                                ?: Color(0xFFF9F9FA)
                            Box(Modifier.size(32.dp, 22.dp)
                                .background(preview, RoundedCornerShape(6.dp))
                                .border(1.dp, LocalGlassColors.current.secondaryContent.copy(alpha = .30f), RoundedCornerShape(6.dp)))
                        })
                }
            }
            AppSwitchPreference(title = { Text(stringResource(R.string.theme_monet)) }, checked = monet,
                onCheckedChange = { monet = it })
            if (monet) AppSwitchPreference(title = { Text(stringResource(R.string.theme_wallpaper)) }, checked = wallpaper,
                onCheckedChange = { wallpaper = it })
            if (needsHex) {
                AppTextField(hex, { hex = it.take(7) }, Modifier.fillMaxWidth(), placeholder = "#0088FF")
                AppButton(onClick = { picker = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.theme_color_spectrum)) }
                if (!ThemeColors.valid(hex)) InfoNote(stringResource(R.string.theme_hex_hint))
            }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !needsHex || ThemeColors.valid(hex),
                onClick = {
                    user.updateSettings(user.settings.copy(themeColor = preset, monetEnabled = monet,
                        monetWallpaper = wallpaper, customAccent = ThemeColors.normalize(hex)))
                    onDismiss()
                }) { Text(stringResource(R.string.theme_apply)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = onDismiss) { Text(stringResource(R.string.ui_cancel)) }
        }
    }
    GlasmioColorPicker(visible = picker, selectedColor = ThemeColors.parse(hex),
        onColorSelected = { color -> hex = String.format(Locale.ROOT, "#%06X", color.toArgb() and 0xFFFFFF) },
        onDismiss = { picker = false }, title = stringResource(R.string.theme_color_spectrum),
        showOpacity = false, labels = GlasmioColorPickerLabels(
            grid = stringResource(R.string.color_grid), spectrum = stringResource(R.string.color_spectrum),
            sliders = stringResource(R.string.color_sliders), opacity = stringResource(R.string.color_opacity)))
}
