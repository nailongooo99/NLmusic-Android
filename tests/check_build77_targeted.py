#!/usr/bin/env python3
"""Source wiring checks; Java policy execution is a separate CI step."""
from pathlib import Path
root=Path(__file__).resolve().parents[1]
src=root/"app/src/main/java/com/apple/android/music"
def read(name): return (src/name).read_text()
m,d,o,c,u,a,r,q,h,p,s=map(read,["MusicModels.kt","DesktopLyricsSettings.kt","DesktopLyricsOverlay.kt","ListenSave.kt","MyDownloadsScreen.kt","AudioPlayer.kt","MusicRuntime.kt","AudioQualityPolicy.kt","UserApiEngine.kt","MusicResourceCache.kt","SourceResolutionPolicy.kt"])
checks={
"secure overlay only": "val hideOnCapture: Boolean = false" in m and 'boolPreference("desktopLyric.hideOnCapture", false)' in m and '.putBoolean("desktopLyric.hideOnCapture"' in m and "s.hideOnCapture" in d and "setSecure(true)" in o and "FLAG_SECURE" not in o,
"calendar cleanup and protected files": "minusMonths" in c and "it.created < cutoff" in c and "entry.key == activeKey || entry.uri.toString() == protectedUri" in c and "R.string.cleanup_title" in u and "cleanupConfirmMonths" in u,
"quality ceiling": "ordered.drop(ordered.indexOf(exact)" in q and 'exact == "highest"' in q,
"actual playback feedback": "SourceHealth.recordPlayback" in a and "if (isPlaying)" in a and "RuntimeLog.sourceId(it)" in h,
"finite fallback": "maxStreamFailures = 5" in r and "failedQueueKeys.size >= 3" in r and ".take(PreviewDurationPolicy.MAX_OTHER_PLATFORMS)" in r,
"bounded source policy": "PLAYBACK_MS = 110_000L" in s and "LOOKUP_MS = 90_000L" in s,
"cache boundary": 'accountScope(track) == "public"' in p and "PlaybackSources.isPreview(track)" in p and "nlmusicAccountBound" in p and 'stored.optString("scope")' in p,
"preload freshness": "preloadedAt < 45_000L" in a and "preloadedTrack == null || freshPreloaded(candidate)" in a,
"scene contrast": "Color.hsv" in read("QishuiSceneArtwork.kt") and "edgeToEdge = true" in read("QishuiSceneArtwork.kt"),
}
for label,ok in checks.items(): print("PASS" if ok else "FAIL",label)
assert all(checks.values())
