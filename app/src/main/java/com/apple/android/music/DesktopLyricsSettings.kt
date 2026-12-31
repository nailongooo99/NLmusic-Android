package com.apple.android.music

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** In-player LX desktop lyric controls, using the upstream Glasmio group/switch/slider/dialog. */
@Composable
fun DesktopLyricsSettingsDialog(user: UserData, onClose: () -> Unit) {
    val context = LocalContext.current
    var pendingPermission by remember { mutableStateOf(false) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(context) && pendingPermission) {
            user.updateSettings(user.settings.copy(desktop = user.settings.desktop.copy(enabled = true)))
        }
        pendingPermission = false
    }
    fun update(block: (DesktopLyricPreferences) -> DesktopLyricPreferences) {
        user.updateSettings(user.settings.copy(desktop = block(user.settings.desktop)))
    }
    val s = user.settings.desktop
    var customColorTarget by remember { mutableStateOf<String?>(null) }
    if (customColorTarget == null) AppAlertDialog(onDismissRequest = onClose, title = androidx.compose.ui.res.stringResource(R.string.localized_7a3462be10f5),
        message = "可将歌词拖动到喜欢的位置；锁定歌词后支持触摸穿透。",
        // The Glasmio dialog title stays fixed while the settings below scroll.
        titleContent = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text(androidx.compose.ui.res.stringResource(R.string.localized_7a3462be10f5), style = AppTypography.headline)
                AppButton(onClick = onClose, size = GlasmioButtonSize.Small,
                    sampleBackdrop = false) { Text(androidx.compose.ui.res.stringResource(R.string.ui_done)) }
            }
        }, fixedHeader = true) {
        Column(Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppGroupedList {
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_67468245f872)) },
                    showTopSeparator = false, checked = s.enabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !Settings.canDrawOverlays(context)) {
                            pendingPermission = true
                            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}"))
                            runCatching { requestPermission.launch(intent) }.onFailure {
                                requestPermission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                            }
                        } else update { it.copy(enabled = enabled) }
                    })
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_8838f6b476db)) },
                    description = "锁定后可穿透点击，不影响其他应用",
                    checked = s.locked, onCheckedChange = { checked -> update { it.copy(locked = checked) } })
                AppSwitchPreference(title = { Text("截图/录屏时隐藏桌面歌词") },
                    description = "仅保护桌面歌词悬浮窗，不限制应用界面截图",
                    checked = s.hideOnCapture, onCheckedChange = { checked -> update { it.copy(hideOnCapture = checked) } })
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_b02c4e2c13f4)) }, checked = s.animate,
                    onCheckedChange = { checked -> update { it.copy(animate = checked) } })
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_6e6e4295c028)) }, checked = s.singleLine,
                    onCheckedChange = { checked -> update { it.copy(singleLine = checked) } })
            }
            Text(androidx.compose.ui.res.stringResource(R.string.desktop_lyric_wrap_mode), style = AppTypography.subheadline)
            AppSegmentedControl(
                items = listOf(
                    DesktopLyricWrapPolicy.JUMP to androidx.compose.ui.res.stringResource(R.string.desktop_lyric_wrap_jump),
                    DesktopLyricWrapPolicy.CONTINUE to androidx.compose.ui.res.stringResource(R.string.desktop_lyric_wrap_continue)),
                selected = s.wrapMode, onSelected = { value -> update { it.copy(wrapMode = value) } },
                modifier = Modifier.fillMaxWidth())
            Text(androidx.compose.ui.res.stringResource(R.string.desktop_lyric_wrap_help),
                style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
            Text(androidx.compose.ui.res.stringResource(R.string.localized_c42b0ad7e246), style = AppTypography.subheadline)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("#07C556" to "经典绿", "#42A5F5" to "晴空蓝", "#F7B65E" to "暖金",
                    "#E68FB6" to "樱粉", "#FCFCFC" to "纯白", "#AD95E5" to "丁香紫")
                    .forEach { (value, label) ->
                        AppIconButton(onClick = { update { it.copy(color = value) } }, size = 40.dp) {
                            Box(Modifier.size(if (s.color == value) 30.dp else 25.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(android.graphics.Color.parseColor(value))),
                                contentAlignment = Alignment.Center) {
                                if (s.color == value) Text("✓", color = Color(0xFF22323A),
                                    style = AppTypography.caption1)
                            }
                        }
                    }
            }
            Text("当前颜色：${s.color}", style = AppTypography.caption2,
                color = LocalGlassColors.current.secondaryContent)
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { customColorTarget = "played" }) {
                Text("自定义已播放歌词颜色")
            }
            Text("未播放的歌词的颜色", style = AppTypography.subheadline)
            AppSegmentedControl(
                items = listOf("auto" to "自动反色", "#000000" to "黑色", "#FFFFFF" to "白色") +
                    if (s.unplayedColor !in setOf("auto", "#000000", "#FFFFFF"))
                        listOf(s.unplayedColor to "自定义") else emptyList(),
                selected = s.unplayedColor, onSelected = { value -> update { it.copy(unplayedColor = value) } },
                modifier = Modifier.fillMaxWidth())
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { customColorTarget = "unplayed" }) {
                Text("自定义未播放歌词颜色" + if (s.unplayedColor.startsWith("#")) " · ${s.unplayedColor}" else "")
            }
            DesktopSlider("歌词字体大小", "${s.fontSize}", s.fontSize, 70, 240) {
                update { d -> d.copy(fontSize = it) }
            }
            DesktopSlider("窗口百分比宽度", "${s.widthPercent}%", s.widthPercent, 30, 100) {
                update { d -> d.copy(widthPercent = it) }
            }
            DesktopSlider("最大行数", "${s.maxLines} 行", s.maxLines, 1, 5) {
                update { d -> d.copy(maxLines = it) }
            }
            DesktopSlider("歌词字体透明度", "${s.opacityPercent}%", s.opacityPercent, 10, 100) {
                update { d -> d.copy(opacityPercent = it) }
            }
            AppButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val preset = DesktopLyricPreferences()
                    update { current -> current.copy(
                        fontSize = preset.fontSize,
                        widthPercent = preset.widthPercent,
                        maxLines = preset.maxLines,
                        opacityPercent = preset.opacityPercent,
                    ) }
                },
                sampleBackdrop = false,
            ) { Text(androidx.compose.ui.res.stringResource(R.string.localized_a34c0c86fc7f)) }
            Text(androidx.compose.ui.res.stringResource(R.string.localized_aa0a72216c2b), style = AppTypography.subheadline)
            AppSegmentedControl(items = listOf("left" to "居左", "center" to "居中", "right" to "居右"),
                selected = s.horizontal, onSelected = { value -> update { it.copy(horizontal = value) } },
                modifier = Modifier.fillMaxWidth())
            Text(androidx.compose.ui.res.stringResource(R.string.localized_6163b6924f65), style = AppTypography.subheadline)
            AppSegmentedControl(items = listOf("top" to "居顶", "middle" to "居中", "bottom" to "居底"),
                selected = s.vertical, onSelected = { value -> update { it.copy(vertical = value) } },
                modifier = Modifier.fillMaxWidth())
            if (!Settings.canDrawOverlays(context)) {
                Text("尚未授予悬浮窗权限。点击“显示桌面歌词”后，将前往系统设置完成授权。部分品牌还需要开启“显示在其他应用上层”。",
                    style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
            }
        }
    }
    customColorTarget?.let { target ->
        val selected = if (target == "played") s.color else s.unplayedColor
        val initial = Color(android.graphics.Color.parseColor(
            LyricDisplayPolicy.normalizeColor(selected).takeUnless { it == "auto" } ?: "#FFFFFF"))
        val title = if (target == "played") "已播放歌词颜色" else "未播放歌词颜色"
        var draft by remember(target) { mutableStateOf(initial) }
        var changed by remember(target) { mutableStateOf(false) }
        fun select(color: Color) {
            val hex = String.format(java.util.Locale.ROOT, "#%06X", color.toArgb() and 0xFFFFFF)
            update { if (target == "played") it.copy(color = hex) else it.copy(unplayedColor = hex) }
        }
        if (LocalColorOsFluidStyle.current) {
            AppAlertDialog(onDismissRequest = { customColorTarget = null }, title = title) {
                io.github.suqi8.coui.kmp.basic.ColorPicker(color = draft, onColorChanged = { draft = it })
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    select(draft); customColorTarget = null
                }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_ok)) }
            }
        } else {
            val rate = LocalAppFrameRate.current
            GlasmioColorPicker(visible = true, selectedColor = initial, onColorSelected = { draft = it; changed = true },
                onDismiss = { if (changed) select(draft); customColorTarget = null }, title = title,
                labels = GlasmioColorPickerLabels("网格", "色谱", "滑块", "透明度"),
                modifier = Modifier.appFrameRate(rate), showOpacity = false,
                windowContent = { ApplyDialogRefreshRate() })
        }
    }
}

