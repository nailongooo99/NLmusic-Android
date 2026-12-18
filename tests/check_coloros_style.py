#!/usr/bin/env python3
"""Source wiring checks for the optional COUI 17 visual style; not a device UI test."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
models = (app / "MusicModels.kt").read_text(encoding="utf-8")
settings = (app / "Screens.kt").read_text(encoding="utf-8")
main = (app / "MainActivity.kt").read_text(encoding="utf-8")
ui = (app / "ColorOsUi.kt").read_text(encoding="utf-8")
player = (app / "FullPlayer.kt").read_text(encoding="utf-8")
gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
updater = (app / "UpdateManager.kt").read_text(encoding="utf-8")
readme = (root / "README.md").read_text(encoding="utf-8")

theme_group = settings[settings.index('AppPreferenceGroupTitle("主题设置")'):]
coloros_branch_start = main.index("if (colorOsStyle) {")
coloros_branch_end = main.index("} else {\n            GlasmioTheme(", coloros_branch_start)
coloros_root = main[coloros_branch_start:coloros_branch_end]

checks = {
    "two UI styles are persisted and allowlisted":
        'uiStyle: String = "ColorOS流体"' in models
        and 'stringPreference("uiStyle", "ColorOS流体")' in models
        and 'putString("uiStyle", next.uiStyle' in models
        and '"ColorOS流体"' in models,
    "UI style selector precedes theme color":
        theme_group.index('GlasmioCascadeChoiceRow("UI样式"')
        < theme_group.index('GlasmioCascadeChoiceRow("主题颜色"')
        and 'ColorOsChoice(title, value, choices, onSelect)' in settings,
    "COUI scaffold, large top bar, and top bar blur are wired":
        all(token in ui for token in (
            "ColorOsRootScaffold", "TopAppBar(", "COUIScrollBehavior()", "ColorOsNeutralTopGlow(",
        )),
    "COUI floating tabs and expandable search are wired":
        all(token in ui for token in (
            "FloatingNavigationBar(", "FloatingNavigationBarItem(", "FloatingNavigationBarAccessory(",
            "SearchBar(", "InputField(", "CancelButton(",
        )),
    "COUI dropdowns cover settings and platform selection":
        "OverlayDropdownPreference(" in ui
        and "OverlayIconDropdownMenu(" in settings
        and "onSelectedIndexChange" in ui,
    "ColorOS root uses only an empty legacy backdrop provider":
        "GlasmioTheme(" not in coloros_root
        and "GlasmioBackdropProvider(" not in coloros_root
        and "GlasmioBackdropHost(" not in coloros_root
        and "ColorOsRootScaffold" in coloros_root,
    "ColorOS host supplies inert Glasmio locals without enabling glass":
        "LocalGlassAppearance provides GlassAppearance(" in ui
        and "liquidGlassEnabled = false" in ui
        and "reduceTransparency = true" in ui
        and "LocalGlassBackdrop provides inertBackdrop" in ui
        and "LocalBlurBackdrop provides inertBackdrop" in ui
        and "val inertBackdrop = emptyBackdrop()" in ui,
    "ColorOS avoids Glasmio backdrop capture and album blur":
        'val backdropLayer = if (colorOsStyle) null else rememberLayerBackdrop()' in main
        and "rememberLayerBackdrop()" in ui
        and "if (bitmap != null && !colorOsStyle)" in player
        and "playerContent(emptyBackdrop())" in player,
    "ColorOS theme branch is selectable from pinned app pages":
        "AppPinnedPage(" in main and "ColorOsPinnedPage(" in ui
        and "ColorOsBottomChrome(" in main and "ColorOsFloatingNavigationBar(" in ui
        and "ColorOsNavigationRail(" in main,
    "COUI mini player morphs with scroll and uses the COUI progress component":
        "collapseProgress = compactProgress.value" in main
        and "ColorOsMiniPlayer(" in settings
        and "IntentSlider(" in settings
        and "COUITheme.colorScheme.divider" in settings,
    "floating search accessory and capsule share a centered 56dp layout":
        "BoxWithConstraints(modifier, contentAlignment = Alignment.Center)" in ui
        and "FloatingNavigationBarDefaults.ItemMaxWidth * 4" in ui
        and "horizontalOutSidePadding = 0.dp" in ui
        and "Modifier.size(FloatingNavigationBarDefaults.ExpansionSlotSize)" in ui
        and "ColorOsBottomChrome(" in main and "val reserved = (slot + gap) * shrink" in ui,
    "navigation display setting is passed to COUI portrait and landscape bars":
        main.count("labelMode = user.settings.floatingBarLabelMode") >= 4
        and 'label = if (labelMode == "仅图标") "" else label' in ui
        and 'if (labelMode == "仅文本") NavigationRailDisplayMode.TextOnly' in ui,
    "COUI dark and light colors, native material edges and dialogs are routed":
        'ColorSchemeMode.Dark' in ui and 'ColorSchemeMode.Light' in ui
        and 'Box(Modifier.fillMaxWidth().border(1.dp, outlineColor, outlineShape)' in (app / "ColorOsWidgets.kt").read_text(encoding="utf-8")
        and 'modifier.border(1.dp, borderColor' not in (app / "ColorOsWidgets.kt").read_text(encoding="utf-8")
        and 'materialStroke = false' in (app / "ColorOsWidgets.kt").read_text(encoding="utf-8")
        and "DialogButtonBarDefaults.recommendedButtonColors()" in (app / "ColorOsWidgets.kt").read_text(encoding="utf-8")
        and 'ColorOsStatusBanner(' in main,
    "COUI Android dependencies match the uploaded 2.1.0 source":
        all(f'implementation("io.github.suqi8.coui.kmp:{name}-android:2.1.0")' in gradle
            for name in ("coui-ui", "coui-preference", "coui-icons", "coui-blur")),
    "version and update endpoint are 3.1 and aaabanbenhao.md":
        'versionName = "3.1"' in gradle and 'versionCode = 4' in gradle
        and "https://www.nailong.link/nlmusic/aaabanbenhao.md" in updater,
    "README includes the exact Glasmio and COUI prompt":
        "软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip"
        in readme and "coui-coui17.zip（ https://github.com/suqi8/coui  项目源码）"
        in readme,
}

for name, passed in checks.items():
    print(("PASS " if passed else "FAIL ") + name)

assert all(checks.values()), "ColorOS 17 style wiring check failed"
print(f"{len(checks)} COUI style wiring checks passed; Compose rendering still requires Android build/device validation.")
