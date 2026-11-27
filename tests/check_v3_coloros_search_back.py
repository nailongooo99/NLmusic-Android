"""Offline integration contracts for the scoped 3.0 changes; not a UI/device test."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/apple/android/music"
ui = (SRC / "ColorOsUi.kt").read_text()
main = (SRC / "MainActivity.kt").read_text()
models = (SRC / "MusicModels.kt").read_text()
runtime = (SRC / "MusicRuntime.kt").read_text()
screens = (SRC / "Screens.kt").read_text()
guard = (SRC / "CouiBlurGuard.kt").read_text()
build = (ROOT / "app/build.gradle.kts").read_text()
updater = (SRC / "UpdateManager.kt").read_text()
nav = ui.split("internal fun ColorOsFloatingNavigationBar(", 1)[1].split("internal class AppNavigationScroll", 1)[0]
retry = main.split("// COUI's sample gates", 1)[1].split("val systemDark", 1)[0]
search = screens.split("fun SearchOverlay(", 1)[1].split("fun MiniPlayer(", 1)[0]
back = main.split("val backPage: () -> Unit", 1)[1].split("// Only the page itself", 1)[0]
checks = {
    "release identity": all(t in build for t in ('applicationId = "com.apple.android.music"', 'minSdk = 33', 'versionName = "3.1"', 'versionCode = 4')),
    "new update endpoint": "https://www.nailong.link/nlmusic/aaabanbenhao.md" in updater and "/nlmusic/banbenhao.md" not in updater,
    "identical bar/accessory enable and surface": nav.count("materialEffect = material") == 2 and nav.count("color = surfaceColor") == 2 and "LocalMaterialBackdrop provides provider" in nav,
    "real search backdrop and isolated capture": "colorOsBackdrop = couiSearchBackdrop" in main and "backdrop = couiSearchBackdrop" in main and "LocalMaterialBackdrop provides null" in ui and "Modifier.layerBackdrop(backdrop)" in ui,
    "upstream dark/light gradient": "scroll.glowScrollOffsetPx()" in ui and "COUITheme.colorScheme.isDark" in ui and "ColorOsNeutralTopGlow(backdrop, scroll.glowScrollOffsetPx(), surface" in ui and "BlurColors(brightness = 0f, contrast = 1f, saturation = 1f)" in ui,
    "fresh Activity or fresh process resets COUI only": "val couiBlurEnabled: Boolean = true" in models and "freshActivity = savedInstanceState == null" in main and "if (!freshActivity && couiLaunchInitialized) return" in runtime and 'putBoolean("couiBlurEnabled", true)' in models,
    "guarded COUI activation after idle and stable first screen": all(t in retry for t in ("GlassStartupGuard.arm(couiGuardStore(context))", "delay(5_000L)", "InteractionNetworkGate.awaitIdle()", "user.settings.couiBlurEnabled", 'user.settings.uiStyle == "ColorOS流体"', "isRuntimeShaderSupported()", "!MusicRuntime.startupCompatibilityFallback", "!MusicRuntime.couiCompatibilityFallback")),
    "recovered COUI session is sticky; only explicit retry unlocks": "retryCoui = enabled" in screens and "retryCoui && !MusicRuntime.startupCompatibilityFallback" in models and "while (MusicRuntime.isForeground" not in retry,
    "COUI blur switch reflects safety state": "checked = s.couiBlurEnabled && !MusicRuntime.couiCompatibilityFallback" in screens and "正在等待首屏稳定后开启" not in screens and "AppSwitchPreference(title = { Text(\"COUI模糊效果\") }" in screens,
    "search left-right lazy rows and empty states": all(t in search for t in ("search-overview-header", "平台热搜", "最近搜索", "maxOf(hot.size, history.size)", "hot.getOrNull(index)", "history.getOrNull(index)", "暂无最近搜索", "showDisclosure = false")),
    "search detail returns to original query": "searchReturns.add(SearchPlaylistReturn(" in main and "searchReturns.removeAt(searchReturns.lastIndex)" in back and "searchQuery = previous.query" in back and "searchActive = true" in back,
    "legal -> about, detail -> tab, tab -> home, home -> finish": all(t in back for t in ('"disclaimer", "license", "privacy"', '"about" else null', 'tab = "home"', '!searchActive && !playerExpanded', 'activity?.finish()')),
}
for k, v in checks.items():
    print(("PASS " if v else "FAIL ") + k)
assert all(checks.values()), "3.0 wiring check failed"
