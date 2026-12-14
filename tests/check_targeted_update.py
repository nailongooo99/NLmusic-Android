#!/usr/bin/env python3
"""Source-level regressions for the targeted update. Not a device or live API test."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(n): return (app / n).read_text(encoding="utf-8")
m,b,f,d,q,c,s,r,u = map(read, ("MusicModels.kt", "ArtistBrushScreens.kt", "FullPlayer.kt",
    "DesktopLyricsSettings.kt", "QishuiProvider.kt", "MusicResourceCache.kt",
    "StatisticsAndStorageScreens.kt", "MusicRuntime.kt", "UserApiEngine.kt"))
checks = {
    "mine platform persisted": "minePlaylistPlatform" in m and "saveMinePlaylistPlatform" in read("Screens.kt"),
    "brush source/platform persisted; one artwork style": all(x in b for x in ('saveBrushChoice("source"', 'saveBrushChoice("platform"', 'ImmersiveCoverLayout(')) and 'saveBrushChoice("style"' not in b,
    "brush active-track identity and bounded feed memory": "queueOriginTrack" in b and "brushFeedMemory" in b and "entries.size > 6" in read("BrushFeedMemory.kt"),
    "brush lyric stage reused": "PlayerFullLyrics(" in read("BrushLyrics.kt") and "browseEnabled = false" in read("BrushLyrics.kt"),
    "full-window stage and measured rail": "safeBoundsInRoot = lyricRail" in f and "Modifier.matchParentSize()" in f,
    "stage honors explicit text palette": "lyricColor(prefs.playedColor" in read("UpstreamLyricStage.kt") and "lyricColor(prefs.unplayedColor" in read("UpstreamLyricStage.kt"),
    "fixed save header": "fixedHeader = true" in d and "titleContent =" in d,
    "bounded feed pagination": "maxRequests.coerceIn(1, 4)" in q and "session.requests++" in q and "seen.add(it.id)" in q,
    "no public substitution for authenticated recommendation": "return continueFeed(cookie, QishuiFeedSession(mode))" in q and "未启用账号个性化推荐" in q,
    "home preference mode routed": "dailyQishuiMode" in read("MainActivity.kt") and '"familiar"' in read("QishuiFeedSession.kt") and '"fresh"' in read("QishuiFeedSession.kt"),
    "welfare current session and explicit eligibility": "check(welfareInfo(cookie).canClaim)" in q and "cookie != infoCookie" in read("QishuiWelfare.kt"),
    "cache URL bytes isolated": "flatMap { it.resourceIds }" in c and "cache.getCachedSpans(url)" in c and "ContentMetadata.getContentLength" in c,
    "private media and playlists not cached": "fun canCacheAudio" in c and "MusicResourceCache.canCacheAudio(song)" in read("AudioPlayer.kt"),
    "merge history without double-counting ranks": "UnifiedListening.merge(" in s and "remote.history.distinctBy" in read("UnifiedListening.kt") and "maxOf(item.counts" in read("UnifiedListening.kt"),
    "wall preview/export share tile generator": read("ListeningWallExporter.kt").count("WallTiles.build(") >= 2,
    "multiple qualities use one source traversal": "fallbackQualities" in read("PlaybackSources.kt") and "for (requested in requests)" in u,
    "new COUI glyphs are not generic info": all(x in read("AppVisualRoles.kt") for x in ('"play.circle" -> ColorOsPlaybackIcons.playCircle','"person.crop.circle" -> COUIIcons.ContactsCircle','"chart.bar.xaxis" -> ColorOsPlaybackIcons.chart')),
    "minimum SDK/R8 preserved": "minSdk = 33" in (root/"app/build.gradle.kts").read_text() and "android.enableR8.fullMode=true" in (root/"gradle.properties").read_text(),
}
for label, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + label)
assert all(checks.values()), "Targeted update regression"
print(f"{len(checks)} targeted source-level assertions passed.")
