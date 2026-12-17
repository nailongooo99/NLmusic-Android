"""Offline source-contract checks; compilation and device tests remain separate."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
read = lambda path: (root / path).read_text(encoding="utf-8")
app = read("app/build.gradle.kts")
props = read("gradle.properties")
ui = read("app/src/main/java/com/apple/android/music/ColorOsUi.kt")
widgets = read("app/src/main/java/com/apple/android/music/ColorOsWidgets.kt")
main = read("app/src/main/java/com/apple/android/music/MainActivity.kt")
flow = read(".github/workflows/build.yml")
glass = "glasmio-glass/src/main/java/io/github/neoruaa/glasmio/glass/"
morph, surface = read(glass + "GlassMorphRenderer.kt"), read(glass + "GlassSurface.kt")
opaque_guard = "if (!appearance.chromaticAberration && !appearance.usesBackdrop) {"
# Verify the compatibility escape paths execute before native material setup,
# not merely that the preference or condition is mentioned somewhere.
morph_flat = morph.partition(opaque_guard)[2].partition("val customOptics")[0]
surface_flat = surface.partition(opaque_guard)[2].partition("val recipe = NavigationMaterialRecipe.resolve")[0]
# AndroidX Compose 1.13 promotes these legacy platform Paint/Canvas APIs to errors.
# Direct android.graphics.Paint/Canvas aliases remain legal; reject only old Compose APIs.
android_sources = [
    path for module in [root / "app", *root.glob("glasmio-*")]
    for path in (module / "src").rglob("*")
    if path.is_file() and path.suffix in (".kt", ".java")
]
obsolete_graphics = re.compile(
    r"\basFrameworkPaint\s*\(|\bandroidx\.compose\.ui\.graphics\.(?:NativeCanvas|NativePaint)\b"
)
obsolete_graphics_files = [
    str(path.relative_to(root)) for path in android_sources
    if obsolete_graphics.search(path.read_text(encoding="utf-8"))
]
# assertExists/assertDoesNotExist are SemanticsNodeInteraction member methods,
# not top-level extensions, so importing either from ui.test breaks AndroidTest compilation.
invalid_test_member_import = re.compile(
    r"^\s*import\s+androidx\.compose\.ui\.test\.(?:assertExists|assertDoesNotExist)\b",
    re.MULTILINE,
)
invalid_test_import_files = [
    str(path.relative_to(root)) for path in android_sources
    if path.suffix == ".kt" and invalid_test_member_import.search(path.read_text(encoding="utf-8"))
]
paint_sources = [
    read(glass + name) for name in (
        "NavigationDropShadow.kt",
        "render/highlight/HighlightModifier.kt",
        "render/shadow/InnerShadowModifier.kt",
    )
]
bottom_bar = read("glasmio-ui/src/main/java/io/github/neoruaa/glasmio/ui/GlassBottomBar.kt")
tab_renderer = bottom_bar.partition("private fun <T> NavigationTabContent(")[2].partition("private fun Modifier.navigationTabIconPadding")[0]
trailing_bar = read("glasmio-scaffold/src/main/java/io/github/neoruaa/glasmio/scaffold/GlasmioFloatingSearch.kt")
smoke = read("app/src/androidTest/java/com/apple/android/music/DualThemeSmokeTest.kt")
checks = {
    "application identity, Android 13 and R8 Full": all(s in app for s in (
        'applicationId = "com.apple.android.music"', "minSdk = 33",
        "isMinifyEnabled = true", "isShrinkResources = true")) and
        "android.enableR8.fullMode=true" in props,
    "Glasmio 0.1.7 sources and SFCompose static catalog": "VERSION_NAME=0.1.7" in props
        and "sfComposeVersion = \"0.1.2\"" in read("glasmio-icons/build.gradle.kts")
        and (root / "scripts/package_sfcompose.py").is_file()
        and bool(list((root / "glasmio-glass/src/test").rglob("GlassDiffusionTest.kt"))),
    "COUI 2.3.0 and a single pinned MaterialKolor 6.1.0 engine": all(
        f'io.github.suqi8.coui.kmp:coui-{name}-android:2.3.0' in app
        for name in ("ui", "preference", "icons", "blur"))
        and "material-color-utilities-jvm:6.1.0" in app
        and "material-kolor-core-android:6.1.0" in app
        and "com.materialkolor:material-kolor-android:6.1.0" not in app
        and '"material-kolor-core-android",' in app
        and "com/materialkolor/dynamiccolor/DynamicScheme.class" in app
        and "coui.all { it.version == \"2.3.0\" }" in app,
    "MaterialKolor preflight rejects unresolved and duplicate or missing binaries, tests KTX": all(
        item in app for item in (
            "filterIsInstance<UnresolvedDependencyResult>()", "check(unresolved.isEmpty())",
            'for (configurationName in listOf("releaseCompileClasspath", "releaseRuntimeClasspath"))',
            'for (transformed in listOf(false, true))', "missing.isEmpty() && duplicates.isEmpty() && hasColorExtensions",
            'it.startsWith("com/materialkolor/ktx/")', "dependsOn(materialKolorPreflight)"))
        and all(item in read("app/src/test/java/com/apple/android/music/MaterialKolorAbiTest.kt")
                for item in ("seed.toHct()", "hct.toColor()", "seed.blend(", "seed.darken(", "seed.lighten(")),
    "COUI records once and uses native draw-time glow": "layerBackdrop(backdrop)" in ui
        and "layerBackdrop(backdrop).graphicsLayer()" not in ui
        and "scrollOffsetPx = { scroll.state.glowScrollOffsetPx }" in ui
        and "captureBackdrop && LocalCouiBlurEnabled.current && isRuntimeShaderSupported()" in ui,
    "popup and panel backdrop routed together": ui.count("LocalPanelMaterialBlur provides popupBlur") >= 2,
    "new diffusion mapping retains user-controlled effects": all(s in main for s in (
        "glassDiffusion =", "glassClarityLevel", "glassChromaticAberration", "refractionMultiplier", "dispersionMultiplier")),
    "optics disabled: native sampling bypassed in both morph and lens": (
        "user.settings.glassChromaticAberration &&" in main
        and opaque_guard in morph and opaque_guard in surface
        and "return@with" in morph_flat and "drawRect(tint.copy(alpha = 1f)" in morph_flat
        and "backdrop = emptyBackdrop()" in surface_flat and "effects = {}" in surface_flat
        and "highlight = null, shadow = null" in surface_flat
        and "drawRect(containerColor.copy(alpha = 1f))" in surface_flat
        and "return navigationLensSourceDropShadow" in surface_flat),
    "Compose 1.13 Android graphics APIs (no obsolete Paint/Canvas calls): " + str(obsolete_graphics_files):
        bool(android_sources) and not obsolete_graphics_files and all(
            "import androidx.compose.ui.graphics.nativePaint" in source
            and source.count(".nativePaint") >= 3  # import plus the two migrated accesses
            for source in paint_sources),
    "legacy three-mode navigation contract is defined and consumed by the actual renderer": (
        "enum class NavigationTabDisplayMode { ICON_AND_TEXT, ICON_ONLY, TEXT_ONLY }" in bottom_bar
        and "val LocalNavigationTabDisplayMode = staticCompositionLocalOf { NavigationTabDisplayMode.ICON_AND_TEXT }" in bottom_bar
        and all(item in tab_renderer for item in (
            "val displayMode = LocalNavigationTabDisplayMode.current",
            "if (displayMode != NavigationTabDisplayMode.TEXT_ONLY) GlasmioBadgedBox(",
            "if (displayMode != NavigationTabDisplayMode.ICON_ONLY) Text(",
            "val textAlpha = if (textOnly) iconAlpha else labelAlpha",
            "if (textOnly && selected) colors.accent else colors.content",
            "if (textOnly) IosTypography.subheadline.copy(fontSize = 13.sp)"))
        and "val labelDisplayMode = LocalNavigationTabDisplayMode.current" in trailing_bar
        and "if (labelDisplayMode == NavigationTabDisplayMode.TEXT_ONLY)" in trailing_bar
        and main.count("LocalNavigationTabDisplayMode provides") == 4
        and main.count('"仅图标" -> NavigationTabDisplayMode.ICON_ONLY') == 2
        and main.count('"仅文本" -> NavigationTabDisplayMode.TEXT_ONLY') == 2
        and main.count("LocalNavigationTabDisplayMode provides NavigationTabDisplayMode.ICON_ONLY") == 2
        and "iosNavigationDisplayModesKeepTheOriginalPreferenceBehavior" in smoke
        and "assertDoesNotExist()" in smoke),
    "Compose test node assertions use member methods without invalid imports: " + str(invalid_test_import_files):
        not invalid_test_import_files
        and smoke.count(".assertExists()") >= 8
        and smoke.count(".assertDoesNotExist()") >= 2,
    "shared slider sanitizes invalid ranges and retains cancellation": all(s in widgets for s in (
        "valueRange.start.isFinite()", "valueRange.endInclusive.isFinite()", "safeValue",
        "enabled && validRange", "onValueChangeCancelled = onValueChangeCancelled")),
    "automated debug and device smoke compilation gate": "tests/check_dual_theme_2026_12.py" in flow
        and ":app:assembleDebugAndroidTest" in flow
        and (root / "app/src/androidTest/java/com/apple/android/music/DualThemeSmokeTest.kt").is_file(),
    "fixed README prompt": all(s in read("README.md") for s in (
        "请严格按照我的要求进行生成/修复", "Glasmio-main.zip", "coui-coui17.zip", "R8 Full")),
}
for name, passed in checks.items():
    print(("PASS " if passed else "FAIL ") + name)
assert all(checks.values()), "Dual-theme migration contracts failed"
print(f"{len(checks)} migration source contracts passed (not an Android build or FPS measurement)")
