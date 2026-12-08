#!/usr/bin/env python3
"""Offline wiring checks, not Android rendering or refresh-rate measurements."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
player, settings, overlay, models, main, screen, rate, sampler, widgets = [
    (app / name).read_text() for name in (
        "FullPlayer.kt", "DesktopLyricsSettings.kt", "DesktopLyricsOverlay.kt", "MusicModels.kt",
        "MainActivity.kt", "Screens.kt", "AppRefreshRate.kt", "DesktopLyricBackdrop.kt", "ColorOsWidgets.kt")]
manifest = (root / "app/src/main/AndroidManifest.xml").read_text()
checks = {
    "drag and fling pause word motion; blur follows the browsing setting and glow is retained":
        "pauseLyricMotion(dragged, scrolling, touchScroll)" in player and
        "renderEffect = if (blur > 0.01f)" in player and
        "if (active && AppleLyricsPreset.glowEnabled)" in player and
        "(!appearance.clearBlurWhileBrowsing || !browsing)" in player and
        "active, !pauseLyricMotion, shape" in player and
        "clearLyrics" not in player and
        "it is DragInteraction.Start" in player,
    "manual browsing stops following and can resume without duplicate scroll":
        "LaunchedEffect(readingTarget, browsing, dragged, lines)" in player and
        "if (!browsing && !dragged)" in player and
        player.count("list.animateScrollToItem(readingTarget)") == 1,
    "automatic refresh rate default and validated persistence":
        'val refreshRateHz: Int = 0' in models and 'intPreference("refreshRateHz", 0)' in models and
        '.putInt("refreshRateHz", LyricDisplayPolicy.normalizeRate(next.refreshRateHz))' in models,
    "refresh preference is in display and compatibility group":
        screen.index('AppPreferenceGroupTitle("显示与兼容性")') < screen.index("RefreshRatePreferenceRow(s.refreshRateHz)") <
        screen.index('AppPreferenceGroupTitle("播放设置")'),
    "both root themes use the same refresh policy, without altering their UI language":
        "rememberAppRefreshRate(refreshPreference)" in main and
        "Modifier.fillMaxSize().appFrameRate(requestedRate)" in main and
        all(x in main for x in ("ColorOsRootScaffold(modifier = touchGate)", "GlasmioBackdropHost(sampledColor = canvasColor, modifier = touchGate", "Box(touchGate.background(canvasColor))")),
    "display listener and lifecycle restore are paired":
        all(x in rate for x in ("Lifecycle.State.RESUMED", "registerDisplayListener(listener", "unregisterDisplayListener(listener)",
            "onViewDetachedFromWindow", "removeObserver(observer)", "restore()")),
    "Android 15 APIs guarded and Glasmio dialog gets a separate vote":
        "Build.VERSION.SDK_INT >= 35" in rate and "preferredFrameRate(hz)" in rate and
        "ApplyDialogRefreshRate()" in widgets,
    "native dual-theme slider commits only on release or accessibility action":
        "AppSlider(value = draft, onValueChange = { draft = it }" in rate and
        "onValueChangeFinished = { commit(draft) }" in rate and "setProgress { target ->" in rate,
    "unplayed color is next to the played color and is persisted independently":
        settings.index('Text("歌词主题色"') < settings.index('Text("未播放的歌词的颜色"') < settings.index('DesktopSlider("歌词字体大小"') and
        'val unplayedColor: String = "auto"' in models and 'desktopLyric.unplayedColor' in models and
        'setBaseInk' in overlay and 'ForegroundColorSpan(color)' in overlay,
    "only owned focused windows are sampled and secure content is excluded":
        all(x in sampler for x in ("WeakReference<Window>", "hasWindowFocus()", "FLAG_SECURE", "PixelCopy.request(source, bounds", "bitmap.recycle()")) and
        "DesktopLyricBackdrop.foreground(window)" in main and "DesktopLyricBackdrop.background(window)" in main,
    "auto sampling throttled with no stale callbacks after change or dismissal":
        "InteractionNetworkGate.isBusy()" in overlay and "now - lastBackdropSample < 900L" in overlay and
        "generation == backdropGeneration" in overlay and "view === widget" in overlay and
        'prefs.unplayedColor == "auto"' in overlay and "if (!canSample && sampledInk != null)" in overlay,
    "no new screen recording or accessibility permissions":
        all(x not in manifest for x in ("MEDIA_PROJECTION", "mediaProjection", "BIND_ACCESSIBILITY_SERVICE", "WRITE_SECURE_SETTINGS")),
}
for name, passed in checks.items():
    print(("PASS " if passed else "FAIL ") + name)
assert all(checks.values())
print(f"{len(checks)} lyric display integration checks passed")
