"""Source-level feature wiring; runtime behavior is covered by Android CI/manual acceptance."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
from ui_resource_source import resolve_static_ui
def read(name): return resolve_static_ui((app / name).read_text(encoding="utf-8"))
ui, model, player, bg, song, quick, downloads, index, back, account, settings, support, sort = map(read, [
    "Screens.kt", "MusicModels.kt", "AudioPlayer.kt", "PrimaryPageBackground.kt", "SongRowState.kt",
    "LibraryQuickActions.kt",
    "MyDownloadsScreen.kt", "DownloadedAudioIndex.kt", "NLBackHandler.kt", "MusicAccounts.kt",
    "ColorOsWidgets.kt", "SupportNLMusicCard.kt", "PlaylistSort.kt"])
checks = [
    ("normalized background slider", "valueRange = 0f..1f" in bg and "blurDraft / 100f" in bg and "heightIn(min = 48.dp)" in bg),
    ("shared row playback/download state", all(x in song for x in ["queueOriginTrack", "isResolvingTrack", "player.buffering", "SongDownloads.task", "DownloadedAudioIndex.copies"]) and "SongRowStatus(rowState, sortDetail)" in ui),
    ("natural lyric offset", all(x in read("DesktopLyricsSettings.kt") for x in ["提前0.1秒", "延后0.1秒"])),
    ("favorite preserves recent", "removeRecent" not in model.split("fun moveRecentToFavorites", 1)[1].split("fun removeFavorite", 1)[0]),
    ("search playlist append", "appendToLocalPlaylist" in quick and "添加到歌单" in quick and "libraryMutationMutex.withLock" in model),
    ("removed account-bound Kugou resolver; public Current remains", not (app / "CurrentMusicAccess.kt").exists()
        and "CurrentMusicAccess" not in read("PlaybackSources.kt") and "CurrentMusicServices.resolveNetEase" in read("PlaybackSources.kt")),
    ("removed Current login and listening report service", not (app / "CurrentListeningPublisher.kt").exists()
        and not (app / "CurrentMusicSettings.kt").exists() and "CurrentListeningPublisher" not in player
        and "CurrentMusicSettings" not in account and "CurrentMusicSettings" not in ui),
    ("download deletion exact uri", "DownloadedAudioIndex.delete" in downloads and "DocumentsContract.deleteDocument" in index and 'keys.isEmpty()' in index),
    ("selectable concept player", "conceptPlayer: Boolean = true" in model and "经典模式" in ui and "ConceptMotionCover" in read("player/immersive/ImmersivePlayerScreen.kt")),
    ("compact settings", "LocalCompactSettingsRows provides true" in ui and "LocalCompactSettingsRows.current" in settings),
    ("favorite sorting", "favoriteSnapshot" in ui and "PlaylistSortChoiceRow" in ui and "favoriteItems" in ui),
    ("sort details and unknown handling", all(x in sort for x in ["收藏时间未知", "时长未知", "播放 ", "thenComparator"]) and "playlistSortDetail" in ui),
    ("transparent list surfaces", "LocalTransparentBackgroundControls.current" in ui and "LocalTransparentBackgroundControls.current" in settings and "transparentBackgroundControls" in bg),
    ("top account notice", "Alignment.TopCenter" in account),
    ("predictive back cancel/commit", "PredictiveBackHandler(enabled = enabled && predictive)" in back and "gestureEnd?.invoke(committed)" in back and "pageSeek.seekTo" in read("MainActivity.kt")),
    ("smart transition defaults", "transitionMode: SongTransition = SongTransition.SMART" in model and 'stringPreference("transitionMode", SongTransition.SMART.name)' in model),
    ("voluntary support and requested URL", "SupportNLMusicCard()" in ui and "https://www.nailong.link/nlmusic/zsm.png" in support and "捐赠完全自愿，不会影响任何功能使用" in support)
]
for name, passed in checks:
    print(("PASS " if passed else "FAIL ") + name)
assert all(passed for _,passed in checks)
print("PASS 17 source integration checks (not Android runtime tests)")
