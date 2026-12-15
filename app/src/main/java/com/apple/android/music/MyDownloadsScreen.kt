package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Read-only view of committed, currently readable local audio copies. */
@Composable
internal fun MyDownloadsScreen(user: UserData, player: AudioPlayer, state: LazyListState,
    padding: PaddingValues, collapse: () -> Float, onSong: (MusicTrack) -> Unit, listenSave: Boolean = false) {
    val context = LocalContext.current.applicationContext
    var refresh by remember { mutableIntStateOf(0) }
    val sortKey = if (listenSave) "mine:listenSave" else "mine:downloads"
    var sort by remember(sortKey) { mutableStateOf(user.playlistSort(sortKey)) }
    val revision = if (listenSave) ListenSave.revision.intValue else 0
    val tracks by produceState<List<MusicTrack>?>(null, refresh, revision, listenSave) {
        value = null
        value = if (listenSave) ListenSave.all(context) else DownloadedAudioIndex.all(context, user.recent.toList() + user.favorites.toList())
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item { LargeTitle(if (listenSave) "边听边存" else "我的下载", collapse) }
        item { AppButton(onClick = { refresh++ }, modifier = Modifier.fillMaxWidth()) { Text("刷新下载列表") } }
        item { GlasmioCascadeChoiceRow("歌曲排序", sort.label, PlaylistSort.entries.map { it.label }) { label ->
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
        val current = tracks?.let { sortPlaylist(it, sort) }
        if (current == null) item { LoadingNote("正在读取已下载音乐…") }
        else if (current.isEmpty()) item { InfoNote(if (listenSave) "暂无自动保存的歌曲" else "暂无可读取的已下载音乐，请检查下载目录权限。") }
        else {
            item { SectionHeader("已下载歌曲", "${current.size} 首") }
            items(current, key = { it.libraryKey }) { song ->
                SongRow(song, user, { selected -> player.setQueue(current); onSong(selected) })
            }
        }
    }
}
