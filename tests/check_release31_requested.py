#!/usr/bin/env python3
"""Release31 source wiring regressions; not Android compilation or device validation."""
from pathlib import Path
from ui_resource_source import resolve_static_ui
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def text(n): return resolve_static_ui((app/n).read_text(encoding="utf-8"))
full, models, screens, main = map(text, ["FullPlayer.kt", "MusicModels.kt", "Screens.kt", "MainActivity.kt"])
debug, theme, usage, source = map(text, ["DeveloperOverlay.kt", "ThemeColors.kt", "NetworkUsage.kt", "SourceInspector.kt"])
bg, index, shelf, quality = map(text, ["PrimaryPageBackground.kt", "PlaylistIndexAndReorder.kt", "RecordShelfDialog.kt", "QualityTestDialog.kt"])
catalog, search, sections = map(text, ["MusicCatalogAdapters.kt", "SettingsSearch.kt", "SettingsSections.kt"])
amll = (root/"app/src/main/java/com/github/mytv/music/ui/player/stage/modes/AmllLine.kt").read_text()
checks = {
    "landscape controls initially visible and wakeable": "val pureLyrics = !landscapePlayer && portraitPure" in full and "landscapeAutoHide" in full and "显示播放器控制" in full and "ImmersiveTransport(" in full and "song.albumName" in full,
    "on-demand source inspection and reusable completed result": "preloadSourceInspection(" not in text("AudioPlayer.kt") and "job?.isActive == true" in source and "30 * 60_000L" in source,
    "display settings under theme": 'section == "theme" || section == "display"' in screens and 'SettingSearchEntry("刷新率", "settings:theme")' in search,
    "always-on cover without redundant toggle": 'searchTitle = "沉浸式封面播放器"' not in screens and 'val immersivePlayer:' not in models,
    "watermark attach and remove": "NLmusic测试版·不代表最终品质" in debug and "host.overlay.add(mark)" in debug and "detachWatermark()" in debug,
    "real debug network metrics and optical parameters": "getUidRxBytes" in debug and "getUidTxBytes" in debug and "dispersionMultiplier = DebugRender" in main and "refractionMultiplier = DebugRender" in main,
    "hidden version entry no disclosure": "showDisclosure = false" in text("SettingsDetail.kt"),
    "separate traffic groups and proportional bars": all(x in usage for x in ["traffic-all","traffic-wifi","traffic-mobile","rxFraction"]),
    "local background and default 30 percent": "primaryBackgroundBlur: Int = 30" in models and "AtomicFile" in bg and "ActivityResultContracts.OpenDocument" in bg and "PrimaryPageBackground(user.settings" in main,
    "palette swatches": "ThemeColors.preset(current.copy" in theme and ".background(preview" in theme,
    "AMLL renderer": "0.65f" in amll or "0.65" in amll or ".65f" in amll or ".65" in amll,
    "typed search and directory navigation": all(x in catalog for x in ["SearchKind.ALBUM -> 10","SearchKind.ARTIST -> 100","SearchKind.LYRIC -> 1006","searchCategoryAll"]) and "onCatalog = {" in main,
    "recent search removal and landing recommendations": all(x in screens for x in ["FlowRow(","onLongClick = { user.removeSearch(word) }",'item(key = "search-history")','item(key = "search-recommendations")','SectionHeader("猜你喜欢"','recommended.take(24).chunked(3)','item(key = "search-charts")','SectionHeader("音乐榜单"','landingCharts.take(30).chunked(3)']),
    "quality test bounded reads and backoff": all(x in quality for x in ["128 * 1024","r.code == 429","Retry-After","invokeOnCancellation","singleRun","AudioHeader.inspect"]),
    "alphabet index only in sorted mode": "songSort != PlaylistSort.DEFAULT" in screens and "AlphabeticIndex" in index and "scrollToItem(" in index,
    "persist reorder only on save": "detectDragGesturesAfterLongPress" in index and "user.saveLocalPlaylist(collection, draft)" in index and "songSort = PlaylistSort.DEFAULT" in screens,
    "independent CD shelf preview lifecycle": all(x in shelf for x in ["RecordShelfView","ExoPlayer.Builder","REPEAT_MODE_ONE","setEndPositionMs(clip.end)","ShelfPreviewMode.NEXT","ShelfPreviewMode.RANDOM","engine?.release()","MusicRuntime.isForeground"]),
    "startup autoplay opt-in": "autoPlayOnLaunch: Boolean = false" in models and 'autoPlayOnLaunch' in text("AudioPlayer.kt") and "启动软件时自动播放" in screens and "startupTrackRestored" in main,
    "release config retained": 'applicationId = "com.apple.android.music"' in (root/"app/build.gradle.kts").read_text() and "minSdk = 33" in (root/"app/build.gradle.kts").read_text() and "android.enableR8.fullMode=true" in (root/"gradle.properties").read_text(),
}
for name, ok in checks.items(): print(("PASS " if ok else "FAIL ") + name)
assert all(checks.values()), "Release31 source integration regression"
print(f"PASS {len(checks)} Release31 source wiring checks; Android compile and device tests still required.")
