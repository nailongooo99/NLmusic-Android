package com.apple.android.music

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop

/** Reuse the exact download path and eligibility checks used by the song list. */
@Composable
internal fun PlayerDownloadAction(song: MusicTrack, user: UserData,
    backdrop: Backdrop = emptyBackdrop(), size: Dp = 44.dp) {
    val context = LocalContext.current.applicationContext
    val downloading = SongDownloads.task(song)?.active == true
    val enabled = SongDownloads.canDownload(song) && !downloading
    AppIconButton(onClick = { SongDownloads.start(context, song, user.downloadSettings) },
        enabled = enabled, size = size, backdrop = backdrop, sampleBackdrop = false) {
        AppIcon(if (downloading) "arrow.down.circle.fill" else "arrow.down.circle",
            if (downloading) "下载中" else "下载歌曲",
            tint = (LocalBrushControlColors.current?.content ?: Color.White.copy(alpha = .9f))
                .let { if (enabled) it else it.copy(alpha = .45f) }, size = 22.dp)
    }
}
