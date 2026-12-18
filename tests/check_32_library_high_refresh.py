#!/usr/bin/env python3
"""Static wiring regression checks for the 3.2 follow-up. No device or provider requests."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
read = lambda name: (app / name).read_text(encoding="utf-8")
main, screen, local, store, refresh, model, engine, scripts, rate, overlay, settings, catalog, pages = [
    read(name) for name in (
        "MainActivity.kt", "Screens.kt", "LocalFolderScanner.kt", "LocalPlaylistStore.kt",
        "LibraryRefresh.kt", "MusicModels.kt", "UserApiEngine.kt", "LocalSourceScripts.kt",
        "AppRefreshRate.kt", "DesktopLyricsOverlay.kt", "DesktopLyricsSettings.kt",
        "MusicCatalogAdapters.kt", "PageResults.kt",
    )
]
popup = (root / "glasmio-ui/src/main/java/io/github/neoruaa/glasmio/ui/PopupFrameRate.kt").read_text()
manifest = (root / "app/src/main/AndroidManifest.xml").read_text()
checks = {
    "SAF folder picker, persisted read permission and IO-only traversal":
        "ActivityResultContracts.OpenDocumentTree()" in main and "takePersistableUriPermission(uri" in main
        and all(x in local for x in ("withContext(Dispatchers.IO)", "buildChildDocumentsUriUsingTree",
            "buildDocumentUriUsingTree", "currentCoroutineContext().ensureActive()", "MediaMetadataRetriever")),
    "local playlist uses valid storage identifier, keeps existing entries, and avoids silent cap":
        re.search(r'val localId = "local-[a-f0-9-]{36}"', main) is not None
        and "local-[a-f0-9-]{36}" in store
        and "distinctBy { it.playableUri }" in main and "merged.size <= 10_000" in main,
    "no extra broad storage permission": "MANAGE_EXTERNAL_STORAGE" not in manifest,
    "refresh requires explicit confirmation":
        "confirmLibraryRefresh = true" in main and "检查并补齐音乐库" in main
        and "开始检查" in main and "refreshLibrary()" in main,
    "four bounded checks share in-flight audio results and preserve original source":
        all(x in refresh for x in ("List(minOf(4, tracks.size))", "Deferred<AudioMatch?>", "lock.withLock",
            "awaitAll()", "else verify(song) ?: attempt", "val cover = async", "val lyrics = async")),
    "online playlists are refreshed without stale cache and duplicates need confirmation":
        "force = page == 1" in refresh and "result.total > seen.size" in refresh
        and "LibraryDuplicateDialog(scan.duplicates" in main,
    "local LX files are size limited, hashed and private, using existing restricted bridge":
        all(x in scripts for x in ("LIMIT = 1024 * 1024", "SHA-256", "context.filesDir", "pattern.matches",
            'endsWith(".js"', "scriptInfo"))
        and "LocalSourceScripts.read(context, link)" in engine
        and all(x in engine for x in ("allowFileAccess = false", "allowContentAccess = false", "blockNetworkLoads = true")),
    "persistent custom source identifier and metadata":
        "importCustomScript" in model and 'saveStrings("userSources", customScriptUrls)' in model
        and "LocalSourceScripts.scriptInfo(js)" in engine and "导入本地 .js 音源" in screen,
    "QQ legacy truncation falls back and NetEase snapshot requires enough IDs":
        "legacyCount != DETAIL_PAGE_SIZE" in catalog and "total_song_num" in catalog
        and "ids >= minOf(count" in catalog,
    "playlist display requests next page on scroll and detects repeated incomplete page":
        "state.isNearListEnd(8)" in screen and "requireComplete = true" in main
        and "combined.size == items.size && expected > combined.size" in pages,
    "both lyric colors use theme-native color pickers and explicit RGB is rendered":
        all(x in settings for x in ("GlasmioColorPicker(", "io.github.suqi8.coui.kmp.basic.ColorPicker(",
            'it.copy(color = hex)', 'it.copy(unplayedColor = hex)'))
        and "Color.parseColor(choice)" in overlay and "不录屏。" not in settings,
    "window policy includes both themes, popups, separate dialogs and desktop overlay":
        all(x in main for x in ("rememberAppRefreshRate", "LocalGlasmioPopupFrameRate provides",
            "appFrameRate(requestedRate)"))
        and "applyDesktopWindowFrameRate" in rate and "preferredDisplayModeId" in popup
        and "ApplyDialogRefreshRate()" in settings,
    "blur captures share page body without nested full-page COUI recording":
        "reuseContent = true" in main and "rememberSharedGlassBackdrop" in main
        and "captureCouiBackdrop = screen.key == destination.key" in main,
    "public and local caches publish before network requests, and import seeds validated metadata":
        all(x in main for x in ("MusicApi.cachedCharts(platform)", "MusicApi.cachedPlaylists(platform, featuredSort)",
            "MusicApi.cachedTracks(selected, priority)", "MusicApi.cacheImportedTracks(verified, result)"))
        and main.index("MusicApi.cacheImportedTracks(verified, result)") < main.index("user.saveImportedPlaylist(verified)")
        and "recentSongs.put(collection.id, stored)" in store and "recentSongs.evictAll()" in store,
    "COUI holds one reusable screen capture and defers glow alpha to its drawing layer":
        all(x in (root / "app/src/main/java/com/apple/android/music/ColorOsUi.kt").read_text() for x in ("layerBackdrop(backdrop).graphicsLayer()",
            "graphicsLayer { alpha = readAlpha() }", "val collapsed by remember(scroll.state)")),
    "required copy, package and minSdk unchanged":
        "请在下方粘贴歌单链接，并确保歌来来源于已选择的平台一致" in main
        and 'applicationId = "com.apple.android.music"' in (root / "app/build.gradle.kts").read_text()
        and "minSdk = 33" in (root / "app/build.gradle.kts").read_text(),
}
for label, passed in checks.items():
    print(("PASS " if passed else "FAIL ") + label)
assert all(checks.values())
print(f"{len(checks)} wiring checks passed (no Android runtime or real FPS measurement)")
