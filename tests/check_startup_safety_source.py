#!/usr/bin/env python3
"""Structural checks for crash paths that require Android at runtime to exercise."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/apple/android/music"
anim = (src / "NailongLaunchAnimation.kt").read_text()
main = (src / "MainActivity.kt").read_text()
models = (src / "MusicModels.kt").read_text()
screens = (src / "Screens.kt").read_text()
checks = {
    "intro never creates a radial shader until both dimensions are valid":
        "val radius = LaunchAnimationMath.gradientRadius(rootSize.width, rootSize.height)" in anim and
        "if (!colorOs && radius != null) {" in anim and anim.index("if (!colorOs && radius != null) {") < anim.index("Brush.radialGradient("),
    "intro can be skipped and completion does not get trapped by ordinary exceptions":
        ".clickable(interactionSource = interaction, indication = null) { handoff(1f); finish() }" in anim and
        "catch (error: Exception)" in anim and "if (coroutineContext.isActive) finish()" in anim,
    "correctly maps window bounds to overlay local coordinates":
        "coordinates.boundsInRoot().topLeft" in anim and "target?.center?.minus(rootOrigin)" in anim and
        "coordinates.localToRoot(" in screens,
    "glass is opt-in on both new installs and the first upgraded launch":
        'liquidGlassEnabled: Boolean = false' in models and
        'glass_safety_v2_migrated' in models and
        'putBoolean("liquidGlassEnabled", false)' in models,
    "legacy installs use the fixed brand animation with the safety guard":
        'launchAnimation: String = "Nailong Music"' in models and
        'launch_animation_nailong_v1_migrated' in models and
        'putString("launchAnimation", "Nailong Music")' in models and
        'GlasmioCascadeChoiceRow("开屏动画效果"' not in screens,
    "first frame renders before Player and Glasmio initialization":
        "if (!plainFrameShown)" in main and
        main.index("if (!plainFrameShown)") < main.index("MusicRuntime.player(context.applicationContext)") and
        "syncExistingPlayerVolume()" not in main and
        "MusicRuntime.player(" not in main[main.index("override fun onStart()"):main.index("override fun onResume()")],
    "the independent guard arms before Compose, then finishes after the first screen":
        "bootPending = AppStartupGuard.begin(glassStore)" in main and
        main.index("bootPending = AppStartupGuard.begin(glassStore)") < main.index("setContent {") and
        "introCompleted" in main and "onFirstScreenReady = { introCompleted = true }" in main and
        "if (bootPending && AppStartupGuard.finish(glassStore))" in main,
    "startup fallback disables the custom animation and glass":
        "!MusicRuntime.startupCompatibilityFallback && (colorOsStyle || !MusicRuntime.glassCompatibilityFallback)" in main and
        "GlassStartupGuard.recoverOnLaunch(glassStore) || MusicRuntime.startupCompatibilityFallback" in main and
        "isEnabled = !MusicRuntime.startupCompatibilityFallback" in screens,
    "repeated safe-mode failures show a separate emergency screen":
        "MusicRuntime.startupEmergencyMode = AppStartupGuard.isEmergency(glassStore)" in main and
        "if (MusicRuntime.startupEmergencyMode && !tryCompatibleUi)" in main and
        "尝试进入兼容界面" in main and
        "EMERGENCY_LOCK" in (src / "AppStartupGuard.kt").read_text(),
    "startup helpers tolerate malformed update/announcement preferences":
        'runCatching { prefs.getString("last_verified_version", null) }.getOrNull()' in
            (src / "UpdateManager.kt").read_text() and
        'runCatching { store.getString("readHash", "") }.getOrNull()' in
            (src / "Announcement.kt").read_text(),
    "previous player state is restored only after asynchronous data load":
        "LaunchedEffect(player, user, user.dataLoaded, introCompleted)" in main and
        "if (user.dataLoaded && introCompleted)" in main and
        "player.restoreLastTrack(user.recent.firstOrNull())" in main and
        "val (savedTrack, savedQueue, savedShuffle) = withContext(Dispatchers.IO)" in (src / "AudioPlayer.kt").read_text(),
    "no zero-radius record-artwork shader":
        "if (radius <= 0f || !radius.isFinite()) return@Canvas" in screens,
}
for name, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + name)
assert all(checks.values()), "One or more crash regression guards were removed"
print(f"{len(checks)} source-safety checks passed (Android hardware still requires device verification)")
