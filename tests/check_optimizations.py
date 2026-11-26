#!/usr/bin/env python3
"""Offline structural regression coverage for the targeted v1.0 improvements.

Does NOT prove Android compilation, network availability, or live device behavior.
"""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
app = root / 'app/src/main/java/com/apple/android/music'
def read(name): return (app / name).read_text(encoding='utf-8')
screens = read('Screens.kt')
adapters = read('MusicCatalogAdapters.kt')
main = read('MainActivity.kt')
models = read('MusicModels.kt')
api = read('MusicApi.kt')
player = read('AudioPlayer.kt')
media = read('MediaPlaybackService.kt')
runtime = read('MusicRuntime.kt')
links = read('PlaylistLinks.kt')
remote = read('RemoteSources.kt')
full_player = read('FullPlayer.kt')
details = read('MusicDetailApi.kt')
settings = read('SettingsDetail.kt')
updates = read('UpdateManager.kt')

checks = {
    'catalog module remains separate from Compose UI':
        'internal object MusicCatalogAdapters' in adapters and '@Composable' not in adapters,
    'Screens module remains valid Compose UI':
        '@Composable' in screens and 'internal object ArtworkCache' in screens and 'internal object MusicCatalogAdapters' not in screens,
    'chart/playlist detail virtualizes songs':
        'items(visibleSongs' in screens and 'contentType = { "song" }' in screens,
    'song search virtualized': 'items(results.items' in screens,
    'image requests bounded and cached':
        'Semaphore(4)' in screens and 'LruCache<String, Bitmap>(24 * 1024)' in screens,
    'missing song covers resolved lazily by provider':
        'resolveSongCover' in adapters and 'ArtworkCache.coverFor' in screens,
    'NetEase recommendation filter hidden':
        'Platform.NETEASE -> listOf(SortType.HOT, SortType.NEW)' in models,
    'Kugou malformed hostname not actively requested':
        'https://www2.kugou.kugou.com' not in adapters + api,
    'Kugou nested API metadata normalized':
        'item.obj("audio_info")' in adapters and 'item.obj("album_info")' in adapters,
    'mini player uses real Glasmio glass capsule':
        'GlassSurface(' in screens and 'shape = Capsule()' in screens,
    'swipe next and previous in mini player':
        'detectDragGestures' in screens and 'previousNow()' in screens and 'nextNow()' in screens and 'expandNow()' in screens,
    'search video type removed':
        'VIDEO' not in models and 'SearchKind.VIDEO' not in screens + main,
    'both searches are pageable':
        'fun searchPlaylists(' in adapters and 'fun search(' in adapters and 'hasMore' in screens,
    'hotword adapters for all five sources':
        'suspend fun hotWords' in adapters and 'MusicApi.hotWords(platform)' in main,
    'global density scaling and 60-120 preference':
        'LocalDensity provides scaledDensity' in main and 'coerceIn(60, 120)' in models,
    'consistent red-filled and outline hearts':
        'Color(0xFFEA394B)' in screens and 'Stroke(width =' in screens and
        'LocalGlassColors.current.content' in screens,
    'playlist links recognize official provider hosts':
        all(host in links for host in ('music.163.com', 'y.qq.com', 'kugou.com', 'kuwo.cn', 'music.migu.cn')),
    'imported playlists persisted':
        'fun saveImportedPlaylist' in models and 'fun deleteImportedPlaylist' in models,
    'imported playlist Glasmio dialog present':
        '导入在线歌单' in main and 'PlaylistLinks.resolve' in main and 'previewPlaylist(imported)' in main and 'user.saveImportedPlaylist(verified)' in main,
    'local import uses understandable Glasmio symbol':
        'local-import' in screens and 'AppIcon(SfSymbol.Download' in screens and 'SfSymbol.Download' not in main,
    'application-scope media resolver available when Activity closes':
        'fun playOrResolve(' in runtime and 'onTrackRequest =' in runtime and 'sources(app).resolve' in runtime,
    'media foreground service exposes platform media session':
        'MediaSession(this' in media and 'startForeground(' in media and 'Notification.MediaStyle()' in media,
    'manifest declares Android media playback foreground type':
        'android:foregroundServiceType="mediaPlayback"' in (root/'app/src/main/AndroidManifest.xml').read_text(),
    'hidden always-on server source index retained':
        'https://www.nailong.link/nlmusic/yinyuan.md' in remote and 'www.nailong.link/nlmusic/yinyuan.md' not in screens,
    'required prompt intact in README':
        '请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip' in (root/'README.md').read_text(),
    'saved playlist details and chart songs are pageable':
        'fun tracks(collection: MusicCollection, page: Int = 1)' in adapters
        and 'page.hasMore' in read('Screens.kt') and 'MusicApi.tracks(selected, previous.page + 1)' in main,
    'comment emoji codes and photo URLs are rendered':
        'neteaseEmojis' in details and 'qqEmojis' in details and 'comment.images.forEach' in full_player,
    'active lyric and word progress use animation':
        'label = "lyric-focus-scale"' in full_player and 'layout.getPathForRange' in full_player and 'lit.addRect(Rect(left, bounds.top' in full_player and 'clipPath(lit)' in full_player,
    'player closes on downward gesture and blocks page underneath':
        'detectVerticalDragGestures' in full_player and '.zIndex(50f)' in full_player and 'onDismiss' in full_player,
    'favorite and recent entries can be removed':
        'user.removeRecent(song)' in read('Screens.kt') and 'user.removeFavorite(song)' in read('Screens.kt'),
    'saved collections can be renamed and refreshed':
        'renameSavedCollection' in read('Screens.kt') and 'onRefreshPlaylist' in read('Screens.kt'),
    'package id and download folder use requested values':
        'applicationId = "com.apple.android.music"' in (root/'app/build.gradle.kts').read_text()
        and 'val FOLDER = "${Environment.DIRECTORY_DOWNLOADS}/"' in updates,
    'about documents use requested URLs without package field':
        'https://www.nailong.link/nlmusic/kyxy.md' in settings
        and 'https://www.nailong.link/nlmusic/mzsm.md' in settings
        and 'GlasmioListRow("软件包名"' not in settings,
    'glass interruption persists compatibility lock until explicit manual retry':
        'GlassStartupGuard.recoverOnLaunch(glassStore)' in main
        and 'GlasmioBackdropProvider(emptyBackdrop())' in main
        and 'glassCompatibilityFallback' in read('MusicRuntime.kt')
        and 'retryGlass: Boolean = false' in read('MusicModels.kt')
        and 'glassRetryTimedOut' not in main,
}
for name, ok in checks.items():
    print(('PASS' if ok else 'FAIL'), name)
if not all(checks.values()):
    raise SystemExit(1)
print(f'\n{len(checks)} focused source regression checks passed; live Android verification remains outstanding.')
