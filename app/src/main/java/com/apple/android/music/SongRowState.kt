package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SongRowState(val current: Boolean, val playing: Boolean, val buffering: Boolean,
    val downloaded: Boolean, val downloading: Boolean, val progress: Int?)

@Composable
internal fun rememberSongRowState(song: MusicTrack, player: AudioPlayer): SongRowState {
    val context = LocalContext.current.applicationContext
    val revision by remember(song.libraryKey) { derivedStateOf { Triple(DownloadedAudioIndex.revisionFor(song.libraryKey), ListenSave.revisionFor(song.libraryKey), ListenSave.externalRevision()) } }
    val downloaded by produceState(false, song.libraryKey, song.playableUri, revision) {
        value = withContext(Dispatchers.IO) {
            val readable = if (song.playableUri.startsWith("content://")) runCatching {
                context.contentResolver.openFileDescriptor(android.net.Uri.parse(song.playableUri), "r")?.use { it.statSize != 0L } == true
            }.getOrDefault(false) else if (song.playableUri.startsWith("file://")) runCatching {
                java.io.File(android.net.Uri.parse(song.playableUri).path.orEmpty()).canRead()
            }.getOrDefault(false) else false
            readable || DownloadedAudioIndex.copies(context, song).isNotEmpty() || ListenSave.hasAudio(context, song)
        }
    }
    val playback by remember(player, song.libraryKey) { derivedStateOf {
        val resolving = MusicRuntime.isResolvingTrack(song)
        val selected = resolving || player.queueOriginTrack?.sameSong(song) == true
        Triple(selected, !resolving && selected && player.playing, resolving || (selected && player.buffering))
    } }
    val task by remember(song.libraryKey) { derivedStateOf {
        SongDownloads.task(song)?.takeIf { it.active }?.let { true to it.progress } ?: (false to null)
    } }
    return SongRowState(playback.first, playback.second, playback.third, downloaded, task.first, task.second)
}

@Composable
internal fun songStatusText(state: SongRowState): String? {
    val playback = when {
        state.buffering -> androidx.compose.ui.res.stringResource(R.string.ui_buffering_status)
        state.playing -> androidx.compose.ui.res.stringResource(R.string.ui_playing_status)
        state.current -> androidx.compose.ui.res.stringResource(R.string.ui_paused_status)
        else -> null
    }
    val download = when {
        state.downloading -> state.progress?.let { androidx.compose.ui.res.stringResource(R.string.ui_download_progress, it) } ?: androidx.compose.ui.res.stringResource(R.string.ui_downloading_status)
        state.downloaded -> androidx.compose.ui.res.stringResource(R.string.ui_local_playable)
        else -> null
    }
    return listOfNotNull(playback, download).joinToString(" · ").takeIf { it.isNotEmpty() }
}

@Composable
internal fun SongRowStatus(state: SongRowState, sortDetail: String? = null) {
    val colors = LocalGlassColors.current
    val status = listOfNotNull(songStatusText(state), sortDetail).joinToString(" · ")
    if (status.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (state.current) AppIcon(when { state.buffering -> "hourglass"; state.playing -> "waveform"; else -> "pause.fill" },
            if (state.buffering) androidx.compose.ui.res.stringResource(R.string.ui_buffering_status) else if (state.playing) androidx.compose.ui.res.stringResource(R.string.ui_playing_status) else androidx.compose.ui.res.stringResource(R.string.ui_paused_status), tint = colors.accent, size = 14.dp)
        Text(status, style = AppTypography.caption1, color = if (state.current) colors.accent else colors.secondaryContent,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
