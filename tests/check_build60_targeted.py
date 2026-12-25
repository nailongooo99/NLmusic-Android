"""Source integration checks; not an Android compiler or real-device test."""
from pathlib import Path
from ui_resource_source import resolve_static_ui
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
base = root / "app/src/main/java/com/apple/android/music"
def read(name): return (base / name).read_text()

models, dialog = read("MusicModels.kt"), read("DesktopLyricsSettings.kt")
qr, back, main = read("SupportNLMusicCard.kt"), read("NLBackHandler.kt"), read("MainActivity.kt")
vip, adapter = read("KugouVipWelfare.kt"), read("KugouAccountAdapter.kt")
push, service = read("LyricPush.kt"), read("MediaPlaybackService.kt")
screen, search = read("Screens.kt"), read("ColorOsUi.kt")
manifest = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
checks = {
    "offset writes are atomic and awaited": "suspend fun setLyricOffset" in models and ".commit()" in models.split("suspend fun setLyricOffset")[1].split("private val loadScope")[0] and "Dispatchers.IO" in models,
    "offset write uses verified recording identity and rejects restore race": "LyricOffsetLookup.exactKey" in models and "libraryMutationMutex.withLock" in models and "verifiedRecording" in models,
    "dialog freezes target and prevents false success": "val target = remember { song }" in dialog and "!user.setLyricOffset" in dialog and "时间偏移保存失败" in dialog,
    "offset invalidates rendering and active media session": "lyricOffsetRevision++" in models and "MediaPlaybackService.notifyPlayerChanged()" in models and "user.lyricOffsetGeneration" in service,
    "QR app-private atomic cache and bounded response": "AtomicFile" in qr and "context.filesDir" in qr and "MAX_BYTES" in qr and "cache.failWrite" in qr,
    "QR only replaces decoded success and uses no redirect": "decode(bytes) ?: return null" in qr and "instanceFollowRedirects = false" in qr and "cached ?: value.bitmap" in qr,
    "QR reconnect, validated-route wake, nonvalidated regional fallback": "network != previousNetwork" in qr and "NET_CAPABILITY_VALIDATED" in qr and "NET_CAPABILITY_INTERNET" in qr,
    "VIP uses first-party authenticated endpoint": all(part in adapter for part in ("/youth/v1/activity/get_month_vip_record", "/youth/v1/recharge/receive_vip_listen_song", "/youth/v1/listen_song/upgrade_vip_reward")) and "music.api.hoilai.cn" not in adapter,
    "VIP histories before claim and after upgrade": vip.index("parseHistory(KugouAccountAdapter.vipHistory(cookie))") < vip.index("KugouAccountAdapter.claimDailyVip") < vip.index("KugouAccountAdapter.upgradeDailyVip") < vip.rindex("parseHistory(KugouAccountAdapter.vipHistory(cookie))"),
    "VIP session ownership checks and per-account completion": "verifiedSession(MusicAccountProvider.KUGOU) == cookie" in vip and 'completed:$owner' in vip and "lock.lock()" in vip,
    "VIP opt-in auto foreground and periodically recheck": 'getBoolean("auto:$owner", false)' in vip and "automatic = true" in main and "MusicRuntime.isForeground" in main,
    "VIP does not assert a concept entitlement without live detail": 'lines.any { it.active && it.name == "概念版 VIP" }' in vip,
    "preview transition retains target through settle": "previewGestureActive" in main and "if (previewGestureActive) return@LaunchedEffect" in main and "pageSeek.snapTo(destination)" in main,
    "back disabled/changed owners do not commit stale gestures": "initialOwner == currentOwner" in back and "!enabledNow || !predictiveNow" in back and "events.collect" in back,
    "overlay priority and search retained until collapse": "handleBack && !active && searchVisible" in search and "clearOnClose" in search and "handleBack = !playerExpanded && !launchOverlayVisible" in main,
    "push defaults exact and persisted": all(x in models for x in ('"lyricPush.protocol", "LYRIC_INFO"', '"lyricPush.colorOs", true', '"lyricPush.translation", true', '"lyricPush.romanization", false', '"lyricPush.preferTranslation", false')) and 'lyricPush.protocol' in read("BackupPersonalization.kt"),
    "push three reference SDK protocols and disabled state": all(x in push for x in ("LYRICON", "SUPER_LYRIC", "LYRIC_INFO", "NONE", "LyriconFactory.createProvider", "SuperLyric.publisher()")),
    "LyricInfo standard and ColorOS payloads": all(x in push for x in ('"lyric"', '"rawLyric"', '"translationLyric"', '"roma"', '"lyricType"', '"source"')),
    "document job generation guards and empty clears": "pushJob?.cancel()" in service and "pushDocumentKey == docKey" in service and "pushDocument = null; pushInfo" in service and "session.setExtras(Bundle())" in service,
    "timestamped framework state actual speed": "player.playbackSpeed" in service and "SystemClock.elapsedRealtime()" in service,
    "UI settings placed in playback lyrics section and uses wrappers": "歌词推送" in resolve_static_ui(screen) and "LyricPushSettingsDialog" in screen and "AppWrappingChoices" in push and "AppSwitchPreference" in push,
    "R8 Full mode and existing app identity remain": 'applicationId = "com.apple.android.music"' in (root/"app/build.gradle.kts").read_text() and "minSdk = 33" in (root/"app/build.gradle.kts").read_text() and "android.enableR8.fullMode=true" in (root/"gradle.properties").read_text(),
    "SuperLyric runtime-only ServiceManager warning is scoped to one class": (root / "app/proguard-rules.pro").read_text().splitlines().count("-dontwarn android.os.ServiceManager") == 1 and not any(line.strip().startswith(("-ignorewarnings", "-dontwarn android.*", "-dontwarn android.os.*", "-dontwarn **")) for line in (root / "app/proguard-rules.pro").read_text().splitlines()),
    "SuperLyric SDK kept and synchronous hidden API failures contained": "-keep class com.hchen.superlyricapi.** { *; }" in (root / "app/proguard-rules.pro").read_text() and "catch (_: LinkageError)" in push and "safely { SuperLyric.publisher().clear() }" in push and "if (generation == superGeneration) SuperLyric.publisher().publish(lyric)" in push,
    "release still minified and resource-shrunk with app rules": all(x in (root / "app/build.gradle.kts").read_text() for x in ("isMinifyEnabled = true", "isShrinkResources = true", '"proguard-rules.pro"')),
    "predictive opt-in retained": manifest.find("application").get("{http://schemas.android.com/apk/res/android}enableOnBackInvokedCallback") == "true",
}
for name, passed in checks.items(): print(("PASS " if passed else "FAIL ") + name)
assert all(checks.values())
print(f"PASS {len(checks)} Build60 source integration checks (not Android execution)")
