package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val green = Color(0xFF25B78F)
private val sky = Color(0xFF64AEE8)
private val peach = Color(0xFFF3A976)

internal fun formatDuration(ms: Long): String {
    val minutes = ms.coerceAtLeast(0L) / 60_000
    return when {
        minutes < 60 -> "${minutes} 分钟"
        minutes < 1_440 -> "${minutes / 60} 小时 ${minutes % 60} 分"
        else -> "${minutes / 1_440} 天 ${(minutes % 1_440) / 60} 小时"
    }
}

@Composable
fun ListeningStatisticsScreen(user: UserData, state: LazyListState,
                             padding: PaddingValues, collapse: () -> Float) {
    var snapshot by remember { mutableStateOf<ListeningSnapshot?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember { mutableIntStateOf(13) }
    var wallTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var exportInProgress by remember { mutableStateOf(false) }
    var exportMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(user, refresh) {
        val report = withContext(Dispatchers.IO) {
            user.statistics.snapshot() to user.statistics.topListenedTracks()
        }
        snapshot = report.first
        // The statistics table intentionally stores no artwork URLs. Resolve matching
        // private collection covers first; otherwise use the existing LX cover adapter.
        val known = (user.recent + user.favorites).associateBy { "${it.platform.key}:${it.id}" }
        wallTracks = report.second.map { track ->
            known["${track.platform.key}:${track.id}"]?.takeIf { it.cover.isNotBlank() } ?: track
        }
    }
    val stats = snapshot
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { LargeTitle("听歌统计", collapse) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("每一首，都留下聆听的痕迹", style = AppTypography.subheadline,
                    modifier = Modifier.weight(1f), color = LocalGlassColors.current.secondaryContent)
                AppIconButton(onClick = { refresh++ }, size = 42.dp) {
                    AppIcon(SfSymbol.ArrowClockwise, "刷新统计", size = 19.dp)
                }
            }
        }
        if (stats == null) {
            item { Text("正在读取本地听歌记录…", style = AppTypography.subheadline) }
        } else {
            item { AppPreferenceGroupTitle("累计听歌时长") }
            item {
                AppGroupedList {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricCell("今天", formatDuration(stats.today), Modifier.weight(1f))
                        MetricCell("本周", formatDuration(stats.week), Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricCell("本月", formatDuration(stats.month), Modifier.weight(1f))
                        MetricCell("累计", formatDuration(stats.total), Modifier.weight(1f))
                    }
                }
            }
            item { AppPreferenceGroupTitle("听歌数量") }
            item {
                AppGroupedList {
                    AppListRow("有效听过的不同歌曲", detail = "${stats.uniqueSongs} 首", showTopSeparator = false)
                    AppListRow("有效播放次数", detail = "${stats.plays} 次")
                    AppListRow("连续听歌天数", detail = "${stats.streak} 天")
                }
            }
            item { AppPreferenceGroupTitle("每日听歌趋势 · 最近 14 天") }
            item {
                AppGroupedList {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Legend(green, "听歌时长")
                            Legend(sky, "不同歌曲")
                        }
                        val day = stats.trend.getOrNull(selected.coerceIn(0, stats.trend.lastIndex))
                        if (day != null) Text("${day.day}   ${formatDuration(day.millis)}  ·  ${day.songs} 首",
                            style = AppTypography.subheadline)
                        val maxMs = stats.trend.maxOfOrNull { it.millis }?.coerceAtLeast(1L) ?: 1L
                        val maxSong = stats.trend.maxOfOrNull { it.songs }?.coerceAtLeast(1) ?: 1
                        Row(Modifier.fillMaxWidth().height(112.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.Bottom) {
                            stats.trend.forEachIndexed { idx, value ->
                                Column(Modifier.weight(1f).fillMaxHeight().clickable { selected = idx },
                                    verticalArrangement = Arrangement.Bottom) {
                                    Row(Modifier.fillMaxWidth().height(90.dp),
                                        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Box(Modifier.weight(1f).fillMaxHeight((value.millis.toFloat() / maxMs)
                                            .coerceIn(.035f, 1f)).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                            .background(if (selected == idx) green else green.copy(alpha = .55f)))
                                        Box(Modifier.weight(1f).fillMaxHeight((value.songs.toFloat() / maxSong)
                                            .coerceIn(.035f, 1f)).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                            .background(if (selected == idx) sky else sky.copy(alpha = .55f)))
                                    }
                                    Text(if (idx % 3 == 1) value.day.takeLast(2) else "·",
                                        style = AppTypography.caption2, fontSize = 9.sp,
                                        modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                        }
                    }
                }
            }
            item { AppPreferenceGroupTitle("听歌日历 · 最近 16 周") }
            item {
                AppGroupedList {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("颜色越深，代表当天听歌时间越长", style = AppTypography.caption1,
                            color = LocalGlassColors.current.secondaryContent)
                        val maxTime = stats.calendar.maxOfOrNull { it.millis }?.coerceAtLeast(1L) ?: 1L
                        val weeks = stats.calendar.chunked(7)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            weeks.forEach { days ->
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    days.forEach { record ->
                                        val ratio = (record.millis.toFloat() / maxTime).coerceIn(0f, 1f)
                                        Box(Modifier.fillMaxWidth().aspectRatio(1f)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(if (record.millis == 0L) green.copy(alpha = .10f)
                                                else green.copy(alpha = .3f + .7f * ratio)))
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("少", style = AppTypography.caption2)
                            (1..4).forEach { n ->
                                Box(Modifier.padding(start = 4.dp).size(10.dp)
                                    .clip(RoundedCornerShape(2.dp)).background(green.copy(alpha = n / 4f)))
                            }
                            Text("多", style = AppTypography.caption2, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
            item { AppPreferenceGroupTitle("唱片墙") }
            item {
                ListeningRecordWall(wallTracks, stats.uniqueSongs, exportInProgress,
                    onExport = { kind ->
                        if (!exportInProgress && wallTracks.isNotEmpty()) {
                            exportInProgress = true
                            exportMessage = "正在生成${if (kind == ListeningWallKind.POSTER) "海报" else "壁纸"}…"
                            scope.launch {
                                try {
                                    val result = ListeningWallExporter.save(context.applicationContext,
                                        wallTracks, kind, stats.uniqueSongs)
                                    exportMessage = "已保存到相册：${result.lastPathSegment.orEmpty()}"
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    exportMessage = "生成失败：${error.localizedMessage ?: "请检查存储空间与网络"}"
                                } finally { exportInProgress = false }
                            }
                        }
                    })
            }
            if (exportMessage.isNotBlank()) item(key = "wall-export-message") {
                InfoNote(exportMessage)
            }
            item { AppPreferenceGroupTitle("最爱歌曲榜 · TOP 10") }
            item {
                AppGroupedList {
                    if (stats.songs.isEmpty()) AppListRow("还没有有效播放记录", showTopSeparator = false)
                    stats.songs.forEachIndexed { idx, song ->
                        AppListRow("${idx + 1}. ${song.label}", subtitle = song.subtitle,
                            detail = "${song.plays} 次 · ${formatDuration(song.millis)}", showTopSeparator = idx != 0)
                    }
                }
            }
            item { AppPreferenceGroupTitle("最爱歌手榜 · TOP 10") }
            item {
                AppGroupedList {
                    if (stats.artists.isEmpty()) AppListRow("暂时没有记录", showTopSeparator = false)
                    stats.artists.forEachIndexed { idx, singer ->
                        AppListRow("${idx + 1}. ${singer.label}", detail = formatDuration(singer.millis),
                            showTopSeparator = idx != 0)
                    }
                }
            }
            item { AppPreferenceGroupTitle("听歌时间分布") }
            item {
                AppGroupedList {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val max = stats.dayparts.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
                        stats.dayparts.forEachIndexed { i, (label, millis) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label, style = AppTypography.subheadline)
                                Text(formatDuration(millis), style = AppTypography.caption1,
                                    color = LocalGlassColors.current.secondaryContent)
                            }
                            Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(9.dp))
                                .background(green.copy(alpha = .10f))) {
                                Box(Modifier.fillMaxWidth((millis.toFloat() / max).coerceIn(0f, 1f))
                                    .fillMaxHeight().clip(RoundedCornerShape(9.dp))
                                    .background(listOf(green, sky, peach, Color(0xFF9D92CB))[i]))
                            }
                        }
                    }
                }
            }
            item {
                Text("统计基于实际播放时长；暂停、缓冲、拖动进度条不会累计时长。歌曲听满 30 秒（短歌按一半时长，至少 5 秒）计为一次有效播放。数据仅存储在设备本地，可随备份文件导出。",
                    style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
            }
        }
    }
}

@Composable
private fun MetricCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
        Text(value, style = AppTypography.headline, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Text(label, style = AppTypography.caption2)
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes.toDouble() / (1024L * 1024 * 1024))
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes.toDouble() / (1024 * 1024))
    else -> "%.1f KB".format(bytes.toDouble() / 1024)
}

