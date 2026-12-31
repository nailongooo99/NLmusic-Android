"""Static wiring checks only. Device/Gradle tests are separate."""
from pathlib import Path
import xml.etree.ElementTree as ET
r = Path(__file__).resolve().parents[1]
a = r / "app/src/main/java/com/apple/android/music"
def text(name): return (a/name).read_text()
ns = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(r/"app/src/main/AndroidManifest.xml").getroot()
app = manifest.find("application")
launcher = [v for v in app.findall("activity") if any(
    c.get(ns+"name") == "android.intent.category.LAUNCHER" for c in v.findall("intent-filter/category"))]
assert len(launcher) == 1 and launcher[0].get(ns+"name") == ".RecoveryActivity"
assert app.get(ns+"name") == ".NLmusicApplication"
assert "EmergencyCrashCollector.install(this)" in text("NLmusicApplication.java")
assert "RuntimeLog" not in text("NLmusicApplication.java")
assert "getHistoricalProcessExitReasons" in text("RecoveryActivity.java")
assert "AtomicFile" in text("EmergencyCrashCollector.java")
assert "Thread.getAllStackTraces()" in text("EmergencyCrashCollector.java")
assert "enabled: Boolean = false" in text("RuntimeLog.kt")
assert "if (!config.enabled) return" in text("RuntimeLog.kt")
assert "clearHistory()" in text("SettingsDetail.kt")
assert "LOCAL_SAVE_FAILED" in text("MusicAccounts.kt") and "SIGNER_DEFERRED" in text("MusicAccounts.kt")
assert "unsignedTrackCooldown" in text("QishuiProvider.kt")
assert "QQAccountData.profile(normalized)" in text("CookieAccountDialog.kt")
assert "session.profile()" in text("CookieAccountDialog.kt")
assert "服务器音源${cloudLinks.indexOf(link) + 1}" in text("Screens.kt")
assert "val homeGrid: Boolean = true" in text("MusicModels.kt")
assert "SafeNet.openConnection(url)" in text("DirectSourceNetwork.kt") and "Proxy.NO_PROXY" not in text("DirectSourceNetwork.kt")
assert "Dns.SYSTEM.lookup" in text("SourceTransport.kt") and "socketFactory" not in text("SourceTransport.kt")
assert "setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)" in text("UpdateInstallSession.kt")
assert "session.fsync(destination)" in text("UpdateInstallSession.kt")
assert "STATUS_PENDING_USER_ACTION" in text("UpdateInstallStatusReceiver.kt")
assert any(v.get(ns+"name") == ".UpdateInstallStatusReceiver" and v.get(ns+"exported") == "false" for v in app.findall("receiver"))
assert any(v.get(ns+"name") == "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION" for v in manifest.findall("uses-permission"))
assert "listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)" in text("PlayerSourceSpeedRow.kt")
assert "it.setPlaybackSpeed(playbackSpeed)" in text("AudioPlayer.kt")
assert "1L..10_000L" in text("AudioPlayer.kt")
assert "validatedNext?.takeIf" in text("MusicRuntime.kt") and "tryPlay(prepared)" in text("MusicRuntime.kt")
assert "android.enableR8.fullMode=true" in (r/"gradle.properties").read_text()
print("PASS: Actions14 candidate source wiring checks (not Android compilation)")
