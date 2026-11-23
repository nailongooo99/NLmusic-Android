#!/usr/bin/env python3
"""Static regression checks for performance and current feature wiring.

These checks verify source invariants, NOT release compilation or actual device FPS.
"""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
app = root / 'app/src/main/java/com/apple/android/music'
read = lambda name: (app/name).read_text(encoding='utf-8')
main, service, player = (read(x) for x in ('MainActivity.kt', 'MediaPlaybackService.kt', 'AudioPlayer.kt'))
full, stats, screens = (read(x) for x in ('FullPlayer.kt', 'ListeningStatistics.kt', 'Screens.kt'))
models, lyrics, overlay = (read(x) for x in ('MusicModels.kt', 'LyricsData.kt', 'DesktopLyricsOverlay.kt'))
api, catalog, launch = (read(x) for x in ('MusicApi.kt', 'MusicCatalogAdapters.kt', 'NailongLaunchAnimation.kt'))
settings = read('SettingsDetail.kt')

# The service alone owns the periodic global progress tick. One-shot lifecycle
# save/seek/error paths in AudioPlayer intentionally still sample immediately.
checks = {
    'only the service owns periodic global progress sampling':
        'player.refreshProgress()' in service and
        'player.refreshProgress()' not in main and
        'player.refreshProgress()' not in full and
        'player.refreshProgress()' not in overlay and
        'handler.postDelayed(this, if (MusicRuntime.isForeground) 350L else 1_200L)' in service,
    'media service and existing transport controls remain':
        'MediaSession(this' in service and 'onSkipToNext()' in service and
        'onSeekTo(pos: Long)' in service and 'startForeground(' in service,
    'volume is not coupled to progress/lyrics':
        'volume = readVolume()\n        engine?.let' not in player and
        'VOLUME_CHANGED_ACTION' in player and 'fun syncVolume()' in player,
    'statistics use a serialized IO writer and retain failed rows':
        'newSingleThreadExecutor' in stats and 'queuedRows' in stats and
        'beginTransaction()' in stats and 'catch (error: Exception)' in stats and
        'writer.execute { persistQueuedRows() }' in stats,
    'statistics observation does not synchronously touch SQLite':
        'writableDatabase' not in stats[stats.index('    @Synchronized fun observe('):stats.index('    private fun insert(')] and
        'writableDatabase' not in stats[stats.index('    private fun flushLocked()'):stats.index('    private fun persistQueuedRows()')],
    'statistics backup and restore keep atomic semantics':
        'fun records()' in stats and 'fun restore(records:' in stats and
        'check(commitOtherData())' in stats and 'db.setTransactionSuccessful()' in stats,
    'stats count no longer queries SQLite on main Compose':
        'user.statistics.rowCount()' not in settings.split('LaunchedEffect(user, busy, status)')[1].split('val exporter')[1] and
        'withContext(Dispatchers.IO) { user.statistics.rowCount() }' in settings,
    'new installs render lightweight material first, existing toggle survives':
        'val liquidGlassEnabled: Boolean = false' in models and
        'glass_safety_v2_migrated' in models and
        'MusicRuntime.glassStartupReady' in main and
        'GlassStartupGuard.arm(AndroidGlassStartupStore(prefs))' in main and
        'GlasmioBackdropProvider(emptyBackdrop())' in main and
        'GlasmioTheme(' in main and 's.copy(liquidGlassEnabled = it)' in screens,
    'titles avoid GPU blur on compatibility material':
        'LocalGlassAppearance.current.usesRefraction' in screens and
        '.then(blurEffect)' in screens,
    'full-screen lyrics interpolate locally and stop in the background':
        'private fun rememberLyricPosition(' in full and
        'MusicRuntime.isForeground && lines.isNotEmpty()' in full and
        'delay(90L)' in full and 'rememberLyricPosition(player, lines)' in full and
        'derivedStateOf { LyricsParser.activeIndex' in full,
    'only active lyric rows read local clock and cache exact word timings':
        'if (i == active) position.value else 0' in full and
        'line.hasTimedWords' in full and
        'val hasTimedWords: Boolean by lazy' in lyrics and
        'LyricText(next, 0, false' in full,
    'desktop overlay reads clock without mutating player state':
        'render(player.positionForLyrics())' in overlay and
        'fun positionForLyrics(): Int' in player,
    'metadata and notification updates coalesce without removing Bluetooth':
        'if (metadataIdentity != metadataKey)' in service and
        'if (notificationIdentity != notificationKey)' in service and
        'requestBluetoothLyrics(track)' in service and 'bluetoothLine(track)' in service,
    'playlist, favorites, playback and settings remain in source':
        all(x in screens for x in ('fun HomeScreen(', 'fun PlaylistScreen(', 'fun SettingsScreen(')) and
        all(x in player for x in ('fun changeVolume(', 'fun setMode(', 'fun pause(', 'fun seekTo(', 'fun skip(')),
    'large user JSON loads on IO before publishing a single ready state':
        'CoroutineScope(SupervisorJob() + Dispatchers.IO)' in models and
        'loadScope.launch' in models and 'withContext(Dispatchers.Main.immediate)' in models and
        'dataLoaded = true' in models,
    'daily feed follows public NetEase fallback with bounded cache and single flight':
        'personalized/newsong?limit=30' in catalog and 'distinctBy' in catalog and
        'dailyMutex.withLock' in api and 'DAILY_CACHE_MS' in api and 'Dispatchers.IO' in api,
    'home recommendation uses the swipeable vinyl cover carousel':
        'DailyRecommendationHero(' in screens and 'RecommendationCoverFlow(' in screens and
        'detectHorizontalDragGestures' in screens and 'RecordArtwork(' in screens,
    'full player artwork shares one measured moving cover with the mini player':
        'PlayerArtworkFlight(' in main and 'snapshotFlow {' in full and
        'playerBounds.value' in full and 'miniBounds.value' in full and
        'hideArtwork = sharedArtworkFlightActive' in main,
    'safe launch defaults to system intro and retains optional measured title flight':
        'launchAnimation: String = "系统简洁"' in models and
        'launch_animation_safety_v2_migrated' in models and
        'launchAnimationAtStartup' in main and 'targetBounds = launchTitleBounds' in main and
        'flight.animateTo(1f' in launch and 'gradientRadius(' in launch,
    'settings choice rows use Glasmio cascading menus':
        'GlasmioCascadeChoiceRow("主题颜色"' in screens and
        'GlasmioCascadeChoiceRow("歌单／排行榜展示列数"' in screens and
        'GlasmioCascadingMenu(' in screens and
        'GlasmioCascadeChoiceRow("开屏动画效果"' in screens,
}
for name, ok in checks.items():
    print(('PASS ' if ok else 'FAIL ') + name)
assert all(checks.values()), 'Performance source invariant failed'
print(f'{len(checks)} performance/feature structural checks passed. Real-device profiling is still required.')