@Composable
fun StorageManagerScreen(state: LazyListState, padding: PaddingValues, collapse: () -> Float) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<MusicResourceCache.StorageSnapshot?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var deleteAudio by remember { mutableStateOf(true) }
    var deleteArtwork by remember { mutableStateOf(true) }
    var deleteLyrics by remember { mutableStateOf(true) }
    var deleteUi by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(refresh) {
        stats = withContext(Dispatchers.IO) { MusicResourceCache.storage(context) }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(15.dp)) {
        item { LargeTitle("存储空间管理", collapse) }
        item { AppPreferenceGroupTitle("设备空间使用情况") }
        item {
            AppGroupedList {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    if (stats == null) Text("正在统计存储空间…", style = AppTypography.subheadline)
                    else {
                        val total = stats!!.deviceTotal.coerceAtLeast(1L)
                        val appFrac = (stats!!.appUsed.toFloat() / total).coerceIn(0f, 1f)
                        val otherFrac = ((stats!!.deviceUsed - stats!!.appUsed).coerceAtLeast(0L).toFloat() / total)
                            .coerceIn(0f, 1f - appFrac)
                        Text("奶龙音乐占用 ${formatBytes(stats!!.appUsed)}",
                            style = AppTypography.headline, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(8.dp))
                            .background(green.copy(alpha = .11f))) {
                            if (appFrac > 0f) Box(Modifier.weight(appFrac).fillMaxHeight().background(green))
                            if (otherFrac > 0f) Box(Modifier.weight(otherFrac).fillMaxHeight().background(sky))
                            val free = (1f - appFrac - otherFrac).coerceAtLeast(0f)
                            if (free > 0f) Spacer(Modifier.weight(free))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Legend(green, "本应用")
                            Legend(sky, "其他已用")
                            Legend(green.copy(alpha = .2f), "剩余")
                        }
                        Text("本应用占设备总空间 ${(appFrac * 100).let { "%.3f".format(it) }}%  ·  设备总容量 ${formatBytes(total)}",
                            style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
                        Text("设备已用 ${formatBytes(stats!!.deviceUsed)}  ·  可用 ${formatBytes(total - stats!!.deviceUsed)}",
                            style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
                    }
                }
            }
        }
        item { AppPreferenceGroupTitle("资源缓存") }
        item {
            AppGroupedList {
                AppListRow("歌曲、图片及歌词缓存", detail = formatBytes(stats?.resources ?: 0L),
                    showTopSeparator = false)
                AppListRow("已播放及预取音频片段", detail = formatBytes(stats?.resourceCategories?.get("audio") ?: 0L))
                AppListRow("音乐封面", detail = formatBytes(stats?.resourceCategories?.get("artworks") ?: 0L))
                AppListRow("歌词文件", detail = formatBytes(stats?.resourceCategories?.get("lyrics") ?: 0L))
                AppListRow("临时 UI 素材", detail = formatBytes(stats?.resourceCategories?.get("ui") ?: 0L))
                AppListRow("缓存容量上限", detail = "20 GB")
                AppListRow("刷新使用量", onClick = { refresh++ },
                    leading = { AppIcon(SfSymbol.ArrowClockwise, null) })
                AppListRow("清理缓存资源", subtitle = "只清除自动缓存，不删除本地音频或听歌记录",
                    onClick = {
                        if (MusicRuntime.player(context).playing || MusicRuntime.player(context).buffering)
                            message = "请先暂停音乐，等待音频缓冲停止后再清理"
                        else confirm = true
                    }, leading = { AppIcon("trash", null) })
            }
        }
        item {
            Text("已缓存的网络歌曲和图片按最近使用时间自动淘汰旧资源。缓存文件可能被 Android 系统清理。用户通过系统文件选择器导入的歌曲不在清理范围内。",
                style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
        }
        if (clearing || message.isNotEmpty()) item {
            Text(if (clearing) "正在清理缓存…" else message, style = AppTypography.subheadline)
        }
    }
    if (confirm) {
        AppAlertDialog(onDismissRequest = { confirm = false }, title = "选择要清理的缓存",
            message = "只会清理选中的临时缓存，不会清除备份、听歌统计、音源优选记录、设置或通过文件选择器导入的音频。清理后相关数据需重新加载。") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppGroupedList {
                    AppSwitchPreference(title = { Text("音频片段") }, checked = deleteAudio,
                        showTopSeparator = false, onCheckedChange = { deleteAudio = it })
                    AppSwitchPreference(title = { Text("音乐封面") }, checked = deleteArtwork,
                        onCheckedChange = { deleteArtwork = it })
                    AppSwitchPreference(title = { Text("歌词文件") }, checked = deleteLyrics,
                        onCheckedChange = { deleteLyrics = it })
                    AppSwitchPreference(title = { Text("临时 UI 素材") }, checked = deleteUi,
                        onCheckedChange = { deleteUi = it })
                }
                AppButton(modifier = Modifier.fillMaxWidth(),
                    enabled = deleteAudio || deleteArtwork || deleteLyrics || deleteUi, onClick = {
                    confirm = false
                    if (MusicRuntime.player(context).playing || MusicRuntime.player(context).buffering) {
                        message = "播放或缓冲已恢复，请暂停后重新清理"
                        return@AppButton
                    }
                    scope.launch {
                        clearing = true
                        try {
                            withContext(Dispatchers.IO) {
                                MusicResourceCache.clear(context, buildSet {
                                    if (deleteAudio) add("audio")
                                    if (deleteArtwork) add("artworks")
                                    if (deleteLyrics) add("lyrics")
                                    if (deleteUi) add("ui")
                                })
                            }
                            message = "缓存已清理。首次重开歌曲或封面时可能需要重新下载。"
                            refresh++
                        } catch (error: Exception) { message = "清理失败：${error.message.orEmpty().take(100)}" }
                        finally { clearing = false }
                    }
                }) { Text("仍要清理") }
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = { confirm = false }) {
                    Text("保留缓存")
                }
            }
        }
    }
}
