from pathlib import Path
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(name): return (app / name).read_text(encoding="utf-8")
model,main,ui,player,full,accounts,brush = map(read, [
    "MusicModels.kt","MainActivity.kt","Screens.kt","AudioPlayer.kt",
    "FullPlayer.kt","MusicAccounts.kt","ArtistBrushScreens.kt"])
checks = {
    "desktop lock default": "locked: Boolean = true" in model and 'boolPreference("desktopLyric.locked", true)' in model,
    "single migration marker": 'experimental_ios_style_migrated_v24' in model and 'UiStyleMigrationPolicy.resolve(current, migrated)' in model,
    "shared daily platform": "val dailyPlatform = platform" in main and "onDailyPlatform" not in ui,
    "same actual card shape": all(x in ui for x in ["clip(cardShape)", "edgeToEdge = true", "CardDefaults.CornerRadius"]),
    "independent account slots": all(x in accounts for x in ["AccountArchivePolicy.plan", "inactive_accounts", "switchAccount", "removeSavedAccount"]),
    "encrypted rollback and persistence": "inactive.putAll(oldInactive)" in accounts and "AES/GCM/NoPadding" in accounts and "editor.commit()" in accounts,
    "account switch invalidation": "invalidateAccountPlayback" in read("MusicRuntime.kt") and "primaryAccountRevision" in player,
    "login methods inside dialog": "AccountLoginMethodSelector" in accounts and "methodSelector()" in accounts,
    "brush second candidate": "queue.getOrNull(index + 2)" in player and "BrushPreloadPolicy.allow" in player and "secondPreloadJob?.cancel()" in player,
    "brush original labels removed": "上下滑动切歌" not in brush and "PlayerDownloadAction" in brush,
    "direct speed download and favorite": all(x in read("player/immersive/ImmersivePlayerScreen.kt") for x in ["PlayerDownloadAction(", "PlaybackSpeedDialog(", "user.addFavorite(favoriteSong)"]),
    "landscape restore and sleep": all(x in full for x in ["恢复播放控件", "返回沉浸式封面", "睡眠定时", "ImmersiveSeekControls(", "ImmersiveTransport("]),
    "queue contrast palette": "PlaybackSegmentPalette" in full and "LocalPlaybackSegmentColors" in read("ColorOsWidgets.kt"),
    "scroll material deferral": "scrollCaptureReady && !activeState.isScrollInProgress" in main and "delay(160L)" in main,
    "optics switch controls effective enablement": "user.settings.glassChromaticAberration &&" in main and
        all("!appearance.chromaticAberration && !appearance.usesBackdrop" in p.read_text()
            for p in (root / "glasmio-glass/src/main/java/io/github/neoruaa/glasmio/glass").glob("Glass*Renderer.kt")
            if p.name == "GlassMorphRenderer.kt") and
        "!appearance.chromaticAberration && !appearance.usesBackdrop" in
            (root / "glasmio-glass/src/main/java/io/github/neoruaa/glasmio/glass/GlassSurface.kt").read_text(),
    "search promotion handoff": all(x in player for x in ["searchPromotionTrack", "finishSearchPromotion", "animatePromotion"]) and "push.animateTo" in ui,
    "R8 Full retained": "android.enableR8.fullMode=true" in (root / "gradle.properties").read_text(),
}
for label, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + label)
assert all(checks.values())
print(f"PASS {len(checks)} integration wiring checks (not Android runtime tests)")
