package com.apple.android.music

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException

/** Only the currently playing, visible card subscribes to the shared player clock. */
@Composable
internal fun BrushLyrics(player: AudioPlayer, user: UserData, song: MusicTrack,
                         animation: LyricAnimation, ink: Color, modifier: Modifier = Modifier.fillMaxSize(),
                         safeBoundsInRoot: Rect? = null, stageBoundsInRoot: Rect? = null, pageArtwork: android.graphics.Bitmap? = null,
                         previewOpen: (() -> Unit)? = null, previewContextInk: Color = ink,
                         previewThreeLines: Boolean = user.settings.immersiveThreeLines) {
    val context = LocalContext.current
    val origin = player.queueOriginTrack?.takeIf { it.sameSong(song) }
    val resolved = player.track?.takeIf { it.sameSong(song) || origin != null } ?: song
    var lines by remember(resolved.platform, resolved.id) { mutableStateOf<List<LyricLine>>(emptyList()) }
    var note by remember(resolved.platform, resolved.id) { mutableStateOf("正在获取歌词…") }
    var retry by remember(resolved.platform, resolved.id) { mutableIntStateOf(0) }
    val preferences = user.settings.playerLyrics
    LaunchedEffect(resolved.platform, resolved.id, retry, user.settings.lyricSource, preferences.publicMetadata, user.libraryLyricSource(resolved)) {
        lines = emptyList()
        note = "正在获取歌词…"
        try {
            lines = LyricRepository.get(context.applicationContext, resolved)
            note = if (lines.isEmpty()) "暂无可用歌词" else ""
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { note = "歌词加载失败，点击重试" }
    }
    // Never attach an unrelated queue identity to an off-screen card.
    val offset = user.lyricOffset(resolved, origin)
    val (displayLines, displayNote) = remember(resolved, player.duration, player.buffering, lines, note, offset) {
        val (raw, message) = previewLyrics(resolved, player.duration.toLong(), player.buffering, lines, note)
        shiftedLyrics(raw, offset) to message
    }
    CompositionLocalProvider(LocalLyricInk provides ink) {
        if (previewOpen != null) {
            ImmersiveLyricPreview(player, displayLines, displayNote, user.settings.lyricTranslation,
                user.settings.lyricRomanization, previewThreeLines, previewContextInk, { retry++ }, previewOpen, modifier)
        } else {
            val bitmap = if (safeBoundsInRoot != null) pageArtwork else rememberArtworkBitmap(song.cover, song)
            PlayerFullLyrics(player, displayLines, user.settings.lyricTranslation,
            user.settings.lyricRomanization, displayNote, { retry++ }, player::seekTo,
            preferences.selectAnimation(animation).copy(coverBackground = safeBoundsInRoot != null),
            song, bitmap, remember(bitmap) { sampledColor(bitmap) }, browseEnabled = false,
                modifier = modifier, safeBoundsInRoot = safeBoundsInRoot, stageBoundsInRoot = stageBoundsInRoot)
        }
    }
}
