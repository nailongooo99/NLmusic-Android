#!/usr/bin/env python3
"""Focused offline wiring checks; not a substitute for Compose rendering or an APK build."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/apple/android/music"
main = (src / "MainActivity.kt").read_text(encoding="utf8")
screens = (src / "Screens.kt").read_text(encoding="utf8")
route = (src / "PageNavigation.kt").read_text(encoding="utf8")
qq = (src / "MusicCatalogAdapters.kt").read_text(encoding="utf8")
link = (src / "PlaylistLinks.kt").read_text(encoding="utf8")

checks = {
    "Glasmio components are retained for placeholders":
        "internal fun PageSkeleton(" in screens and "AppCard(" in screens and
        "LocalGlassColors.current" in screens and "LargeTitle(title, collapse)" in screens,
    "no animating shimmer or network calls in skeleton":
        all(item not in screens[screens.index("internal fun PageSkeleton("):screens.index("/** The settings entry")]
            for item in ("LaunchedEffect", "Artwork(", "MusicApi.", "animateInfiniteTransition")),
    "page skeleton is composed before actual content":
        main.index("if (showSkeleton)") < main.index("CollectionScreen(screen.title"),
    "data begins after page transition and at least two frames":
        main.count("withFrameNanos { }") >= 4 and
        "pageTransition.currentState.key != destination.key" in main and
        "pageTransition.isRunning" in main and
        "pageGate.ready = true" in main,
    "all three network first-page loads are gated":
        all(x in main for x in (
            'if (!pageGate.ready || !MusicRuntime.isForeground || tab != "home"',
            'if (!pageGate.ready || !MusicRuntime.isForeground || tab != "playlists"',
            'if (!pageGate.ready || !MusicRuntime.isForeground || searchActive)',
        )),
    "busy pages keep placeholders until data arrives":
        all(x in main for x in (
            'pageGate.contentReady = true', 'screen.collection != null -> !pageGate.contentReady || detailBusy',
            'screen.tab == "home" -> !pageGate.contentReady || chartBusy',
            'screen.tab == "playlists" -> !pageGate.contentReady || listsBusy',
        )),
    "search network waits for Glasmio morph and data readiness":
        'snapshotFlow { searchTransition.progressState.value }.first { it >= .999f }' in main and
        'searchGate.ready && MusicRuntime.isForeground' in main and
        '!searchRequestGate.contentReady' in main,
    "full page iOS ordered transition within fixed backdrop":
        main.index('pageTransition.AnimatedContent(') > main.index('glassBackdropSource(backdropLayer)') and
        'slideInHorizontally(tween(370, easing = FastOutSlowInEasing))' in main and
        'slideOutHorizontally(tween(370, easing = FastOutSlowInEasing))' in main and
        'val forward = targetState.order >= initialState.order' in main,
    "route covers Glasmio tabs and both drill-down depths":
        'tabIndex * 10 + depth' in route and
        'secondary in setOf("disclaimer", "license", "privacy") -> 2' in route and
        'collection != null -> MusicPageDestination(' in route,
    "QQ modern + CgiGetDiss + LX legacy fallback with status checks":
        all(x in qq for x in ('uniform_get_Dissinfo', 'CgiGetDiss',
            'fcg_ucc_getcdinfo_byids_cp.fcg', 'response.optInt("code", -1)',
            'section.optInt("code", -1)', 'total_song_num', 'song_begin', 'song_num')),
    "QQ share link and safe numeric IDs":
        'ryqq_v2/' in link and '9_007_199_254_740_991L' in link,
    "requested build metadata remains":
        all(x in (root / 'app/build.gradle.kts').read_text() for x in (
            'applicationId = "com.apple.android.music"',
            'minSdk = 33', 'versionName = "3.0"', 'versionCode = 3')),
    "fixed README prompt remains unchanged":
        '请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip' in
        (root / 'README.md').read_text(encoding='utf8'),
}

for label, passed in checks.items():
    print(("PASS" if passed else "FAIL") + " " + label)
assert all(checks.values()), "Page/skeleton/QQ wiring check failed"
print(f"PASS {len(checks)} focused source invariants (Android runtime not tested)")
