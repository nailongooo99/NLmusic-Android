package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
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
internal fun ListeningStatisticsScreen(user: UserData, state: LazyListState,
                             padding: PaddingValues, collapse: () -> Float, refresh: Int,
                             remoteLibrary: NeteaseAccountLibrary = NeteaseAccountLibrary()) {
    var snapshot by remember { mutableStateOf<ListeningSnapshot?>(null) }
    var mergedSongs by remember { mutableStateOf<List<UnifiedListening.Song>>(emptyList()) }
    var remoteHistoryExpanded by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(13) }
    var wallCovers by remember(refresh) { mutableStateOf<List<android.graphics.Bitmap>>(emptyList()) }
    var loadingCovers by remember(refresh) { mutableStateOf(true) }
    var wallCandidates by remember(refresh) { mutableStateOf<List<MusicTrack>?>(null) }
    var wallLoaded by remember(refresh) { mutableStateOf(false) }
    val wallVisible by remember(state) { derivedStateOf {
        state.layoutInfo.visibleItemsInfo.any { it.key == "wall-heading" || it.key == "wall-content" }
    } }
    var exportInProgress by remember { mutableStateOf(false) }
    var exportMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var statsNote by remember { mutableStateOf("") }
    LaunchedEffect(user, refresh, remoteLibrary.history, remoteLibrary.ranks, MusicRuntime.isForeground) {
        if (!MusicRuntime.isForeground) return@LaunchedEffect
        while (true) {
            try {
                val known = user.recent.toList() + user.favorites.toList() + remoteLibrary.history.map { it.track }
                val report = withContext(Dispatchers.IO) {
                    val records = user.statistics.records()
                    user.statistics.snapshot(records) to UnifiedListening.merge(records, remoteLibrary, known)
                }
                snapshot = report.first
                mergedSongs = report.second
                val candidates = mergedSongs.take(30).map { it.track }
                if (wallCandidates?.map { it.libraryKey to it.cover } != candidates.map { it.libraryKey to it.cover }) {
                    wallLoaded = false; loadingCovers = true; wallCandidates = candidates
                }
                statsNote = ""
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { statsNote = "统计暂未更新，保留上次成功读取的记录" }
            delay(5_000)
        }
    }
    LaunchedEffect(refresh, wallCandidates, wallVisible) {
        val candidates = wallCandidates ?: return@LaunchedEffect
        if (wallLoaded || !wallVisible) return@LaunchedEffect
        wallCovers = loadListeningWallCovers(candidates)
        loadingCovers = false
        wallLoaded = true
    }
    val stats = snapshot
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.listening_stats), collapse) }
        if (statsNote.isNotBlank()) item { InfoNote(statsNote) }
        item {
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_8634eeda617e), style = AppTypography.subheadline,
                color = LocalGlassColors.current.secondaryContent)
        }
        item(key = "unified-history-summary") {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_2b82ecf3b574), subtitle = "${mergedSongs.size} 首去重歌曲 · ${mergedSongs.sumOf { it.cloudRecords }} 条已同步云端记录",
                    detail = if (remoteHistoryExpanded) "收起" else "展开",
                    showTopSeparator = false, onClick = { remoteHistoryExpanded = !remoteHistoryExpanded })
                if (remoteLibrary.status.isNotBlank()) AccountSyncNote(remoteLibrary.status)
                InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_c3527ce3fe94))
            }
        }
        if (remoteHistoryExpanded) items(mergedSongs.take(150), key = { "unified:${it.identity}" }) { entry ->
            val counts = buildList {
                if (entry.localPlays > 0L) add("本机 ${entry.localPlays} 次")
                if (entry.cloudRecords > 0) add("云端 ${entry.cloudRecords} 条")
                entry.providerCounts.forEach { (platform, count) -> add("${platform.title}排行 $count 次") }
            }.joinToString(" · ")
            AppListRow(entry.track.title,
                subtitle = "${entry.track.artist} · ${entry.platforms.joinToString(" / ") { it.title }}",
                detail = counts, showTopSeparator = false,
                leading = { Artwork(entry.track.cover, entry.track.platform, entry.track.title,
                    Modifier.size(40.dp), track = entry.track) })
        }
        if (stats == null) {
            item { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_f83c559d319a), style = AppTypography.subheadline) }
        } else {
            item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.ui_audit_36f243220efd)) }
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
            item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_72d14937a939)) }
            item {
                AppGroupedList {
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_b75bb3ba6fb9), detail = "${stats.uniqueSongs} 首", showTopSeparator = false)
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_1ff8a4d967d6), detail = "${stats.plays} 次")
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_134406236653), detail = "${stats.streak} 天")
                }
            }
            item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.ui_audit_a998603a0631)) }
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
            item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.ui_audit_6c8a8cba250b)) }
            item {
                AppGroupedList {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_6ff25c7138f5), style = AppTypography.caption1,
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
                            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_62f99c9a0c50), style = AppTypography.caption2)
                            (1..4).forEach { n ->
                                Box(Modifier.padding(start = 4.dp).size(10.dp)
                                    .clip(RoundedCornerShape(2.dp)).background(green.copy(alpha = n / 4f)))
                            }
                            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_1940119f0571), style = AppTypography.caption2, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
            item(key = "wall-heading") { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_dec62fe9ef9b)) }
            item(key = "wall-content") {
                ListeningRecordWall(wallCovers, mergedSongs.size, exportInProgress, loadingCovers,
                    onExport = { kind, layout ->
                        if (!exportInProgress && wallCovers.isNotEmpty()) {
                            exportInProgress = true
                            exportMessage = "正在生成${if (kind == ListeningWallKind.POSTER) "海报" else "壁纸"}…"
                            val exportCovers = wallCovers
                            scope.launch {
                                try {
                                    val result = ListeningWallExporter.save(context.applicationContext,
                                        exportCovers, kind, mergedSongs.size, layout)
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
            item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.ui_audit_e7bee55b4335)) }
            item {
                AppGroupedList {
                    if (mergedSongs.isEmpty()) AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_1e8ab7915a86), showTopSeparator = false)
                    mergedSongs.take(10).forEachIndexed { idx, song ->
                        AppListRow("${idx + 1}. ${song.track.title}", subtitle = song.track.artist,
                            detail = "本机 ${song.localPlays} 次 · 云端 ${song.cloudRecords} 条",
                            showTopSeparator = idx != 0)
                    }
                }
            }
            item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.ui_audit_80056f05f300)) }
            item {
                AppGroupedList {
                    if (stats.artists.isEmpty()) AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_no_history), showTopSeparator = false)
                    stats.artists.forEachIndexed { idx, singer ->
                        AppListRow("${idx + 1}. ${singer.label}", detail = formatDuration(singer.millis),
                            showTopSeparator = idx != 0)
                    }
                }
            }
            item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_baac81339c7c)) }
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
                Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_d9cf8a253348),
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
    var entries by remember { mutableStateOf<List<MusicResourceCache.Entry>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<MusicResourceCache.Entry>>(emptySet()) }
    var filter by remember { mutableStateOf("audio") }
    var listing by remember { mutableStateOf(false) }
    val categories = mapOf("audio" to "音频片段", "artworks" to "封面",
        "lyrics" to "歌词", "catalog" to "歌单详情", "ui" to "UI 素材", "listenSave" to "边听边存")
    var clearing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(refresh, ListenSave.revision.intValue) {
        listing = true
        try {
            val snapshot = withContext(Dispatchers.IO) {
                MusicResourceCache.storage(context) to (MusicResourceCache.entries(context) + ListenSave.entries(context))
            }
            stats = snapshot.first
            entries = snapshot.second
            // Preserve selected identities only if they still exist; never add selections automatically.
            val ids = selected.map { it.category to it.id }.toSet()
            selected = entries.filter { (it.category to it.id) in ids }.toSet()
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (error: Exception) { message = "缓存统计失败：${error.message.orEmpty().take(100)}" }
        finally { listing = false }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(15.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_932af9034f8f), collapse) }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_8dea8872e1f7)) }
        item {
            AppGroupedList {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    if (stats == null) Text(androidx.compose.ui.res.stringResource(R.string.ui_loading_storage), style = AppTypography.subheadline)
                    else {
                        val total = stats!!.deviceTotal.coerceAtLeast(1L)
                        val appFrac = (stats!!.appUsed.toFloat() / total).coerceIn(0f, 1f)
                        val otherFrac = ((stats!!.deviceUsed - stats!!.appUsed).coerceAtLeast(0L).toFloat() / total)
                            .coerceIn(0f, 1f - appFrac)
                        Text("NLmusic占用 ${formatBytes(stats!!.appUsed)}",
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
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_786910188ba9)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_d93593bfd80c), detail = formatBytes(stats?.resources ?: 0L),
                    showTopSeparator = false)
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_4e0493f29b5c), detail = formatBytes(stats?.resourceCategories?.get("audio") ?: 0L))
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_f2c991f6ad8a), detail = formatBytes(stats?.resourceCategories?.get("artworks") ?: 0L))
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_006d30a619e8), detail = formatBytes(stats?.resourceCategories?.get("lyrics") ?: 0L))
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_da705ec70dd8), detail = formatBytes(stats?.resourceCategories?.get("catalog") ?: 0L))
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_0b079e2a937b), detail = formatBytes(stats?.resourceCategories?.get("ui") ?: 0L))
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_aa673a81e6ab), detail = "20 GB")
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_d6593f3c54da), detail = formatBytes(entries.filter { it.category == "listenSave" }.sumOf { it.bytes }),
                    subtitle = "音频、封面及歌词 · 独立容量上限")
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_c0bb785f323e), onClick = { refresh++ },
                    leading = { AppIcon(SfSymbol.ArrowClockwise, null) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_c3204944de85), subtitle = "已选 ${selected.size} 项 · ${formatBytes(selected.sumOf { it.bytes })}",
                    onClick = {
                        if (selected.isEmpty()) message = "请在下方选择需要清理的缓存"
                        else if (selected.any { it.category in setOf("audio", "listenSave") } &&
                            (MusicRuntime.player(context).playing || MusicRuntime.player(context).buffering))
                            message = "请先暂停音乐，等待音频缓冲停止后再清理"
                        else if (!clearing && !listing) confirm = true
                    }, leading = { AppIcon("trash", null) })
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_18824aca3db9)) }
        item {
            AppGroupedList {
                categories.forEach { (key, label) ->
                    AppListRow(label, detail = "${entries.count { it.category == key }} 项",
                        showTopSeparator = key != categories.keys.first(),
                        onClick = { filter = key })
                }
            }
        }
        val visible = entries.filter { it.category == filter }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(modifier = Modifier.weight(1f), enabled = visible.isNotEmpty() && !clearing && !listing,
                    onClick = { selected = selected + visible }) { Text("全选${categories[filter]}") }
                AppButton(modifier = Modifier.weight(1f), enabled = selected.isNotEmpty() && !clearing,
                    onClick = { selected = emptySet() }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_6dd5d86fd3b1)) }
            }
        }
        item {
            Text(if (listing) "正在读取缓存明细…" else "${categories[filter]} · ${visible.size} 项 · 已选 ${selected.size} 项",
                style = AppTypography.subheadline)
        }
        items(visible, key = { "${it.category}:${it.id}" }) { entry ->
            AppGroupedList {
                AppSwitchPreference(title = { Text(entry.label) },
                    description = listOf(formatBytes(entry.bytes), entry.detail).filter { it.isNotBlank() }.joinToString(" · "),
                    checked = entry in selected,
                    showTopSeparator = false, onCheckedChange = { checked ->
                        if (!clearing && !listing)
                            selected = if (checked) selected + entry else selected - entry
                    })
            }
        }
        item {
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_999f23c64bc4),
                style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
        }
        if (clearing || message.isNotEmpty()) item {
            Text(if (clearing) "正在清理缓存…" else message, style = AppTypography.subheadline)
        }
        item {
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = selected.isNotEmpty() && !clearing && !listing,
                onClick = {
                    if (selected.any { it.category in setOf("audio", "listenSave") } &&
                        (MusicRuntime.player(context).playing || MusicRuntime.player(context).buffering))
                        message = "请先暂停音乐，等待音频缓冲停止后再清理"
                    else confirm = true
                }) { Text("清理所选 ${selected.size} 项") }
        }
    }
    if (confirm) {
        AppAlertDialog(onDismissRequest = { confirm = false }, title = "确认清理所选资源",
            message = "将清理 ${selected.size} 项（${formatBytes(selected.sumOf { it.bytes })}），其中边听边存将删除所选歌曲及其附属文件；未选中的资源及其他用户数据不会被删除。") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = selected.isNotEmpty(), onClick = {
                    confirm = false
                    val targets = selected.toSet()
                    if (targets.any { it.category in setOf("audio", "listenSave") } &&
                        (MusicRuntime.player(context).playing || MusicRuntime.player(context).buffering)) {
                        message = "播放或缓冲已恢复，请暂停后重新清理"
                        return@AppButton
                    }
                    scope.launch {
                        clearing = true
                        try {
                            withContext(Dispatchers.IO) {
                                ListenSave.clearEntries(context, targets.filter { it.category == "listenSave" }.map { it.id }.toSet(), allowProtected = true)
                                MusicResourceCache.clearEntries(context, targets.filterNot { it.category == "listenSave" }.toSet())
                            }
                            selected = emptySet()
                            message = "已清理所选缓存。未选中的磁盘资源已保留。"
                            refresh++
                        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (error: Exception) {
                            message = "清理未全部完成：${error.message.orEmpty().take(100)}"
                            refresh++
                        } finally { clearing = false }
                    }
                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_7ba2d6728fe2)) }
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = { confirm = false }) {
                    Text(androidx.compose.ui.res.stringResource(R.string.localized_55606421ad4a))
                }
            }
        }
    }
}
