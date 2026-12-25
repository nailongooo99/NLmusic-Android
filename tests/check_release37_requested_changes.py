#!/usr/bin/env python3
"""Release37 request wiring and regression checks, not Android runtime tests."""
from pathlib import Path
from ui_resource_source import resolve_static_ui
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(name):
    return resolve_static_ui((app / name).read_text(encoding="utf-8"))
def check(label, condition):
    if not condition:
        raise AssertionError(label)
    print("PASS " + label)
accounts = read("MusicAccounts.kt")
bili = read("BilibiliProvider.kt")
check("Bilibili account entry and verified local storage",
    all(x in accounts for x in ("BilibiliAccountDialog", 'AppListRow("哔哩哔哩"', "BilibiliProvider.initialize")) and
    "BilibiliSessionStorage" in bili and "AndroidKeyStore" in read("BilibiliSessionStorage.kt") and
    "noBackupFilesDir" in read("BilibiliSessionStorage.kt"))
q = read("QishuiProvider.kt")
check("Qishui authorized grant tier selection",
    all(x in q for x in ("video_model_info", "url_player_info", "QishuiDirectQuality.select")))
check("Search lyric neighbors", "LyricSearchContext.around" in read("SearchLyricSnippet.kt")
    and "hit - 1" in read("LyricSearchContext.kt") and "hit + 2" in read("LyricSearchContext.kt"))
full = read("FullPlayer.kt")
cover = read("player/immersive/ImmersivePlayerScreen.kt")
check("MV feature removed; audio paths retained",
    not (app / "PlayerMvBackdrop.kt").exists()
    and all(x not in full + cover for x in ("PlayerMvBackdrop", "mvOnly", "PlayerMvAction"))
    and "audioOnly = true" in read("SongDownloads.kt"))
usage, chart = read("NetworkUsage.kt"), read("DailyTrafficChart.kt")
check("Toolbar refresh and channel-separated seven-day chart",
    "networkUsageRefresh++" in read("MainActivity.kt") and "LaunchedEffect(refreshRequest)" in usage
    and "DailyChannelTraffic(w, m)" in usage and "point.wifi to wifiColor" in chart
    and "point.mobile to mobileColor" in chart and "不可读取" in chart)
screens = read("Screens.kt")
check("Long press quick actions", "SongQuickActions(" in screens and "CollectionQuickRow(" in screens
    and "onLongClick" in read("LibraryQuickActions.kt") and "queueSearchNext" in read("LibraryQuickActions.kt"))
check("Account avatar preference", "avatarChoice" in accounts and "avatarProfiles()" in accounts
    and "BilibiliProvider.accountProfile" in accounts)
check("Draggable alphabet index", "detectVerticalDragGestures(" in read("PlaylistIndexAndReorder.kt")
    and "jumpJob?.cancel()" in read("PlaylistIndexAndReorder.kt"))
check("Audio effects shortcut in both players", "音效设置" in full and "音效设置" in cover
    and "音频音效系统" in read("VendorAudioEffects.kt"))
check("Five minute foreground policy visibility", "delay(300_000L)" in read("SettingsDetail.kt")
    and "if (!foreground) statisticsVisible = false" in read("SettingsDetail.kt"))
check("Audition section after favorites", screens.index('item(key = "favorite-heading")') < screens.index('item(key = "recent-heading")'))
check("Seven-platform coverage remains explicit", '"bili"' in
    (root / "app/src/test/java/com/apple/android/music/MusicCatalogTest.kt").read_text())
print("PASS Release37 requested source wiring.")
