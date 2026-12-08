#!/usr/bin/env python3
"""Offline structural checks for the requested project, NOT an Android build or emulator test."""
from __future__ import annotations

import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
APP = ROOT / "app"
PACKAGE = APP / "src/main/java/com/apple/android/music"
tests = 0

def check(message: str, ok: bool) -> None:
    global tests
    tests += 1
    if not ok:
        raise AssertionError(message)
    print(f"  PASS {message}")

def kt_balanced(src: str) -> bool:
    stack = []
    i = 0
    state = "normal"
    depth = 0
    pairs = {'}':'{', ')':'(', ']':'['}
    while i < len(src):
        token = src[i:i+3]
        c = src[i]
        next2 = src[i:i+2]
        if state == "normal":
            if token == '"""':
                state = "triple"; i += 3; continue
            if next2 == '//':
                state = "line"; i += 2; continue
            if next2 == '/*':
                state = "block"; depth = 1; i += 2; continue
            if c == '"':
                state = "double"; i += 1; continue
            if c == "'":
                state = "single"; i += 1; continue
            if c in '({[': stack.append(c)
            elif c in ')}]':
                if not stack or stack.pop() != pairs[c]: return False
        elif state == "line":
            if c == '\n': state = "normal"
        elif state == "block":
            if next2 == '/*': depth += 1; i += 2; continue
            if next2 == '*/':
                depth -= 1; i += 2
                if depth == 0: state = "normal"
                continue
        elif state == "double":
            if c == '\\': i += 2; continue
            if c == '"': state = "normal"
        elif state == "single":
            if c == '\\': i += 2; continue
            if c == "'": state = "normal"
        elif state == "triple":
            if token == '"""': state = "normal"; i += 3; continue
        i += 1
    return not stack and state in ("normal", "line")

manifest = (APP/"src/main/AndroidManifest.xml")
ET.parse(manifest)
check("Manifest XML is well-formed", True)
for p in (APP/"src/main/res").rglob("*.xml"):
    ET.parse(p)
check("All app resources are valid XML", True)
manifest_src = manifest.read_text()
gradle_src = (APP/"build.gradle.kts").read_text()
check("Package ID com.apple.android.music", 'applicationId = "com.apple.android.music"' in gradle_src)
check("Version 3.5", 'versionName = "3.5"' in gradle_src and 'versionCode = 8' in gradle_src)
check("minSdk 33", "minSdk = 33" in gradle_src)
check("Network permission", "android.permission.INTERNET" in manifest_src)
check("LX UserApi HTTP media transport allowed", 'usesCleartextTraffic="true"' in manifest_src)
check("Root includes app module", 'include(":app")' in (ROOT/"settings.gradle.kts").read_text())
check("Both reference codebases retained", (ROOT/"glasmio-ui/src/main").is_dir()
    and (ROOT/"reference/lx-music-mobile/src/utils/musicSdk").is_dir())
check("Original Glasmio and LX license files retained", (ROOT/"LICENSE").exists()
    and (ROOT/"reference/lx-music-mobile/LICENSE").exists())
files = list(PACKAGE.glob("*.kt"))
check("Core app source files", len(files) >= 11)
for p in files:
    check("Kotlin basic lexical balance: "+p.name, kt_balanced(p.read_text()))
screens = (PACKAGE/"Screens.kt").read_text()
main = (PACKAGE/"MainActivity.kt").read_text()
models = (PACKAGE/"MusicModels.kt").read_text()
remote = (PACKAGE/"RemoteSources.kt").read_text()
check("Three main screens and collection detail", all(x in screens for x in
    ("fun HomeScreen(","fun CollectionScreen(","fun MineScreen(","fun SettingsScreen(")))
check("All five music providers", all(x in models for x in
    ('QQ("tx"', 'NETEASE("wy"', 'KUGOU("kg"', 'KUWO("kw"', 'MIGU("mg"')))
check("All requested playlist sorting options", all(x in models for x in
    ('RECOMMEND("推荐")', 'HOT("最热")', 'NEW("最新")', 'COLLECT("热藏")', 'RISE("飙升")')))
check("Adaptive search/navigation and scroll", all(x in main for x in
    ("AppFloatingSearch", "GlasmioNavigationBarWithTrailingItem", "AppPinnedPage",
     "rememberGlasmioHeaderCollapse", "rememberGlasmioHeaderScrollEdge")))
check("Liquid Glass default opt-in with existing GPU recovery guard",
    'val liquidGlassEnabled: Boolean = false' in models
    and 'glass_safety_v2_migrated' in models
    and 'reduceTransparency = !liquidGlassEnabled' in main)