@Composable
private fun DesktopSlider(label: String, suffix: String, value: Int, min: Int, max: Int,
                          onValue: (Int) -> Unit) {
    var draft by remember(value, min, max) { mutableFloatStateOf(value.toFloat()) }
    val preview = draft.roundToInt().coerceIn(min, max)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = AppTypography.subheadline)
            Text(suffix.replaceFirst(value.toString(), preview.toString()), style = AppTypography.caption1,
                color = LocalGlassColors.current.secondaryContent)
        }
        AppSlider(value = (draft - min) / (max - min),
            onValueChange = { ratio -> draft = min + ratio * (max - min) },
            modifier = Modifier.fillMaxWidth(),
            onValueChangeFinished = { draft.roundToInt().coerceIn(min, max).takeIf { it != value }?.let(onValue) },
            onValueChangeCancelled = { draft = value.toFloat() })
    }
}


/** Preserve the theme's ink for automatic colors, just as the desktop picker does. */
internal fun lyricColor(value: String, fallback: Color): Color {
    val normalized = LyricDisplayPolicy.normalizeColor(value)
    return if (normalized == "auto") fallback else Color(android.graphics.Color.parseColor(normalized))
}

/** LX player-setting popup pattern, using the existing Glasmio and COUI dialog/picker controls.
 * Draft settings are committed together; dismissal never changes the user's saved preferences. */
