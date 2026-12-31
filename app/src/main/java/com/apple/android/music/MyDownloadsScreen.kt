package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** View and manage committed, currently readable local audio copies. */
@Composable
internal fun MyDownloadsScreen(user: UserData, player: AudioPlayer, state: LazyListState,
    padding: PaddingValues, collapse: () -> Float, onSong: (MusicTrack) -> Unit, listenSave: Boolean = false, pageActive: Boolean = true) {
    val context = LocalContext.current.applicationContext
    var refresh by remember { mutableIntStateOf(0) }
    val sortKey = if (listenSave) "mine:listenSave" else "mine:downloads"
    var sort by remember(sortKey) { mutableStateOf(user.playlistSort(sortKey)) }
    val revision = if (listenSave) ListenSave.revision.intValue else DownloadedAudioIndex.revision
    val scope = rememberCoroutineScope()
    // Include the URI: if another quality becomes visible, it must never inherit selection.
    fun copyKey(song: MusicTrack) = DownloadBatchPolicy.CopyKey(song.libraryKey, song.playableUri)
    var batchMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<DownloadBatchPolicy.CopyKey>>(emptySet()) }
    var deleting by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var cleanupOpen by remember { mutableStateOf(false) }
    var cleanupMonths by remember { mutableIntStateOf(3) }
    var cleanupConfirmMonths by remember { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf("") }
    val playCounts by produceState<Map<String, Int>>(emptyMap(), sort, revision, user.statistics.playCountRevision) {
        value = if (sort == PlaylistSort.PLAYS) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { user.statistics.records().groupBy { it.key }.mapValues { (_, rows) -> rows.sumOf { it.plays } } }.getOrDefault(emptyMap())
        } else emptyMap()
    }
    val addedTimes by produceState<Map<String, Long>>(emptyMap(), revision, listenSave) {
        value = if (listenSave) emptyMap() else DownloadedAudioIndex.completedTimes(context)
    }
    val tracks by produceState<List<MusicTrack>?>(null, refresh, revision, listenSave) {
        value = null
        value = if (listenSave) ListenSave.all(context) else DownloadedAudioIndex.all(context, user.recent.toList() + user.favorites.toList())
    }
    val current = remember(tracks, sort, playCounts, addedTimes) {
        tracks?.let { sortPlaylist(it, sort, playCounts, addedTimes) }
    }
    val available = remember(current) { current.orEmpty().mapTo(mutableSetOf(), ::copyKey) }
    val selectedVisible = DownloadBatchPolicy.retain(selected, available)
    LaunchedEffect(tracks) {
        if (tracks != null) selected = DownloadBatchPolicy.retain(selected, available)
    }
    NLBackHandler(enabled = pageActive && !listenSave && batchMode && deleting.isEmpty()) {
        if (!busy) { batchMode = false; selected = emptySet() }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(7.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(if (listenSave) "边听边存" else "我的下载", collapse) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(onClick = { refresh++ }, modifier = Modifier.weight(1f), enabled = !busy) { Text(androidx.compose.ui.res.stringResource(R.string.localized_27f3be58e9ff)) }
                if (listenSave) AppButton(modifier = Modifier.weight(1f), enabled = !busy,
                    onClick = { cleanupOpen = true }) { Text(androidx.compose.ui.res.stringResource(R.string.cleanup_button)) }
                if (!listenSave) AppButton(modifier = Modifier.weight(1f), enabled = !busy && (batchMode || available.isNotEmpty()),
                    onClick = { batchMode = !batchMode; selected = emptySet(); message = "" }) {
                    Text(if (batchMode) "退出批量操作" else "批量操作")
                }
            }
        }
        if (!listenSave && batchMode) item {
            AppGroupedList {
                AppListRow("已选 ${selectedVisible.size} / ${available.size} 首", showTopSeparator = false)
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(modifier = Modifier.weight(1f), enabled = !busy && available.isNotEmpty(),
                        onClick = { selected = DownloadBatchPolicy.toggleAll(selectedVisible, available) }) {
                        Text(if (available.isNotEmpty() && selectedVisible == available) "取消全选" else "全选")
                    }
                    AppButton(modifier = Modifier.weight(1f), enabled = !busy && selectedVisible.isNotEmpty(), destructive = true,
                        onClick = { deleting = current.orEmpty().filter { copyKey(it) in selectedVisible } }) {
                        Text(androidx.compose.ui.res.stringResource(R.string.localized_469f67cf665e))
                    }
                }
            }
        }
        item { PlaylistSortChoiceRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_4abdef1f2424), sort.label, PlaylistSort.entries.map { it.label }) { label ->
            sort = PlaylistSort.entries.first { it.label == label }
            user.savePlaylistSort(sortKey, sort)
        } }
        if (listenSave) {
            val tasks = ListenSave.taskStates.values.toList()
            val pending = tasks.count { it.state == ListenSave.State.WAITING }
            val running = tasks.count { it.state == ListenSave.State.RUNNING }
            val failed = tasks.count { it.state == ListenSave.State.ERROR }
            item { InfoNote("等待 $pending · 执行中 $running · 失败 $failed；缺失封面/歌词将在下次播放时补全") }
            tasks.filter { it.state in setOf(ListenSave.State.RUNNING, ListenSave.State.ERROR, ListenSave.State.CANCELLED) }
                .sortedByDescending { it.queuedAt }.take(8).forEach { task ->
                    item(key = "listen-task:${task.track.libraryKey}") {
                        AppListRow(task.track.title, subtitle = task.note,
                            detail = when(task.state) {
                                ListenSave.State.RUNNING -> "保存中"
                                ListenSave.State.ERROR -> "失败"
                                else -> "已取消"
                            }, showTopSeparator = false)
                    }
                }
        }
        if (message.isNotBlank()) item { InfoNote(message) }
        if (current == null) item { LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_downloads)) }
        else if (current.isEmpty()) item { InfoNote(if (listenSave) "暂无自动保存的歌曲" else "暂无可读取的已下载音乐，请检查下载目录权限。") }
        else {
            item { SectionHeader(androidx.compose.ui.res.stringResource(R.string.ui_audit_03a898f30b19), "${current.size} 首") }
            items(current.distinctBy(::copyKey), key = { "copy:${it.libraryKey}:${it.playableUri}" }) { song ->
                if (batchMode && !listenSave) {
                    val key = copyKey(song)
                    val checked = key in selectedVisible
                    val toggle = { if (!busy) selected = if (checked) selected - key else selected + key }
                    AppListRow(song.title, subtitle = song.artist, modifier = Modifier.semantics {
                        stateDescription = if (checked) "已选择" else "未选择"
                    }, showTopSeparator = false, showDisclosure = false, enabled = !busy,
                        leading = { Artwork(song.cover, song.platform, song.title, Modifier.size(42.dp), track = song) },
                        trailing = { SelectionIndicator(checked) }, onClick = toggle)
                } else SongRow(song, user, { picked -> player.setQueue(current); onSong(picked) },
                    favorite = listenSave, allowDownload = false,
                    onRemove = if (listenSave) null else ({ deleting = listOf(song) }),
                    sortDetail = playlistSortDetail(song, sort, PlaylistSort.DEFAULT, playCounts, addedTimes))
            }
        }
    }
    if (cleanupOpen && listenSave) {
        AppAlertDialog(onDismissRequest = { if (!busy) cleanupOpen = false }, title = androidx.compose.ui.res.stringResource(R.string.cleanup_title),
            message = androidx.compose.ui.res.stringResource(R.string.cleanup_description)) {
            AppWrappingChoices(listOf(1, 3, 6, 12).map { it.toString() to context.getString(R.string.cleanup_months, it) },
                cleanupMonths.toString(), onSelected = { cleanupMonths = it.toInt() }, enabled = !busy)
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                cleanupConfirmMonths = cleanupMonths
                cleanupOpen = false
            }) { Text(androidx.compose.ui.res.stringResource(R.string.cleanup_continue)) }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { cleanupOpen = false }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
    cleanupConfirmMonths?.takeIf { listenSave }?.let { confirmedMonths ->
        AppAlertDialog(onDismissRequest = { if (!busy) cleanupConfirmMonths = null },
            title = androidx.compose.ui.res.stringResource(R.string.cleanup_confirm_title),
            message = androidx.compose.ui.res.stringResource(R.string.cleanup_confirm_message, confirmedMonths)) {
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, destructive = true, onClick = {
                busy = true
                scope.launch {
                    try {
                        val result = ListenSave.clearOlderThan(context, confirmedMonths)
                        message = context.getString(R.string.cleanup_result, result.removed, result.skipped, result.failed, result.bytes / 1024 / 1024)
                    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (_: Exception) { message = context.getString(R.string.cleanup_failed) }
                    finally { refresh++; busy = false; cleanupConfirmMonths = null }
                }
            }) { Text(androidx.compose.ui.res.stringResource(if (busy) R.string.cleanup_working else R.string.cleanup_confirm_action)) }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { cleanupConfirmMonths = null; cleanupOpen = true }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
    if (deleting.isNotEmpty()) {
        val targets = deleting
        AppAlertDialog(onDismissRequest = { if (!busy) deleting = emptyList() }, title = if (batchMode) "批量删除下载" else "删除下载",
            message = (if (targets.size == 1) "删除「${targets.first().title}」当前显示的本地音频副本？"
                else "删除选中的 ${targets.size} 首歌曲当前显示的本地音频副本？") +
                "不会删除收藏、试听记录或歌单中的歌曲。其他音质副本将保留，正在播放的本地副本将跳过。") {
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, destructive = true, onClick = {
                busy = true
                scope.launch {
                    try {
                        val result = DownloadedAudioIndex.deleteBatch(context, targets) { song ->
                            DownloadBatchPolicy.inUse(song.playableUri, player.track?.playableUri)
                        }
                        selected = selected - result.removed.map(::copyKey).toSet()
                        message = "删除成功 ${result.removed.size} 首 · 跳过正在播放 ${result.skipped} 首 · 失败 ${result.failed} 首" +
                            if (result.failed > 0) "（请检查文件访问权限）" else ""
                        if (batchMode && selected.isEmpty()) batchMode = false
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        message = "删除未全部完成，请刷新列表后重试。"
                    } finally {
                        refresh++
                        busy = false
                        deleting = emptyList()
                    }
                }
            }) { Text(if (busy) "正在删除…" else "确认删除") }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { deleting = emptyList() }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
        }
    }
}
