#!/usr/bin/env python3
"""COUI-Kit source integrity and host wiring checks; not compilation or UI testing."""
import hashlib
from pathlib import Path

root = Path(__file__).resolve().parents[1]
vendor = root / "coui-kit"
src = root / "app/src/main/java/com/apple/android/music"
def read(name): return (src / name).read_text(encoding="utf-8")

manifest = (vendor / "UPSTREAM_SOURCE_SHA256.txt").read_text().splitlines()
for row in manifest:
    digest, path = row.split("  ", 1)
    assert hashlib.sha256((vendor / path).read_bytes()).hexdigest() == digest, path
print(f"PASS {len(manifest)} upstream source/resource hashes")

ui, widgets, screens, icons = map(read, ("ColorOsUi.kt", "ColorOsWidgets.kt", "Screens.kt", "AppVisualRoles.kt"))
appgradle = (root / "app/build.gradle.kts").read_text()
checks = {
    "core module pinned locally": 'include(":coui-kit", ":app")' in (root / "settings.gradle.kts").read_text() and 'implementation(project(":coui-kit"))' in appgradle,
    "independent Glasmio publication": 'if (name.startsWith("glasmio-")) plugins.withId("com.android.library")' in (root / "build.gradle.kts").read_text(),
    "native theme uses existing app scheme": all(x in ui for x in ("KitTheme(", "CouiColorScheme(", "darkTheme = colors.isDark", "accent = colors.primary")),
    "native button with existing fallback": all(x in widgets for x in ("KitButton(", "COUIButton(", "CouiButtonColors(", "MusicRuntime.startupCompatibilityFallback")),
    "switch retains app haptic setting": all(x in widgets for x in ("KitSwitch(", "hapticFeedbackEnabled = LocalTapHaptics.current")),
    "slider validates finite range and retains old path": all(x in widgets for x in ("KitSlider(", "COUISlider(", "onValueChangeCancelled == null", "(valueRange.endInclusive - valueRange.start).isFinite()", "hapticEnabled = LocalTapHaptics.current")),
    "segment guards specialized cases": all(x in widgets for x in ("KitSegmentedControl(", "playbackColors == null", "positionAnimation == null && itemContent == null", "SegmentButton(")),
    "mini-player new progress is read-only, no conic shader": all(x in screens for x in ("KitProgressBar(", "showConicLight = false", "expandBackgroundOnPress = false", "IntentSlider(")),
    "icon keeps Glasmio fallback": "KitIcon(imageVector = colorOsIcon(systemName)" in icons and "SfIcon(systemName" in icons,
    "legacy navigation and search preserved": all(x in ui for x in ("FloatingNavigationBar(", "ToolbarFloatingSearchBar(", "layerBackdrop(backdrop)")),
    "MPL notices retained": all((vendor / x).is_file() for x in ("LICENSE", "NOTICE", "TRADEMARKS.md")),
    "Android 13 and signing/R8 preserved": all(x in appgradle for x in ('applicationId = "com.apple.android.music"', "minSdk = 33", "isMinifyEnabled = true", "isShrinkResources = true")) and "android.enableR8.fullMode=true" in (root / "gradle.properties").read_text(),
    "both SDK minors are installed in CI": all("platforms;android-37.2" in (root / ".github/workflows" / name).read_text() and "platforms;android-37.1" in (root / ".github/workflows" / name).read_text() for name in ("build.yml", "release.yml", "android-compatibility.yml")),
    "required README prompt": "Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准" in (root / "README.md").read_text(),
}
for name, passed in checks.items():
    print(("PASS " if passed else "FAIL ") + name)
assert all(checks.values())
print(f"{len(checks)} integration source checks passed; Android compilation and device rendering not tested.")
