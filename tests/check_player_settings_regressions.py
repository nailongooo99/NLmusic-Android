#!/usr/bin/env python3
"""Source-level checks, not Android compilation or visual/device tests."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(name): return (app / name).read_text(encoding="utf-8")
main, screens, player, full, detail, settings, backup, models = [
    read(x) for x in ("MainActivity.kt", "Screens.kt", "AudioPlayer.kt", "FullPlayer.kt",
                     "MusicDetailApi.kt", "SettingsDetail.kt", "BackupCodec.kt", "MusicModels.kt")]
checks = {
    "upward swipe and horizontal skip": all(x in screens for x in ("dy < -threshold", "expandNow()", "nextNow()", "previousNow()")),
    "cover palette and blur": "sampledColor(bitmap)" in full and "blurArtwork(bitmap)" in full and
        'MusicResourceCache.read(context, "ui", key)' in full,
    "same cover/title elements animate": all(x in full for x in ("cover-size", "cover-x", "title-y", "header-height")),
    "mini bar and full player share a measured cover flight": all(x in main for x in ("PlayerArtworkFlight(", "miniArtworkBounds", "playerArtworkBounds")) and
        all(x in full for x in ("snapshotFlow {", "translationX = centerX", "translationY = centerY")),
    "immersive cover artwork uses album palette and full-screen blur": all(x in full for x in ("sampledColor(bitmap)", "blurArtwork(bitmap)", "Brush.verticalGradient")),
    "actual lyric timing": "TimedLyricSweep(line.words" in full and "word.startMs" in read('TimedLyricSweep.kt') and "word.durationMs" in read('TimedLyricSweep.kt'),
    "five provider cases": all(detail.count("Platform."+p+" ->") >= 2 for p in ("QQ", "NETEASE", "KUGOU", "KUWO", "MIGU")),
    "comment sort and pagination": all(x in full for x in ('true to "热门"', 'false to "最新"', "page++", "data.nextCursor")),
    "four playback modes": all(x in models for x in ("ORDER", "REPEAT_ALL", "REPEAT_ONE", "SHUFFLE")),
    "end-of-track applies mode": "skip(1, automatic = true)" in player,
    "app volume slider remains removed": "setStreamVolume(" not in player and "adjustStreamVolume(" not in player and "player::changeVolume" not in full and "fun changeVolume(" not in player,
    "native backup picker and confirmation": all(x in settings for x in ("ActivityResultContracts.CreateDocument", "ActivityResultContracts.OpenDocument", "确认恢复备份")),
    "bounded and versioned backup": all(x in backup for x in ("MAX_BYTES", "VERSION", "root.getInt", "distinctBy")),
    "no temporary remote URI in backup": 'it.startsWith("content://")' in backup,
    "all settings subroutes": all(x in main for x in ("BackupScreen(", "AboutScreen(", "DisclaimerScreen(", "LicenseScreen(")),
    "detail and search share scroll state": "collection != null -> detailState" in main and "searchActive -> searchState" in main and "enabled = !imeVisible" in main,
    "upstream side glass and reflected backdrop": "rememberSidebarBackgroundExtensionBackdrop(" in main and "NavigationGlassMaterial.RegularLarge" in screens,
    "live original declaration": "https://www.nailong.link/nlmusic/mzsm.md" in settings and "PolicyDocumentScreen(\"免责声明\", DISCLAIMER_URL" in settings and "SafeNet.read(documentUrl," in settings,
    "markdown parser plugins": all(x in settings for x in ("TablePlugin.create", "TaskListPlugin.create", "StrikethroughPlugin.create", "ImagesPlugin.create")),
}
for name, ok in checks.items():
    print(("PASS" if ok else "FAIL"), name)
assert all(checks.values())
print(f"{len(checks)} focused source assertions passed.")
