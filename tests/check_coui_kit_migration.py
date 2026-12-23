#!/usr/bin/env python3
"""COUI-Kit source integrity and host wiring checks; not compilation or UI testing."""
import hashlib
from pathlib import Path

root = Path(__file__).resolve().parents[1]
vendor = root / "coui-kit"
src = root / "app/src/main/java/com/apple/android/music"
def read(name): return (src / name).read_text(encoding="utf-8")

manifest = (vendor / "UPSTREAM_SOURCE_SHA256.txt").read_text().splitlines()
nav_prefix = "src/main/java/com/itos/coui/navigation3/"
archived = set()
# Keep the upstream evidence while permitting only the two pinned, reviewed local slider patches.
local_patches = {path: digest for digest, path in
    (row.split("  ", 1) for row in (vendor / "NLMUSIC_SLIDER_PATCH_SHA256.txt").read_text().splitlines())}
assert set(local_patches) == {
    "src/main/java/com/itos/coui/slider/Slider.kt",
    "src/main/java/com/itos/coui/slider/CouiSliderMotion.kt",
}
for row in manifest:
    digest, path = row.split("  ", 1)
    if path.startswith(nav_prefix):
        assert not (vendor / path).exists(), f"Unused Nav3 source accidentally compiled: {path}"
        archived.add(path)
        path = "upstream-only/" + path
    assert hashlib.sha256((vendor / path).read_bytes()).hexdigest() == local_patches.get(path, digest), path
assert archived == {nav_prefix + name for name in (
    "BackMotionState.kt", "BackTransitions.kt", "CouiBackPreset.kt", "PredictiveBackNavDisplay.kt"
)}
assert not (vendor / nav_prefix).exists(), "Remove the old Nav3 directory before overlaying the ZIP"
print(f"PASS {len(manifest)} source/resource hashes ({len(archived)} archived Nav3, {len(local_patches)} pinned NLmusic slider fixes)")
kitgradle = (vendor / "build.gradle.kts").read_text()
glasmio_gradle = (root / "glasmio-scaffold/build.gradle.kts").read_text()
assert "androidx.navigation3:" not in kitgradle
assert 'implementation("androidx.activity:activity-compose:1.13.0")' in kitgradle
assert 'api("top.yukonga.miuix.kmp:miuix-navigation3-ui-android:0.9.3")' in glasmio_gradle
for file in (vendor / "src").rglob("*.kt"):
    text = file.read_text(encoding="utf-8")
    assert "androidx.navigation3." not in text and "com.itos.coui.navigation3" not in text, file
for file in (root / "app/src").rglob("*.kt"):
    assert "com.itos.coui.navigation3" not in file.read_text(encoding="utf-8"), file
print("PASS Navigation3 isolation, original Glasmio provider and direct Activity dependency")

ui, widgets, screens, icons = map(read, ("ColorOsUi.kt", "ColorOsWidgets.kt", "Screens.kt", "AppVisualRoles.kt"))
appgradle = (root / "app/build.gradle.kts").read_text()
checks = {
    "core module pinned locally": 'include(":coui-kit", ":app")' in (root / "settings.gradle.kts").read_text() and 'implementation(project(":coui-kit"))' in appgradle,
    "independent Glasmio publication": 'if (name.startsWith("glasmio-")) plugins.withId("com.android.library")' in (root / "build.gradle.kts").read_text(),
    "native theme uses existing app scheme": all(x in ui for x in ("KitTheme(", "CouiColorScheme(", "darkTheme = colors.isDark", "accent = colors.primary")),
    "native button with existing fallback": all(x in widgets for x in ("KitButton(", "COUIButton(", "CouiButtonColors(", "MusicRuntime.startupCompatibilityFallback")),
    "switch retains app haptic setting": all(x in widgets for x in ("KitSwitch(", "hapticFeedbackEnabled = LocalTapHaptics.current")),
    "slider uses fixed direct Canvas path, including safe compatibility mode": all(x in widgets for x in ("KitSlider(", "directManipulation = true", "spotlightEnabled = !MusicRuntime.startupCompatibilityFallback", "onValueChangeCancelled = onValueChangeCancelled", "hapticEnabled = LocalTapHaptics.current")) and "COUISlider(" not in widgets,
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
