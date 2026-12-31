#!/usr/bin/env python3
"""7.3.7 source integration checks, not a substitute for Android tests."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
p = root / "app/src/main/java/com/apple/android/music"
def t(name): return (p / (name + ".kt")).read_text()
local, archive, runtime, download, engine, inspect, player, cache, priority, bad = map(t, [
    "PlaybackSources", "ListenSave", "MusicRuntime", "SongDownloads", "UserApiEngine",
    "SourceInspector", "AudioPlayer", "MusicResourceCache", "PlaybackTaskPriority", "FailedAudioAddresses"])
checks = {
    "legacy exact archive key + no migration": "nlmusic_listen_save_v1" in archive and "key == track.libraryKey" in archive and "prefs(context).getString(key, null)" in archive,
    "local priority": "DOWNLOAD, ARCHIVE, CACHE" in local and "ListenSave.playbackCopy" in local and "(downloads + direct + archive + cached)" in local,
    "local before online": runtime.index("PlaybackSources.ordered(PlaybackSources.local(app") < runtime.index("val full = PlaybackSources.online(app"),
    "local evidence from data": "AudioProbe.inspect(context, archived)" in archive and 'evidence.actual ?: "unknown"' in archive and "evidence.bytes" in archive,
    "row availability and invalidation": "ListenSave.hasAudio" in t("SongRowState") and "ListenSave.revisionFor" in t("SongRowState") and "registerContentObserver" in archive,
    "cache requires authorized resolution and complete spans": "listenSave && MusicResourceCache.canCacheAudio(resolved)" in download and "cache.isCached(url, 0, it)" in cache and "CacheDataSource.Factory().setCache(audioCache(context))" in cache,
    "cached data copied before GET": download.index("MusicResourceCache.copyCompleteAudio") < download.index('connect(selected.url, song.platform, "GET"'),
    "aux resources independent": "if (!hasAudio)" in archive and "enrich(c, task.track, user)" in archive,
    "no unconditional scans": "preloadSourceInspection(" not in player and "fun cancelForPlayback()" in inspect,
    "foreground preemption and single optional lane": "PlaybackTaskPriority.preempt()" in runtime and "Semaphore(1)" in priority and "ListenSave.pauseForPlayback()" in runtime,
    "bounded dynamic scheduling": "workers.withPermit" in engine and "attemptBudget" in engine and "ranked(available) + ranked" in engine,
    "media-ready winner and retained candidates": "SourceMediaCheck.check(context, address)" in engine and "backupGraceMs" in engine and "knownQueries(track, downloadOnly).filter" in engine,
    "exact rejected URL ledger": "key(song.libraryKey, address)" in bad and "FailedAudioAddresses.contains(track.libraryKey, uri)" in engine and "FailedAudioAddresses.mark(song, failed.url)" in download,
    "download fallback has separate lane": "Foreground recovery has its own serialized lane" in download and "rejected = rejected" in download and "attempts >= 8" in download,
    "remaining verified alternative chain": "session.rememberAlternatives" in runtime and "session.nextAlternative()" in runtime and "verifiedVersionMatch" in runtime,
    "authorization preserved": "entitledStream" in local and "explicitlyDeclared" in engine and "SafeNet.validAudio" in download and "isPreview(resolved)" in download,
    "version and R8": all(x in (root/"app/build.gradle.kts").read_text() for x in ['versionName = "7.3.7"', "versionCode = 7370", "minSdk = 33", "isMinifyEnabled = true"]) and "android.enableR8.fullMode=true" in (root/"gradle.properties").read_text(),
    "version update URL": "https://www.nailong.link/nlmusic/7.3.7banbenhao.md" in t("UpdateManager"),
}
for name, passed in checks.items(): print(("PASS " if passed else "FAIL ") + name)
assert all(checks.values())
print(f"PASS {len(checks)} source integration checks; JVM/Android/real-device media verification separate.")
