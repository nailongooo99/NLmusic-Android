package com.apple.android.music

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** All player surfaces share the existing download eligibility and confirmation host. */
@Composable
internal fun PlayerDownloadAction(song: MusicTrack, user: UserData,
    tint: Color = Color.White, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val downloading = SongDownloads.task(song)?.active == true
    val enabled = SongDownloads.canDownload(song) && !downloading
    ImmersiveAction("arrow.down.circle", if (downloading) "下载中" else "下载歌曲",
        tint, size, modifier, enabled = enabled,
        onClick = { DownloadConfirmations.song(song, user.downloadSettings) })
}
