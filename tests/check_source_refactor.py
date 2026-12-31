#!/usr/bin/env python3
"""Source-level wiring checks; these are not Kotlin compilation or device tests."""
from pathlib import Path
import re
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(name): return (app / name).read_text(encoding="utf-8")
source, engine, probe, network, settings = map(read, (
    "PlaybackSources.kt", "UserApiEngine.kt", "AudioProbe.kt",
    "PlaybackNetwork.kt", "MusicModels.kt"))
runtime = read("MusicRuntime.kt")
policy = read("SourceResolutionPolicy.kt")
budgets = {name: int(value.replace("_", "")) for name, value in
           re.findall(r"const val (\w+_MS) = ([0-9_]+)L", policy)}
catalog_test = (root / "app/src/test/java/com/apple/android/music/MusicCatalogTest.kt").read_text(encoding="utf-8")
checks = {
    "safe COUI default matches model, persistence and JVM test": (
        'val couiBlurEnabled: Boolean = false' in settings
        and 'couiBlurEnabled = boolPreference("couiBlurEnabled", false)' in settings
        and re.search(r'assertFalse\("[^"]+", s\.couiBlurEnabled\)', catalog_test) is not None
    ),
    "per-source budget covers initialization and URL": (
        budgets["SOURCE_MS"] >= budgets["INIT_MS"] + budgets["URL_MS"]
    ),
    "cold group budget includes actual 1s script preparation grace": (
        budgets["GROUP_MS"] >= budgets["INDEX_MS"] + budgets["SCRIPT_MS"]
        + 1000 + budgets["INIT_MS"] + budgets["URL_MS"]
    ),
    "outer budgets allow both groups": (
        budgets["LOOKUP_MS"] >= 2 * budgets["GROUP_MS"]
        and budgets["PLAYBACK_MS"] >= budgets["LOOKUP_MS"]
    ),
    "downloaded before complete cache": "(downloads + direct + archive + cached)" in source and "ListenSave.playbackCopy" in source,
    "cache marked offline-only": "nlmusicCachedOnly" in read("MusicResourceCache.kt") and "nlmusicCachedOnly" in read("AudioPlayer.kt"),
    "shared source resolution": "fallbackQualities = qualities.drop(1)" in source and "PlaybackSources.online" in runtime,
    "network policy uses current capabilities": "getNetworkCapabilities" in network and "registerDefaultNetworkCallback" in network,
    "independent desired quality fields": all(k in settings for k in ("wifiQuality", "cellularQuality", "meteredQuality", "otherQuality")),
    "bounded inspection": "64 * 1024" in probe and "Content-Range" in probe and "fLaC" in probe,
    "unknown actual quality remains possible": "else -> null" in probe,
    "provider authorization retained": "qishuiSession()" in source and "entitledStream" in source,
    "startup renderer repair marker": "source_refactor_renderer_guard_v1" in read("MainActivity.kt"),
    "source enable state retained": "disabledSourceUrls" in settings and "sourceEnabled" in engine,
    "source inspector present": "SourceInspectorDialog(" in read("FullPlayer.kt") and "ImmersiveSeekControls(player, palette, settings, onSource" in read("player/immersive/ImmersivePlayerScreen.kt") and "音效设置" in read("player/immersive/ImmersivePlayerScreen.kt") and "AudioProbe.inspect" in read("SourceInspector.kt"),
}
for label, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + label)
assert all(checks.values())
print(f"PASS {len(checks)} source-level refactor assertions; Android compilation and live playback are still required.")
