package com.apple.android.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import io.github.neoruaa.glasmio.core.LocalGlassColors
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

internal data class SongActionNavigation(val artist: (MusicTrack) -> Unit, val album: (AlbumReference) -> Unit)
internal val LocalSongActionNavigation = compositionLocalOf<SongActionNavigation?> { null }
private data class QuickAction(val label: String, val icon: String, val action: () -> Unit)

@Composable
internal fun SongQuickActions(song: MusicTrack, user: UserData, onPlay: () -> Unit,
    allowDownload: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val player = MusicRuntime.player(context)
    val navigation = LocalSongActionNavigation.current
    var details by remember(song.libraryKey) { mutableStateOf("") }
    if (details.isNotBlank()) {
        SongExtraDialog(song, details, user, onPlay = onPlay, onClose = { details = "" })
        return
    }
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
    var hasMv by remember(song.libraryKey) { mutableStateOf(song.hasKugouMvHint) }
    LaunchedEffect(song.libraryKey) {
        if (!hasMv && song.kugouAudioId.isNotBlank()) {
            try {
                val mv = kotlinx.coroutines.runInterruptible(kotlinx.coroutines.Dispatchers.IO) {
                    KugouAccountAdapter.songExtras(song, "mv")
                }
                hasMv = songExtraRows(mv.opt("data")).any { row ->
                    listOf("video_id", "mv_id", "hash", "mvhash").any { row.optString(it).let { v -> v.isNotBlank() && v != "null" && v != "0" } }
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { /* no known MV */ }
        }
    }
    val actions = buildList {
        add(QuickAction(if (user.isFavorite(song)) "取消收藏" else "收藏", if (user.isFavorite(song)) "heart.fill" else "heart") { user.addFavorite(song) })
        add(QuickAction("下一曲播放", "forward.end.fill") { onClose(); player.queueSearchNext(song) })
        add(QuickAction("添加到歌单", "text.badge.plus") { choosingPlaylist = true })
        if (song.platform == Platform.KUGOU && hasMv) add(QuickAction("MV", "music.note.tv") { details = "MV" })
        if (!song.playableUri.startsWith("content://")) add(QuickAction("评论", "bubble.left") { details = "评论" })
        if (song.platform == Platform.KUGOU && song.kugouAudioId.isNotBlank()) {
            add(QuickAction("成绩单", "chart.bar.xaxis") { details = "成绩单" })
            add(QuickAction("曲谱", "music.note.list") { details = "曲谱" })
        }
        if (artistReferences(song).isNotEmpty()) add(QuickAction("查看歌手", "person.crop.circle") {
            if (navigation != null) { onClose(); navigation.artist(song) } else details = "查看歌手"
        })
        song.albumReference()?.let { album -> add(QuickAction("查看专辑", "opticaldisc") {
            if (navigation != null) { onClose(); navigation.album(album) } else details = "查看专辑"
        }) }
        if (allowDownload && SongDownloads.canDownload(song))
            add(QuickAction("下载歌曲", "arrow.down.circle") { onClose(); DownloadConfirmations.song(song, user.downloadSettings) })
        add(QuickAction("立即播放", "play.fill") { onClose(); onPlay() })
        add(QuickAction("加入队列", "music.note.square.stack.fill") { onClose(); player.extendQueue(listOf(song)) })
    }
    AppAlertDialog(onDismissRequest = onClose, title = "更多", fixedHeader = true) {
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val displayed = user.withLibraryCover(song)
                Artwork(displayed.cover, song.platform, song.title, Modifier.size(64.dp), track = displayed)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = AppTypography.headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = AppTypography.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val seconds = song.duration.coerceAtLeast(0L) / 1000
                    Text(song.platform.title + " · " + if (seconds > 0) "%d:%02d".format(seconds / 60, seconds % 60) else "时长未知",
                        style = AppTypography.caption1, color = LocalGlassColors.current.secondaryContent)
                }
            }
            AppGroupedList {
                actions.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { action ->
                            Column(Modifier.weight(1f).heightIn(min = 76.dp)
                                .clickable(onClick = action.action).padding(horizontal = 2.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                AppIcon(action.icon, null, tint = LocalGlassColors.current.content, size = 23.dp)
                                Spacer(Modifier.height(5.dp))
                                Text(action.label, style = AppTypography.caption2, maxLines = 2, textAlign = TextAlign.Center)
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text("关闭") }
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
