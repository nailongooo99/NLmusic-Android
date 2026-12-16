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
    AppAlertDialog(onDismissRequest = onClose, title = song.title, message = song.artist) {
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onClose(); onPlay() }) { Text("立即播放") }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onClose(); player.queueSearchNext(song) }) { Text("下一首播放") }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { onClose(); player.extendQueue(listOf(song)) }) { Text("加入播放队列") }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { user.addFavorite(song); onClose() }) {
                Text(if (user.isFavorite(song)) "取消收藏" else "收藏歌曲")
            }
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
