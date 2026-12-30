from pathlib import Path
root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/apple/android/music"
player = (src / "AudioPlayer.kt").read_text()
qishui = (src / "QishuiProvider.kt").read_text()
viewer = (src / "KugouExtraViewer.kt").read_text()
runtime = (src / "RuntimeLog.kt").read_text()
service = (src / "MediaPlaybackService.kt").read_text()
assert "requestAudioFocus = !library.settings.simultaneousPlayback" in player
assert "PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS" in player
assert "revision != playbackCommandRevision" in player
assert "onPlaybackSuppressionReasonChanged" in player and "onAudioUnderrun" in player
assert "setHandleAudioBecomingNoisy(true)" in player
assert "checkedAccountTrack(song, cookie, quality)" in qishui
lookup = qishui.split("private fun checkedAccountTrack", 1)[1].split("fun entitledStream", 1)[0]
assert '"/luna/check-update"' in lookup and '"user_id"' in lookup
assert "track_reco" not in lookup and "daily_mix" not in lookup
assert "selectEntitled(song" in lookup and "qishuiSession() != cookie" in lookup
assert "isProtected(grant)" in qishui and "QishuiClearGrantPolicy.isPreviewModel" in qishui
assert "extra.remove(\"nlmusicPreview\")" in qishui
assert "SHEET_LAYOUT_DIAGNOSTIC" in viewer and "6000L" in viewer
assert "MIXED_CONTENT_NEVER_ALLOW" in viewer and "allowFileAccess = false" in viewer
assert "config = readConfig(dir)" in runtime and "tick(force = true)" in runtime
assert "onDestroy; pausing shared player" in service
assert "android.enableR8.fullMode=true" in (root/"gradle.properties").read_text()
assert "minSdk = 33" in (root/"app/build.gradle.kts").read_text()
print("PASS Build76 source wiring and security contracts (not Android compilation)")
