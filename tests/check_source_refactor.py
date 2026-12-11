#!/usr/bin/env python3
"""Source-level wiring checks; these are not Kotlin compilation or device tests."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(name): return (app / name).read_text(encoding="utf-8")
source, engine, probe, network, settings = map(read, (
    "PlaybackSources.kt", "UserApiEngine.kt", "AudioProbe.kt",
    "PlaybackNetwork.kt", "MusicModels.kt"))
runtime = read("MusicRuntime.kt")
checks = {
    "downloaded before complete cache": "(direct + downloads + cached)" in source,
    "cache marked offline-only": "nlmusicCachedOnly" in read("MusicResourceCache.kt") and "nlmusicCachedOnly" in read("AudioPlayer.kt"),
    "shared source resolution": "fallbackQualities = qualities.drop(1)" in source and "PlaybackSources.online" in runtime,
    "network policy uses current capabilities": "getNetworkCapabilities" in network and "registerDefaultNetworkCallback" in network,
    "independent desired quality fields": all(k in settings for k in ("wifiQuality", "cellularQuality", "meteredQuality", "otherQuality")),
    "bounded inspection": "64 * 1024" in probe and "Content-Range" in probe and "fLaC" in probe,
    "unknown actual quality remains possible": "else -> null" in probe,
    "provider authorization retained": "qishuiSession()" in source and "entitledStream" in source,
    "startup renderer repair marker": "source_refactor_renderer_guard_v1" in read("MainActivity.kt"),
    "source enable state retained": "disabledSourceUrls" in settings and "sourceEnabled" in engine,
    "source inspector present": "音源优选" in read("FullPlayer.kt") and "AudioProbe.inspect" in read("SourceInspector.kt"),
}
for label, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + label)
assert all(checks.values())
print(f"PASS {len(checks)} source-level refactor assertions; Android compilation and live playback are still required.")
