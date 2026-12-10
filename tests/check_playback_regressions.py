#!/usr/bin/env python3
"""Focused static playback/Glasmio checks; not a real APK compile or device test."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
app = root / 'app/src/main/java/com/apple/android/music'
read = lambda name: (app / name).read_text(encoding='utf-8')
player, runtime, source = read('AudioPlayer.kt'), read('MusicRuntime.kt'), read('UserApiEngine.kt')
screens, main, api, adapters = read('Screens.kt'), read('MainActivity.kt'), read('MusicApi.kt'), read('MusicCatalogAdapters.kt')
service, remote, gradle = read('MediaPlaybackService.kt'), read('RemoteSources.kt'), (root / 'app/build.gradle.kts').read_text()
models = read('MusicModels.kt')
checks = {
    'media3 player replaces legacy MediaPlayer': 'ExoPlayer.Builder(context)' in player and 'import android.media.MediaPlayer' not in player,
    'local SAF content URI routed via data source': 'DefaultDataSource.Factory(context, upstream)' in player and 'if (speculative) DataSource.Factory' in player and 'uri.startsWith("content://")' in player,
    'HLS and decoder fallback supported': 'MimeTypes.APPLICATION_M3U8' in player and 'setEnableDecoderFallback(true)' in player,
    'audio focus and noisy earphone logic': 'setAudioAttributes(' in player and '.setHandleAudioBecomingNoisy(true)' in player,
    'specific playback errors logged': 'error.errorCodeName' in player and 'Log.e("NailongPlayback"' in player,
    'failed remote streams retry only on IO, parse and decode errors': 'error.errorCode in 2000..4999' in player,
    'song quality fallback and broken URI rejected': 'session.qualities(' in runtime and 'session.rejectedUrls' in runtime and 'session.rejectFailedStream(' in runtime,
    'cancelled old request does not erase new state': 'requestGeneration == generation' in runtime and 'request?.cancel()' in runtime,
    # [QA] P0-1 intentionally replaced the global resolveMutex with webMutex (WebView life
    # cycle) + inFlight merging + Semaphore(3). Assert the new invariant, not the old field.
    'JS engine serializes WebView lifecycle and merges in-flight resolutions':
        'webMutex.withLock' in source and 'Semaphore(3)' in source and
        'resolvePermits.withPermit' in source and 'inFlight' in source and 'disposeWebView()' in source,
    'JS network/payload operations are bounded': 'withTimeout(if (custom.isNotEmpty()) 10_000L else 18_000L)' in source and 'withTimeout(8_000)' in source,
    'per-source timeout continues to next source': 'catch (timeout: TimeoutCancellationException)' in source and source.index('catch (timeout: TimeoutCancellationException)') < source.index('catch (cancel: CancellationException)'),
    'broken HTTPS Kugou host never used': 'https://mobilecdnbj.kugou.com' not in (api + adapters) and 'https://mobiles.kugou.com/api/v3/category/special' in api,
    'Kugou rank and songs use alternate HTTPS host': 'https://m.kugou.com/rank/list?json=true' in api and 'https://m.kugou.com/rank/info/' in adapters,
    'five source badges bold before singer': 'withStyle(SpanStyle(fontWeight = FontWeight.Bold' in screens and all(b in screens for b in ('"网易云"', '"酷狗"', '"酷我"', '"QQ"')),
    'local embedded artwork present in list and notification': 'LocalArtwork.load' in screens and 'LocalArtwork.load' in service,
    'welcome and playing states show appropriate mini player content': 'if (song == null)' in screens and '欢迎使用NLmusic' in screens and 'if (compact)' in screens and 'player.position.toFloat() / duration' in screens and 'Artwork(song.cover' in screens,
    'native Glasmio GlassSurface used for capsule': screens.count('GlassSurface(') >= 2 and screens.count('shape = Capsule()') >= 2,
    'search landing page has hot search history and delete': 'if (query.isBlank())' in screens and '最近搜索' in screens and '清空' in screens,
    'landscape right rail and orientation transitions': 'GlasmioLandscapeNavigationRail(' in main and 'Alignment.CenterEnd' in main and 'slideInHorizontally' in main,
    'cloud index preserved and source policy applied': 'https://www.nailong.link/nlmusic/yinyuan.md' in remote and 'mode.groups(custom.isNotEmpty())' in source and 'if (isCloud) cloud.sourceUrls else custom' in source,
    'media3 dependencies declared': 'media3-exoplayer:1.11.1' in gradle and 'media3-exoplayer-hls:1.11.1' in gradle,
    'cloud index failure diagnosed without hiding HTTP 404': 'lastRefreshIssue' in remote and 'request.responseCode' in remote,
    'HTTP media response code surfaced': 'HttpDataSource.InvalidResponseCodeException' in player and 'httpStatus(error)' in player,
    'LX loading timeout triggers URL refresh once': '25_000L' in player and 'armBufferingTimeout()' in player and 'recoveryNotified = true' in player,
    'loading watchdog cancelled on pause and release': 'onPlayWhenReadyChanged' in player and 'clearBufferingTimeout()' in player,
    'LX recovery limits and preserves position': 'PlaybackRecoverySession(' in runtime and 'session.resumePositionMs' in runtime,
    'compact media bar matches Glasmio 48dp endpoint': '72.dp - 24.dp * fraction' in main and '88.dp - 73.dp * ((fraction - .72f) / .28f).coerceIn(0f, 1f)' in main,
    'compact player fits between edge controls': 'maxWidth - 166.dp' in main and 'compact - expanded' in main and 'val x = (total - child.width) / 2' in main,
    'landscape rail samples native Glasmio material': 'material = NavigationGlassMaterial.RegularLarge' in screens and 'sampleBackdrop = true' in screens,
    'glass preference cannot auto-reactivate after a failed glass session': 'glass_safety_v2_migrated' in models and 'MusicRuntime.glassCompatibilityFallback' in main,

}
for check, success in checks.items():
    print(('PASS' if success else 'FAIL'), check)
if not all(checks.values()): raise SystemExit(1)
print(f'PASS {len(checks)} focused offline playback and UI assertions; on-device playback still unverified.')
