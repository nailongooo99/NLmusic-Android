#!/usr/bin/env python3
"""Nov 19 focused source wiring regression checks. Not equivalent to Android compilation."""
from pathlib import Path
from xml.etree import ElementTree as ET
r = Path(__file__).resolve().parents[1]
s = r / 'app/src/main/java/com/apple/android/music'
def src(name): return (s / name).read_text('utf-8')
p = {x:src(x) for x in ('MainActivity.kt','Screens.kt','AudioPlayer.kt','FullPlayer.kt',
    'MusicRuntime.kt','MusicResourceCache.kt','MusicModels.kt','Announcement.kt',
    'LyricRepository.kt','LyricsData.kt','DesktopLyricsOverlay.kt',
    'BackupCodec.kt','StatisticsAndStorageScreens.kt')}
M = p['MainActivity.kt']; S=p['Screens.kt']; P=p['AudioPlayer.kt']; F=p['FullPlayer.kt']
R=p['MusicRuntime.kt']; C=p['MusicResourceCache.kt']; U=p['MusicModels.kt']; A=p['Announcement.kt']
B=p['BackupCodec.kt']; D=p['DesktopLyricsOverlay.kt']; V=p['StatisticsAndStorageScreens.kt']
manifest = (r/'app/src/main/AndroidManifest.xml').read_text()
checks = {
    '1 lyric JSON is rejected and genuine word/line timing rendered':
       'jsonFragment' in p['LyricsData.kt'] and 'lrcTime' in p['LyricsData.kt'] and
       'layout.getPathForRange' in F and 'lyric-focus-scale' in F and 'clipPath(lit)' in F and 'withFrameNanos' in F and
       'if (lines.isNotEmpty()) memory[cacheKey]' in p['LyricRepository.kt'],
    '2 no sample component or demo packaging':
       not (r/'sample').exists() and 'include(":sample")' not in (r/'settings.gradle.kts').read_text() and
       ':sample:' not in (r/'.github/workflows/build.yml').read_text() and
       ':sample:' not in (r/'.github/workflows/release.yml').read_text(),
    '3 per-screen foreground loading, only visible home feature':
       'tab != "home"' in M and 'tab != "playlists"' not in M and
       'featuredVisible' in M and 'visibleItemsInfo.any' in M and
       'MusicRuntime.isForeground' in M,
    '3.1 cached precalculated blur, not real-time 60dp blur':
       'blurArtwork' in F and 'MusicResourceCache.read(context, "ui"' in F and
       'MusicResourceCache.write(context, "ui"' in F and '.blur(60.dp)' not in F,
    '4 20 GiB combined disk cache':
       '20L * 1024 * 1024 * 1024' in C and 'LeastRecentlyUsedCacheEvictor(AUDIO_BUDGET)' in C and
       'detail = "20 GB"' in V,
    '5 Bluetooth consent controls real setting':
       'checked = s.bluetoothFullLyrics' in S and 'if (requested && !s.bluetoothFullLyrics) bluetoothWarning = true' in S and
       'isEnabled = !bluetoothWarning' in S and 'onDismissRequest = { bluetoothWarning = false }' in S and
       'user.updateSettings(user.settings.copy(bluetoothFullLyrics = true))' in S,
    '6 listening statistics inherits parent glass without nested sampling':
       'AppPinnedPage(' in M and
       'GlassSurface(modifier = Modifier.padding(end = 4.dp)' not in M and
       'Text("听歌统计"' in M,
    '7 desktop text-only overlay and provider word highlighting':
       'background = null' in D and 'setShadowLayer(0f' in D and
       'LyricRepository.get(context, track)' in D and 'SpannableStringBuilder' in D and
       'TimedLyricSweep(line.words' in D and 'song?.title' not in D,
    '8 consistent red solid and outline favorites':
       'Color(0xFFEA394B)' in S and '"heart.fill" else "heart"' in S and
       'Stroke(width =' in S and 'outlineColor = LocalGlassColors.current.content' in S,
    '9 final package and network permission':
       'applicationId = "com.apple.android.music"' in (r/'app/build.gradle.kts').read_text() and
       'ACCESS_NETWORK_STATE' in manifest and
       not (r/'app/src/main/java/com/nailong/music').exists(),
    '10 SHA-based Markdown announcement, manual entry and read confirmation':
       'https://www.nailong.link/nlmusic/gonggao.md' in A and 'SHA-256' in A and
       'readHash' in A and 'MarkdownContent(repo.content' in A and
       'repo.acknowledge()' in A and 'onAnnouncement = onAnnouncement' in M and
       'AppListRow("公告"' in S,
    '11 last quit progress is single-use, new song starts at zero':
       'persistExistingPlayerProgress()' in M and 'audio?.persistExitProgress()' in R and 'library.forgetExitProgress()' in P and
       'startupResumeUnused' in P and 'resumePositionMs ?: if (resumeStartup) restoredPositionMs else 0' in P and
       'lastSessionPosition' in U,
    '12 remove queued item instead of reorder':
       'AppIcon("xmark"' in F and 'player.removeQueueItem' in F and 'fun removeQueueItem' in P,
    '13 NetEase is the first default source':
       'var platform by remember { mutableStateOf(Platform.NETEASE) }' in M,
    '14 confirmed source preference is backed-up user data':
       'rememberPreferredSource(origin, candidate)' in R and
       'preferredFor(song)' in R and 'preferredSources' in U and
       'private const val VERSION = 4' in B and '"preferredSources"' in B,
    '15 played and bounded background prefetch use same Media3 cache':
       'MusicResourceCache.audioCache(context)' in P and 'CacheDataSource.Factory()' in P and
       'MusicResourceCache.prefetch(app, song.playableUri, user(app).settings.preloadOnMetered)' in R and
       'setLength(12L * 1024 * 1024)' in C,
    '16 five categories with individually selectable resources; no preferences deletion':
       'listOf("audio", "artworks", "lyrics", "catalog", "ui")' in C and
       'fun clearEntries(context: Context, selected: Set<Entry>)' in C and
       all(x in V for x in ('items(visible', 'selected = emptySet()', 'MusicResourceCache.clearEntries')) and
       'getSharedPreferences' not in C,
    '17 landscape native Glasmio surface and optical material':
       'fun GlasmioLandscapeNavigationRail' in S and 'NavigationGlassMaterial.RegularLarge' in S and
       'rememberSidebarBackgroundExtensionBackdrop(' in M,
    'prompt, README, licences, original reference remain':
       '请严格按照我的要求进行生成/修复' in (r/'README.md').read_text() and
       (r/'LICENSE').exists() and (r/'reference/lx-music-mobile').is_dir() and
       (r/'docs/NAILONG_2026_11_19_RELEASE_NOTES.md').exists(),
}
for label, ok in checks.items(): print(('PASS ' if ok else 'FAIL ') + label)
assert all(checks.values())
ET.parse(r/'app/src/main/AndroidManifest.xml')
print(f'{len(checks)} November 19 feature wiring assertions passed; Android build remains unverified.')
