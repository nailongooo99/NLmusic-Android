#!/usr/bin/env python3
"""Offline wiring assertions for preserved 3.4 behavior under the 3.5 release."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/apple/android/music"
def read(name):
    return (src / (name + ".kt")).read_text(encoding="utf-8")
main, screen, model, player, lyrics, engine, mode, runtime, audio, coui, download, route = map(read, (
    "MainActivity", "Screens", "MusicModels", "FullPlayer", "DesktopLyricsSettings",
    "UserApiEngine", "SourceRunMode", "MusicRuntime", "AudioPlayer", "ColorOsUi",
    "SongDownloads", "PageNavigation"))
gradle = (root / "app/build.gradle.kts").read_text()
checks = {
    "update URL and release version": "https://www.nailong.link/nlmusic/banbenhao.md" in read("UpdateManager") and
        'versionName = "3.5"' in gradle and "versionCode = 8" in gradle,
    "package, Android 13 and R8 signed release preserved": all(v in gradle for v in (
        'applicationId = "com.apple.android.music"', 'minSdk = 33', 'isMinifyEnabled = true',
        'proguard-android-optimize.txt', 'signingConfig = signingConfigs.getByName("debug")',
        'enableV1Signing.set(true)', 'enableV2Signing.set(true)', 'enableV3Signing.set(true)')),
    "removed standalone playlist route but retained collection and search": "PlaylistScreen(" not in screen and
        '"playlists" ->' not in route and 'GlasmioTabItem("playlists"' not in main and
        'ColorOsNavigationItem("playlists"' not in coui and 'ColorOsRailItem("playlists"' not in coui and
        'Triple("playlists"' not in screen and "CollectionScreen(" in screen and
        "MusicApi.searchAllPlaylists(" in main and "MusicApi.playlists(" in main,
    "both horizontal rails reserve space for search": 'Modifier.weight(1f, fill = false)' in screen and
        '.verticalScroll(rememberScrollState())' in screen and 'val searchSize = maxHeight.coerceIn(1.dp, 48.dp)' in screen and
        'NavigationRail(\n            modifier = Modifier.weight(1f)' in coui,
    "lyrics option persisted with manual browse default": 'val clearBlurWhileBrowsing: Boolean = true' in model and
        'boolPreference("playerLyric.clearBlurWhileBrowsing", true)' in model and
        '.putBoolean("playerLyric.clearBlurWhileBrowsing", next.playerLyrics.clearBlurWhileBrowsing)' in model and
        '歌词模糊虚化设置' in lyrics and '持续虚化' in lyrics and '滑动时不虚化' in lyrics and
        '(!appearance.clearBlurWhileBrowsing || !browsing)' in player and 'browsing = browsing || pauseLyricMotion' in player,
    "three source modes persist, priority is scoped and cloud-only mode never required": all(v in mode for v in (
        'CUSTOM_ONLY -> listOf(false)', 'CLOUD_FIRST -> listOf(true, false)', 'CUSTOM_FIRST -> listOf(false, true)')) and
        'val sourceRunMode: SourceRunMode = SourceRunMode.CLOUD_FIRST' in model and
        '.putString("sourceRunMode", next.sourceRunMode.name)' in model and
        'mode.groups(custom.isNotEmpty())' in engine and 'if (isCloud) cloud.sourceUrls else custom' in engine and
        'if (user.customScriptUrls.isNotEmpty())' in screen and 'SourceRunMode.entries.forEach' in screen and
        'if (user(app).hasCustomAudioSources) null else' in runtime and 'if (user.hasCustomAudioSources) null else' in download,
    "hot search defaults off and default range is persistent": 'val hotSearch: Boolean = false' in model and
        'boolPreference("hotSearch", false)' in model and 'val defaultSearchAllPlatforms: Boolean = false' in model and
        '.putBoolean("defaultSearchAllPlatforms", next.defaultSearchAllPlatforms)' in model and
        'searchAllPlatforms = user.settings.defaultSearchAllPlatforms' in main and '默认搜索范围' in screen,
    "FIFO notification and independent duration": "statusEvents.trySend(value)" in audio and
        'player.statusMessages.collect' in main and 'notices.firstOrNull()' in main and 'notices.removeAt(0)' in main and
        'LaunchedEffect(currentNotice?.first, playerExpanded)' in main and 'delay(3500L)' in main,
    "all Mine sections independently collapsed initially": all(v in screen for v in (
        'var playlistsExpanded by rememberSaveable { mutableStateOf(false) }',
        'var recentExpanded by rememberSaveable { mutableStateOf(false) }',
        'var favoritesExpanded by rememberSaveable { mutableStateOf(false) }',
        'if (playlistsExpanded)', 'if (recentExpanded)', 'if (favoritesExpanded)')),
    "local selected songs added atomically without exceeding recent list cap": 'selectedLocal.size in 1..100' in screen and
        '添加到试听列表' in screen and 'user.addRecentBatch(selectedLocal)' in screen and
        '(selected + recent.filterNot { it.libraryKey in keys }).take(100)' in model and 'saveTracks("recent", recent)' in model,
}
for name, result in checks.items():
    print(("PASS " if result else "FAIL ") + name)
assert all(checks.values()), "3.4 regression wiring check failed"
