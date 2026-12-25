#!/usr/bin/env python3
"""Check real source wiring; executable policy tests are run by the companion shell script.
Android compilation and device rendering are still separate requirements.
"""
from pathlib import Path
from ui_resource_source import resolve_static_ui
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(f): return resolve_static_ui((app / f).read_text(encoding="utf-8"))
full, model, settings, brush, brush_lyrics, main, download, speed = map(read,
    ["FullPlayer.kt","MusicModels.kt","Screens.kt","ArtistBrushScreens.kt","BrushLyrics.kt","MainActivity.kt",
     "PlayerDownloadAction.kt","PlayerSourceSpeedRow.kt"])
folder = "player/immersive/"
art, seek, screen, overlays, policy = map(read, [folder+f for f in [
    "ImmersivePlayerArtwork.kt","ImmersiveSeekBar.kt","ImmersivePlayerScreen.kt",
    "ImmersivePlayerOverlays.kt","ImmersiveInteractionPolicy.java"]])
keys = ("immersivePalette","immersiveMotion","immersiveSeekGlow","immersiveChorus","immersiveThreeLines","immersiveRemaining","immersiveHighContrast")
cover_code = screen.split('if (more) AppAlertDialog',1)[0]
more = screen.split('if (more) AppAlertDialog',1)[1].split('/** Equal-width',1)[0]
mine = settings.split('internal fun MineScreen(',1)[1].split('internal fun SettingsScreen(',1)[0]
# Restrict these assertions to the active vertical-mode playback effect,
# not similarly named code in the list or player controls.
brush_autoplay = brush.split('LaunchedEffect(pager, verticalMode, pageActive, foreground) {', 1)[1].split('val stageMode =', 1)[0]
checks = {
 "all adjustable immersive settings have defaults, read/write, and UI": all(
     f"val {k}: Boolean = true" in model and f'boolPreference("{k}", true)' in model
     and f'.putBoolean("{k}", next.{k})' in model and f'copy({k} = it)' in settings for k in keys),
 "cover always enabled, old stored preference ignored": 'val immersivePlayer:' not in model
     and '.remove("immersivePlayer")' in model and 'searchTitle = "沉浸式封面播放器"' not in settings,
 "no obsolete cover / seek / comment UI path": all(x not in full+screen+overlays+brush for x in
     ["PlayerHeader(", "PlayerPaneBody(", "PlayerSeekControls(", "PlayerControls(", "PlayerSourceSpeedRow(",
      "ImmersiveCommentsDialog(", "切换为经典播放器", "BrushImmersiveBackdrop(", "封面卡片"]),
 "all windows use same cover": 'if (!showLyrics)' in full and 'ImmersivePlayerScreen(' in full
     and 'ImmersiveInteractionPolicy.layout(' in screen and 'FoldColumn(' in screen and 'FoldRow(' in screen
     and 'Layout.SCROLLING_ART' in screen and 'MusicRuntime.startupCompatibilityFallback' in screen,
 "brush cover and full lyrics use same renderer and real track": 'ImmersiveCoverLayout(' in brush
     and 'ImmersiveSeekControls(' in brush and 'displaySong = song, active = showLyrics' in brush
     and 'PlayerFullLyrics(' in brush_lyrics and 'ImmersiveLyricPreview(' in brush_lyrics,
 "return to cover, pure lyrics, and back navigation": all(x in full for x in
     ['val returnToCover', 'showLyrics -> returnToCover()', '返回沉浸式封面', '恢复播放控件', 'portraitPure = false'])
     and '返回沉浸式封面' in brush and 'expandedBrushLyrics = false' in brush,
 "full window stage and tabletop clock preserved": 'UpstreamLyricStage(' in full and
     'safeBoundsInRoot = lyricRail' in full and 'TabletopClock(lyricInk)' in full and 'PlayerArtworkFlight(' in full,
 "artwork mask isolated, no stretch, bounded cache": all(x in art for x in
     ['CompositingStrategy.Offscreen','BlendMode.DstIn','ContentScale.Crop','size > 32','withContext(Dispatchers.Default)'])
     and 'rememberArtworkBitmap(song.cover, song, thumbnailPx =' in screen,
 "real direct speed and download, no duplicate more entries": 'ImmersiveAction("speedometer"' in cover_code
     and 'PlaybackSpeedDialog(player)' in cover_code and 'PlayerDownloadAction(favoriteSong, user, tint = topInk)' in cover_code
     and 'player.changePlaybackSpeed(speed)' in speed and 'DownloadConfirmations.song(song, user.downloadSettings)' in download
     and 'SongDownloads.canDownload(song)' in download and all(x not in more for x in
     ['PlaybackSpeedDialog(', 'PlayerDownloadAction(', 'Text("倍速', 'Text("下载', '经典播放器']),
 "removed player share and comments": 'Intent.ACTION_SEND' not in screen and '分享歌曲' not in screen
     and 'MusicDetailApi.comments(' not in overlays and '歌曲评论' not in screen,
 "transparent accessible controls and both icon languages": 'AppIcon(symbol, label' in screen
     and 'widthIn(min = 48.dp)' in screen and 'role = Role.Button' in screen and 'AppIconButton(' not in screen
     and 'ImmersiveAction(' in full and 'PlayerPlainAction(' not in full,
 "lyric chrome and seek adapt to background": 'lyricSurface.luminance()' in full and 'foreground = lyricInk' in full
     and 'controller?.isAppearanceLightStatusBars = lightStatus' in full and 'foreground.luminance()' in seek
     and 'stageOwnBackground' in full,
 "real lyric clock and safe current lines": 'val position = rememberLyricPosition(player, lines)' in full
     and 'lines.getOrNull(active)' in full and 'Modifier.timedLyricInk(line, position' in full,
 "guarded source-bound seek and vertical gesture handoff": all(x in seek for x in
     ['awaitEachGesture', 'if(change.isConsumed) break', 'finally { pending=null }', 'setProgress { seek(it) }',
      'player.seekTo(', 'nlmusicActualQuality', 'CurrentMusicServices.chorus',
      'ImmersiveInteractionPolicy.canCommitSeek', 'ImmersiveInteractionPolicy.Drag.VERTICAL',
      'player.canSeekCurrent()', 'player.queueOriginTrack?.libraryKey'])
     and 'Objects.equals(expectedOrigin, actualOrigin)' in policy and 'Objects.equals(expectedSource, actualSource)' in policy,
 "one import entry and native SAF choices": mine.count('item(key = "local-import")') == 1
     and 'item(key = "local-folder-import")' not in mine and 'Text("导入单曲")' in mine
     and 'Text("导入整个文件夹")' in mine and 'localImportBusy' in mine
     and 'ActivityResultContracts.OpenDocument()' in main and 'ActivityResultContracts.OpenDocumentTree()' in main
     and 'localImportBusy = libraryScanJob != null || duplicateReview != null || folderScanning' in main,
 "list browsing and explicit vertical brush / feed / navigation": all(x in brush for x in
     ['VerticalPager(', 'user.brushFeedMemory', 'onOpenArtist', 'onOpenAlbum',
      'onPlay = {', 'player.setQueue(latestTracks)', 'player.requestTrack(track)'])
     # Build65 observes the page, motion/layout readiness AND the track identity.
     # The identity is essential when an initially empty async feed fills while
     # the settled page index remains unchanged. Do not reinstate the old Pair.
     and all(x in brush_autoplay for x in [
         'snapshotFlow {', 'Triple(pager.settledPage,',
         'pager.isScrollInProgress || pager.layoutInfo.visiblePagesInfo.isEmpty()',
         'latestTracks.getOrNull(pager.settledPage)?.libraryKey',
         '.collect { (index, moving) ->',
         'if (!moving) latestTracks.getOrNull(index)?.let { track ->',
         'user.brushFeedMemory.select(feedKey, track)',
         'if (player.queueOriginTrack?.sameSong(track) != true)',
         'player.setQueue(latestTracks)', 'player.requestTrack(track)'])
     and 'if (verticalMode && pageActive && foreground) player.enterBrushOrder' in brush
     and 'if (!verticalMode || !pageActive || !foreground) return@LaunchedEffect' in brush
     and 'mutableStateOf(false)' in brush
     and all(x in screen for x in ['player.setMode(next)', 'player::toggle', 'player.skip(-1)', 'player.skip(1)', 'ImmersiveQueueDialog']),
 "no new player or clock": all(x not in art+seek+screen+overlays+brush for x in ['ExoPlayer(', 'MediaPlayer(', 'PlaybackUiClock(']),
 "package/min SDK/R8 retained": 'minSdk = 33' in (root/"app/build.gradle.kts").read_text()
     and 'com.apple.android.music' in (root/"app/build.gradle.kts").read_text()
     and 'android.enableR8.fullMode=true' in (root/"gradle.properties").read_text()
     and 'isMinifyEnabled = true' in (root/"app/build.gradle.kts").read_text()
     and 'isShrinkResources = true' in (root/"app/build.gradle.kts").read_text(),
}
for name, ok in checks.items(): print(("PASS " if ok else "FAIL ")+name)
assert all(checks.values()), "Immersive player integration regression"
print(f"PASS {len(checks)} source integration checks (not Android compilation)")
