package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.player.stage.*
import io.github.neoruaa.glasmio.core.LocalGlassColors

/** Render original setting schemas with NLmusic's existing COUI/Glasmio controls. */
@Composable
internal fun UpstreamLyricSettings(prefs: PlayerLyricPreferences, onChange: (PlayerLyricPreferences) -> Unit) {
    StageDevice.resolve(LocalContext.current)
    val mode = remember(prefs.animation) { LyricVisualizers.byId(prefs.animation.upstreamId) }
    val raw = prefs.stageSettings[mode.id].orEmpty()
    val schema = mode.settings
    if (schema.isEmpty()) return
    val values = remember(schema, raw) { SettingValues(schema, raw) }
    fun change(key: String, value: String) {
        val updated = sanitizeSettings(schema, raw + (key to value))
        onChange(prefs.copy(stageSettings = prefs.stageSettings + (mode.id to updated)))
    }
    Text("${mode.label} · 动画配置", style = AppTypography.title2)
    for (setting in schema) if (values.visible(setting)) key(setting.key, mode.id) {
        when (setting) {
            is LyricSetting.Choice -> {
                Text(setting.label, style = AppTypography.subheadline)
                AppWrappingChoices(items = setting.options, selected = values.choice(setting.key),
                    onSelected = { change(setting.key, it) })
            }
            is LyricSetting.Toggle -> AppGroupedList {
                AppSwitchPreference(title = { Text(setting.label) }, checked = values.toggle(setting.key),
                    showTopSeparator = false, onCheckedChange = { change(setting.key, it.toString()) })
            }
            is LyricSetting.Number -> StageNumericControl(setting.label, setting.min, setting.max,
                values.number(setting.key), setting.format) {
                change(setting.key, setting.clamp(it).toString())
            }
            is LyricSetting.Slider -> StageNumericControl(setting.label, setting.min, setting.max,
                values.slider(setting.key), setting.format) {
                change(setting.key, setting.clamp(setting.snap(it)).toString())
            }
            is LyricSetting.Color -> {
                val stored = values.color(setting.key).toHex()
                var input by remember(stored) { mutableStateOf(stored) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(values.color(setting.key)))
                    Text(setting.label, style = AppTypography.subheadline)
                }
                AppTextField(input, { text ->
                    input = text.take(7)
                    parseHexColor(input)?.let { change(setting.key, it.toHex()) }
                }, Modifier.fillMaxWidth(), placeholder = "#RRGGBB")
            }
        }
        setting.summary?.let { Text(it, style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent) }
    }
    AppButton(onClick = { onChange(prefs.copy(stageSettings = prefs.stageSettings - mode.id)) },
        modifier = Modifier.fillMaxWidth(), sampleBackdrop = false) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_6a2271e6a8fe)) }
    if (mode.hiddenSettings > 0)
        Text("原模组还有 ${mode.hiddenSettings} 项保持其原始默认值。", style = AppTypography.caption1,
            color = LocalGlassColors.current.secondaryContent)
}

@Composable
private fun StageNumericControl(label: String, min: Float, max: Float, value: Float,
                                format: (Float) -> String, update: (Float) -> Unit) {
    var draft by remember(min, max, value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = AppTypography.subheadline)
            Text(format(draft), style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
        }
        if (max > min) AppSlider(value = ((draft - min) / (max - min)).coerceIn(0f, 1f),
            onValueChange = { draft = min + it.coerceIn(0f, 1f) * (max - min) },
            modifier = Modifier.fillMaxWidth(),
            onValueChangeFinished = { if (draft != value) update(draft) },
            onValueChangeCancelled = { draft = value })
    }
}
