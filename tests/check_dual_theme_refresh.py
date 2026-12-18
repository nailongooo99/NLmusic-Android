#!/usr/bin/env python3
"""Offline source wiring checks. These do not replace Kotlin/Android or frame tests."""
from pathlib import Path
from xml.etree import ElementTree
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
kit = root / "coui-kit/src/main/java/com/itos/coui"
def read(path): return path.read_text(encoding="utf-8")
widgets, ui, main, screens = [read(app / x) for x in ("ColorOsWidgets.kt", "ColorOsUi.kt", "MainActivity.kt", "Screens.kt")]
gradle = read(root / "app/build.gradle.kts")
gl = root / "glasmio-glass/src/main/java/io/github/neoruaa/glasmio/glass"
cache = read(gl / "render/RuntimeShaderCache.kt")
gesture = read(gl / "DragGestureInspector.kt")
blur = read(gl / "AnimatedBlurEffect.kt")
slider = read(kit / "slider/Slider.kt")
checks = {
    "app identity/Android 13 minimum": all(x in gradle for x in ['applicationId = "com.apple.android.music"', 'minSdk = 33']),
    "Release R8 full and resource shrinking": "android.enableR8.fullMode=true" in read(root / "gradle.properties") and "isMinifyEnabled = true" in gradle and "isShrinkResources = true" in gradle,
    "local COUI-Kit module compiled": 'include(":coui-kit")' in read(root / "settings.gradle.kts") and 'implementation(project(":coui-kit"))' in gradle,
    "COUI-Kit has original license plus private module": "MPL" in read(root / "coui-kit/README.NLMUSIC.md") and (root / "coui-kit/LICENSE").is_file(),
    "existing guard remains before material session": "GlassStartupGuard.arm(couiGuardStore(context))" in main and "MusicRuntime.couiBlurReady" in main,
    "plain modern controls separate from runtime shader enablement": "LocalCouiKitControls provides kitControls" in ui and "LocalCouiSpotlightEnabled.current && interactive" in read(kit / "effect/CouiSpotlight.kt"),
    "modern shared components actually called": all(x in widgets for x in ["com.itos.coui.button.Button(", "com.itos.coui.switch.Switch(", "com.itos.coui.slider.Slider(", "com.itos.coui.segmentbutton.SegmentedControl(", "com.itos.coui.layout.Item(", "com.itos.coui.layout.Divider("]),
    "read-only media progress never enables conic shader": "com.itos.coui.progressbar.ProgressBar(" in screens and "showConicLight = false, expandBackgroundOnPress = false" in screens,
    "one row toggle owner with drag forwarding": "onCheckedChange = null" in widgets and "onDragCheckedChange = onCheckedChange" in widgets and "rowModifier.toggleable" in widgets,
    "slider cancellation and user haptic preference": "onValueChangeCancelled = onValueChangeCancelled" in widgets and "onCancelled?.invoke()" in slider and "hapticEnabled = LocalTapHaptics.current" in widgets,
    "no additional backdrop capture in migrated controls": "rememberCouiBackdrop(" not in widgets and "rememberCouiBackdrop(" not in ui,
    "new shader replacement commits before old lease release": cache.index("runtimeShaders[key] = Entry") < cache.index("previous?.let { shared?.release"),
    "menu single-lobe fast path": "QuarterTurn + 1" in read(gl / "LiquidMenuContour.kt") and "firstQuadrantRay" in read(gl / "LiquidMenuContour.kt"),
    "gesture cancellation cleanup and axis ownership": "awaitHorizontalControlGesture" in gesture and gesture.count("if (!ended) onDragCancel()") == 2,
    "animated blur guarded and sticky driver fallback": "allowShader" in blur and "animatedBlurFailed.set(true)" in blur,
    "old capture deferral preserved": "scrollCaptureReady && !activeState.isScrollInProgress" in main and "delay(160L)" in main,
    "old optics knobs retained": all(x in read(root/"glasmio-core/src/main/java/io/github/neoruaa/glasmio/core/GlassTokens.kt") for x in ["blurMultiplier", "chromaticAberration", "dispersionMultiplier", "refractionMultiplier"]),
    "Actions SDK/toolchain packages": all("platforms;android-37.2" in read(root / ".github/workflows" / x) and "build-tools;37.0.0" in read(root / ".github/workflows" / x) for x in ("build.yml", "release.yml", "android-compatibility.yml")),
    "README updated exact fixed prompt": "Glasmio-main.zip、COUI-Kit-main.zip文件中的样式为准" in read(root/"README.md"),
}
for path in (root / "coui-kit/src/main").rglob("*.xml"):
    ElementTree.parse(path)
checks["COUI-Kit resource XML parse"] = True
for label, passed in checks.items(): print(("PASS " if passed else "FAIL ") + label)
assert all(checks.values())
print(f"PASS {len(checks)} source checks (not Android runtime tests)")