@Composable
internal fun PlayerLyricsSettingsDialog(user: UserData, song: MusicTrack? = null, recordingOrigin: MusicTrack? = null, expandOffsetInitially: Boolean = false, onClose: () -> Unit) {
    // Keep a fixed recording target for the lifetime of this dialog, even if playback advances.
    val target = remember { song }
    val targetOrigin = remember { recordingOrigin }
    val savedOffset = remember { target?.let { user.lyricOffset(it, targetOrigin) } ?: 0 }
    var offsetText by remember { mutableStateOf(savedOffset.toString()) }
    var offsetTouched by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var offsetExpanded by remember(target?.libraryKey) { mutableStateOf(expandOffsetInitially) }
    val offsetValue = offsetText.toIntOrNull()?.takeIf { it in -60000..60000 }
    var draft by remember { mutableStateOf(user.settings.playerLyrics.normalized()) }
    var fontText by remember { mutableStateOf(draft.fontSize.toString()) }
    var colorTarget by remember { mutableStateOf<String?>(null) }
    val size = fontText.toIntOrNull()?.takeIf { it in 1..200 }
    fun save() {
        val valid = fontText.toIntOrNull()?.takeIf { it in 1..200 } ?: return
        if (saving) return
        val value = offsetValue
        if (target != null && value == null) return
        val appearance = draft.copy(fontSize = valid).normalized()
        saving = true
        saveError = ""
        scope.launch {
            try {
                if (target != null && value != null && (value != savedOffset || offsetTouched && value == 0) &&
                    !user.setLyricOffset(target, value, targetOrigin)) {
                    saveError = "时间偏移保存失败，请重试"
                    return@launch
                }
                user.updateSettings(user.settings.copy(playerLyrics = appearance))
                onClose()
            } finally { saving = false }
        }
    }
    if (colorTarget == null) AppAlertDialog(onDismissRequest = { if (!saving) onClose() }, title = androidx.compose.ui.res.stringResource(R.string.localized_13c2f86425fa),
        titleContent = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text(androidx.compose.ui.res.stringResource(R.string.localized_13c2f86425fa), style = AppTypography.headline, modifier = Modifier.weight(1f))
                AppButton(onClick = ::save, enabled = !saving && size != null && (target == null || offsetValue != null), size = GlasmioButtonSize.Small,
                    sampleBackdrop = false) { Text(androidx.compose.ui.res.stringResource(R.string.ui_save)) }
            }
        }, fixedHeader = true) {
        Column(Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (saveError.isNotBlank()) InfoNote(saveError)
            if (target == null && expandOffsetInitially) InfoNote("请先播放一首歌曲，再设置该录音版本的时间偏移。")
            if (target != null) {
                AppListRow("时间偏移（仅此歌曲）", detail = if (offsetExpanded) "收起" else "展开",
                    showTopSeparator = false, onClick = { offsetExpanded = !offsetExpanded },
                    trailing = { AppIcon(if (offsetExpanded) "chevron.up" else "chevron.down", null, size = 14.dp) })
                if (offsetExpanded) {
                InfoNote("当前调整：${target.title} · ${target.artist}。歌词显示过早时选「延后」，显示过晚时选「提前」。")
                if (offsetValue != null) InfoNote(lyricOffsetDescription(offsetValue))
                AppTextField(offsetText, { offsetTouched = true; offsetText = it.take(7) }, Modifier.fillMaxWidth(),
                    placeholder = "精确调整（毫秒，-60000 至 60000）")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(onClick = { offsetTouched = true; offsetText = ((offsetValue ?: 0) - 100).coerceAtLeast(-60000).toString() },
                        modifier = Modifier.weight(1f)) { Text("提前0.1秒") }
                    AppButton(onClick = { offsetTouched = true; offsetText = "0" }, modifier = Modifier.weight(1f)) { Text(androidx.compose.ui.res.stringResource(R.string.localized_ba2e93e73037)) }
                    AppButton(onClick = { offsetTouched = true; offsetText = ((offsetValue ?: 0) + 100).coerceAtMost(60000).toString() },
                        modifier = Modifier.weight(1f)) { Text("延后0.1秒") }
                }
                AppSlider(value = ((offsetValue ?: savedOffset) + 60000) / 120000f,
                    onValueChange = { ratio ->
                        offsetTouched = true
                        offsetText = (kotlin.math.round((ratio * 120000f - 60000f) / 100f).toInt() * 100)
                            .coerceIn(-60000, 60000).toString()
                    }, modifier = Modifier.fillMaxWidth())
                OffsetListeningPreview(target, offsetValue ?: savedOffset)
                if (offsetValue == null) InfoNote("请输入 -60000 至 60000 的整数")
                }
            }
            Text(androidx.compose.ui.res.stringResource(R.string.localized_cf89c68b5f69), style = AppTypography.title2)
            AppWrappingChoices(items = LyricAnimation.entries.map { it.name to it.label },
                selected = draft.animation.name,
                onSelected = { draft = draft.selectAnimation(LyricAnimation.fromStored(it)) })
            LyricAnimationPreview(draft)
            if (draft.animation == LyricAnimation.CLASSIC) {
                DesktopSlider("动画速度", "${draft.animationSpeed}%", draft.animationSpeed, 25, 200) {
                    draft = draft.copy(animationSpeed = it)
                }
                DesktopSlider("动画强度", "${draft.animationIntensity}%", draft.animationIntensity, 0, 100) {
                    draft = draft.copy(animationIntensity = it)
                }
            } else UpstreamLyricSettings(draft) { draft = it }
            AppGroupedList {
                AppSwitchPreference(title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_876f9197d585)) }, checked = draft.coverBackground,
                    showTopSeparator = false, onCheckedChange = { draft = draft.copy(coverBackground = it) })
                if (draft.animation == LyricAnimation.CLASSIC)
                    AppSwitchPreference(title = { Text(draft.animation.decorationLabel) }, checked = draft.stageDecoration,
                        onCheckedChange = { draft = draft.copy(stageDecoration = it) })
                AppSwitchPreference(title = { Text("公共歌词与封面补全") }, checked = draft.publicMetadata,
                    description = "缺失时查询 AMLL / LRCLIB / iTunes，仅发送歌曲编号、歌名、歌手、专辑等歌曲信息",
                    onCheckedChange = { draft = draft.copy(publicMetadata = it) })
            }
            DesktopSlider("歌词字体大小", "${size ?: draft.fontSize} sp", size ?: draft.fontSize, 1, 200) {
                draft = draft.copy(fontSize = it)
                fontText = it.toString()
            }
            AppTextField(fontText, { value ->
                fontText = value.filter { it in '0'..'9' }.take(3)
                fontText.toIntOrNull()?.takeIf { it in 1..200 }?.let { draft = draft.copy(fontSize = it) }
            }, Modifier.fillMaxWidth(), placeholder = "输入 1–200",
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
            if (size == null) Text("请输入 1–200 之间的整数", color = LocalGlassColors.current.destructive,
                style = AppTypography.caption1)
            Text("歌词模糊虚化设置", style = AppTypography.title2)
            Text("未播放歌词虚化", style = AppTypography.subheadline)
            AppWrappingChoices(items = listOf("always" to "持续虚化", "scroll" to "滑动时不虚化", "never" to "永不虚化"),
                selected = if (draft.neverBlur) "never" else if (draft.clearBlurWhileBrowsing) "scroll" else "always",
                onSelected = { draft = draft.copy(neverBlur = it == "never", clearBlurWhileBrowsing = it == "scroll") })
            val autoInk = if (LocalColorOsFluidStyle.current)
                io.github.suqi8.coui.kmp.theme.COUITheme.colorScheme.labelPrimary else Color.White
            Text("${draft.animation.label} · 独立歌词颜色", style = AppTypography.title2)
             listOf("played" to "已播放歌词颜色", "unplayed" to "未播放歌词颜色").forEach { (target, title) ->
                val value = if (target == "played") draft.playedColor else draft.unplayedColor
                Text(title, style = AppTypography.subheadline)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(26.dp).clip(RoundedCornerShape(13.dp))
                        .background(lyricColor(value, autoInk)))
                    Text(if (value == "auto") "跟随主题" else value, style = AppTypography.caption1,
                        modifier = Modifier.weight(1f))
                    AppButton(onClick = {
                        draft = if (target == "played") draft.copy(playedColor = "auto")
                            else draft.copy(unplayedColor = "auto")
                    }, size = GlasmioButtonSize.Small, sampleBackdrop = false) { Text(androidx.compose.ui.res.stringResource(R.string.ui_auto)) }
                }
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = { colorTarget = target }) {
                    Text("自定义$title")
                }
            }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                draft = PlayerLyricPreferences()
                fontText = draft.fontSize.toString()
            }, sampleBackdrop = false) { Text(androidx.compose.ui.res.stringResource(R.string.localized_ba2e93e73037)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
    colorTarget?.let { target ->
        val title = if (target == "played") "已播放歌词颜色" else "未播放歌词颜色"
        val value = if (target == "played") draft.playedColor else draft.unplayedColor
        val initial = lyricColor(value, if (LocalColorOsFluidStyle.current)
            io.github.suqi8.coui.kmp.theme.COUITheme.colorScheme.labelPrimary else Color.White)
        var selected by remember(target) { mutableStateOf(initial) }
        var changed by remember(target) { mutableStateOf(false) }
        fun select(color: Color) {
            val hex = String.format(java.util.Locale.ROOT, "#%06X", color.toArgb() and 0xFFFFFF)
            draft = if (target == "played") draft.copy(playedColor = hex) else draft.copy(unplayedColor = hex)
        }
        if (LocalColorOsFluidStyle.current) {
            AppAlertDialog(onDismissRequest = { colorTarget = null }, title = title) {
                io.github.suqi8.coui.kmp.basic.ColorPicker(color = selected, onColorChanged = { selected = it })
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    select(selected); colorTarget = null
                }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_ok)) }
            }
        } else {
            GlasmioColorPicker(visible = true, selectedColor = initial,
                onColorSelected = { selected = it; changed = true },
                onDismiss = { if (changed) select(selected); colorTarget = null }, title = title,
                labels = GlasmioColorPickerLabels("网格", "色谱", "滑块", "透明度"),
                modifier = Modifier.appFrameRate(LocalAppFrameRate.current), showOpacity = false,
                windowContent = { ApplyDialogRefreshRate() })
        }
    }
}

@Composable
private fun OffsetListeningPreview(target: MusicTrack, offset: Int) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val player = remember(context) { MusicRuntime.player(context) }
    val user = remember(context) { MusicRuntime.user(context) }
    var raw by remember(target.libraryKey) { mutableStateOf<List<LyricLine>>(emptyList()) }
    LaunchedEffect(target.libraryKey, user.settings.lyricSource, user.settings.playerLyrics.publicMetadata) {
        raw = try { LyricRepository.get(context.applicationContext, target) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { emptyList() }
    }
    var position by remember { mutableStateOf(0L) }
    LaunchedEffect(player, target.libraryKey) {
        while (true) {
            position = player.positionForLyrics().toLong()
            kotlinx.coroutines.delay(100L)
        }
    }
    val same = player.track?.sameSong(target) == true
    val lines = remember(raw, offset, player.duration, player.buffering) {
        shiftedLyrics(previewLyrics(target, player.duration.toLong(), player.buffering, raw, "").first, offset)
    }
    val line = lines.getOrNull(LyricsParser.activeIndex(lines, position))
    InfoNote(if (!same) "试听预览：原歌曲已切换，偏移仍只保存到原歌曲"
        else "试听预览：" + (line?.text ?: "等待当前歌词"))
}
