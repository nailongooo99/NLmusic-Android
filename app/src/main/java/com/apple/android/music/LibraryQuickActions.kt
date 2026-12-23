package com.apple.android.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import android.view.HapticFeedbackConstants
import kotlinx.coroutines.launch

@Composable
internal fun rememberLibraryLongPress(): () -> Unit {
    val view = LocalView.current
    val enabled = rememberUpdatedState(LocalTapHaptics.current)
    return { if (enabled.value) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
}

@Composable
internal fun SongQuickActions(song: MusicTrack, user: UserData, onPlay: () -> Unit,
    allowDownload: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val player = MusicRuntime.player(context)
    var choosingPlaylist by remember { mutableStateOf(false) }
    var creatingPlaylist by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    if (choosingPlaylist) {
        AppAlertDialog(onDismissRequest = { if (!busy) choosingPlaylist = false }, title = "添加到歌单",
            message = song.title) {
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                user.localPlaylists.toList().forEach { playlist ->
                    AppListRow(playlist.name, subtitle = "本地歌单", enabled = !busy,
                        showTopSeparator = false, onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    val added = user.appendToLocalPlaylist(playlist, song)
                                    status = if (added) "已添加到「${playlist.name}」" else "该歌单已包含此歌曲"
                                } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                                catch (_: Exception) { status = "添加失败，请检查歌单状态" }
                                finally { busy = false }
                            }
                        })
                }
                if (creatingPlaylist) {
                    AppTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), placeholder = "新歌单名称")
                    AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && name.isNotBlank(), onClick = {
                        busy = true
                        scope.launch {
                            try { user.createLocalPlaylist(name, listOf(song.copy(playableUri = song.playableUri.takeIf { it.startsWith("content://") }.orEmpty())), song.platform); status = "已创建歌单并添加歌曲"; creatingPlaylist = false }
                            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                            catch (_: Exception) { status = "创建失败，请重试" }
                            finally { busy = false }
                        }
                    }) { Text("创建并添加") }
                } else AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { creatingPlaylist = true }) { Text("新建本地歌单") }
                if (status.isNotBlank()) InfoNote(status)
                AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = onClose) { Text("完成") }
            }
        }
        return
    }
    AppAlertDialog(onDismissRequest = onClose, title = song.title, message = song.artist) {
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onClose(); onPlay() }) { Text("立即播放") }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onClose(); player.queueSearchNext(song) }) { Text("下一首播放") }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onClose(); player.extendQueue(listOf(song)) }) { Text("加入播放队列") }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { user.addFavorite(song); onClose() }) {
                Text(if (user.isFavorite(song)) "取消收藏" else "收藏歌曲")
            }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { choosingPlaylist = true }) { Text("添加到歌单") }
            if (allowDownload && SongDownloads.canDownload(song))
                AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onClose(); DownloadConfirmations.song(song, user.downloadSettings) }) { Text("下载歌曲") }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text("取消") }
        }
    }
}

@Composable
internal fun CollectionQuickActions(collection: MusicCollection, onOpen: () -> Unit,
    saved: Boolean, onSave: (() -> Unit)?, onClose: () -> Unit) {
    AppAlertDialog(onDismissRequest = onClose, title = collection.name,
        message = collection.subtitle.ifBlank { collection.platform.title }) {
        AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onClose(); onOpen() }) { Text("打开歌单") }
        if (onSave != null) AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onClose(); onSave() }) {
            Text(if (saved) "取消收藏歌单" else "收藏歌单")
        }
        AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text("取消") }
    }
}

/** Retains each row's tap behavior while adding a long-press menu. */
@Composable
internal fun CollectionQuickRow(collection: MusicCollection, onOpen: () -> Unit,
    modifier: Modifier = Modifier, saved: Boolean = false, onSave: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null) {
    var menu by remember(collection.platform, collection.id, collection.kind) { mutableStateOf(false) }
    val feedback = rememberTapFeedback()
    val longPress = rememberLibraryLongPress()
    AppListRow(collection.name, subtitle = collection.subtitle.ifBlank { collection.platform.title },
        modifier = modifier.combinedClickable(onClick = { feedback(); onOpen() },
            onLongClick = { longPress(); menu = true }, onLongClickLabel = "歌单快捷操作"),
        showTopSeparator = false,
        leading = { Artwork(collection.cover, collection.platform, collection.name, Modifier.size(48.dp)) },
        trailing = trailing)
    if (menu) CollectionQuickActions(collection, onOpen, saved, onSave) { menu = false }
}
