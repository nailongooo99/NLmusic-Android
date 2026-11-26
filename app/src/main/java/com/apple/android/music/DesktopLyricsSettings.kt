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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*
import kotlin.math.roundToInt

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
    AppAlertDialog(onDismissRequest = onClose, title = "桌面歌词设置",
        message = "可将歌词拖动到喜欢的位置；锁定歌词后支持触摸穿透。",
        // The Glasmio dialog title stays fixed while the settings below scroll.
        titleContent = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("桌面歌词设置", style = AppTypography.headline)
                AppButton(onClick = onClose, size = GlasmioButtonSize.Small,
                    sampleBackdrop = false) { Text("完成") }
            }
        }) {
        Column(Modifier.heightIn(max = 495.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppGroupedList {
                AppSwitchPreference(title = { Text("显示桌面歌词") },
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
                AppSwitchPreference(title = { Text("锁定歌词窗口") },
                    description = "锁定后可穿透点击，不影响其他应用",
                    checked = s.locked, onCheckedChange = { checked -> update { it.copy(locked = checked) } })
                AppSwitchPreference(title = { Text("歌词切换动画") }, checked = s.animate,
                    onCheckedChange = { checked -> update { it.copy(animate = checked) } })
                AppSwitchPreference(title = { Text("单行歌词") }, checked = s.singleLine,
                    onCheckedChange = { checked -> update { it.copy(singleLine = checked) } })
            }
            Text("歌词主题色", style = AppTypography.subheadline)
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
            ) { Text("重置预设") }
            Text("歌词水平对齐方式", style = AppTypography.subheadline)
            AppSegmentedControl(items = listOf("left" to "居左", "center" to "居中", "right" to "居右"),
                selected = s.horizontal, onSelected = { value -> update { it.copy(horizontal = value) } },
                modifier = Modifier.fillMaxWidth())
            Text("歌词垂直对齐方式", style = AppTypography.subheadline)
            AppSegmentedControl(items = listOf("top" to "居顶", "middle" to "居中", "bottom" to "居底"),
                selected = s.vertical, onSelected = { value -> update { it.copy(vertical = value) } },
                modifier = Modifier.fillMaxWidth())
            if (!Settings.canDrawOverlays(context)) {
                Text("尚未授予悬浮窗权限。点击“显示桌面歌词”后，将前往系统设置完成授权。部分品牌还需要开启“显示在其他应用上层”。",
                    style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
            }
        }
    }
}

@Composable
private fun DesktopSlider(label: String, suffix: String, value: Int, min: Int, max: Int,
                          onValue: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = AppTypography.subheadline)
            Text(suffix, style = AppTypography.caption1,
                color = LocalGlassColors.current.secondaryContent)
        }
        AppSlider(value = (value - min).toFloat() / (max - min),
            onValueChange = { ratio -> onValue((min + ratio * (max - min)).roundToInt().coerceIn(min, max)) },
            modifier = Modifier.fillMaxWidth())
    }
}