guard = (PACKAGE/"GlassStartupGuard.kt").read_text()
check("Interrupted glass session triggers persistent compat recovery",
    'glass_trial_incomplete' in guard and 'glass_compatibility_lock' in guard
    and 'GlassStartupGuard.recoverOnLaunch(glassStore)' in main
    and 'MusicRuntime.glassCompatibilityFallback' in main
    and 'GlassStartupGuard.finishNormalSession(glassStore)' in main
    and 'user.acknowledgeGlassTrial()' not in main)
check("Opaque Glasmio fallback skips GPU backdrop recording",
    'GlasmioBackdropProvider(emptyBackdrop())' in main
    and 'if (liquidGlassEnabled) {' in main
    and 'reduceTransparency = !liquidGlassEnabled' in main)
check("Background staging never automatically retries locked glass",
    'user.dataLoaded && introCompleted && updater.gate is VersionGate.Ready' in main
    and 'MusicRuntime.isForeground' in main
    and 'glassRetryTimedOut' not in main)
check("Backdrop host uses uniform-fill Glasmio capture",
    'GlasmioBackdropHost(' in main and 'sampledColor = canvasColor' in main)
check("Page sampled separately from glass navigation/search/player",
    'Box(Modifier.fillMaxSize().nestedScroll(navScroll.nestedScrollConnection))' in main
    and 'Modifier.matchParentSize().then(' in main
    and main.count('Modifier.glassBackdropSource(backdropLayer)') == 1
    and main.index('Modifier.glassBackdropSource(backdropLayer)') < main.index('GlasmioNavigationBarWithTrailingItem(')
    < main.index('MiniPlayer(player, compact, onExpand'))
check("Glass setting is presented in the original Glasmio preferences",
    'AppSwitchPreference(title = { Text("液态玻璃折射（实验性）") }' in screens
    and 's.copy(liquidGlassEnabled = it)' in screens)
check("Built-in source index URL", 'https://www.nailong.link/nlmusic/yinyuan.md' in remote)
check("Cloud JS scripts not displayed in user screens", "yinyuan.md" not in screens
    and 'GlasmioListRow("云端音源"' not in screens)
check("LX v2 source JS bridge present and cloud source enabled", 
    (APP/"src/main/assets/lx-user-api-bridge.js").is_file()
    and (PACKAGE/"UserApiEngine.kt").is_file()
    and "mode.groups(custom.isNotEmpty())" in (PACKAGE/"UserApiEngine.kt").read_text())
full_player = (PACKAGE/"FullPlayer.kt").read_text()
check("Full player uses original Glasmio UI", "fun FullPlayerSheet(" in full_player
    and all(token in full_player for token in ("GlasmioBackdropHost(", "AppSlider(", "AppIconButton(", "AppSegmentedControl(")))
check("No music links opened in external browsers", "ACTION_VIEW" not in main and "onOpenOfficial" not in screens)
updater = (PACKAGE/"UpdateManager.kt").read_text()
check("Mandatory version gate and HTTPS server version", "VersionGate.Required" in updater
    and "https://www.nailong.link/nlmusic/banbenhao.md" in updater)
check("Release JSON parse, multiple channels and SHA256", all(x in updater for x in
    ('gengxindizhi.json', 'channels', 'sha256', 'isValidReleaseApk')))
check("APK save to Android13+ scoped Downloads", "MediaStore.Downloads.RELATIVE_PATH" in updater
    and "Download" in updater and "canRequestPackageInstalls" in updater)
check("System installer permission", "android.permission.REQUEST_INSTALL_PACKAGES" in manifest_src)
check("Source-specific metadata/cryptographic adapters", all((PACKAGE/name).is_file() for name in
    ("MusicCatalogAdapters.kt", "MusicSignatures.kt")))
check("SHA1 QQ signature OOB handled", "hash.getOrNull(it)" in (PACKAGE/"MusicSignatures.kt").read_text())
check("Server setup instructions provided", (ROOT/"docs/UPDATE_SERVER_EXAMPLE.md").is_file())
readme=(ROOT/"README.md").read_text()
check("README contains updated original required sentence", "软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip" in readme
    and "禁止修改其他任何代码！。" in readme)
check("Beginner development guide exists", (ROOT/"docs/NAILONG_DEVELOPMENT.md").is_file())
print(f"\n{tests} offline structural assertions passed.")
print("NOTE: This script does not build the Android APK, test SDK APIs, or validate live metadata endpoints.")
