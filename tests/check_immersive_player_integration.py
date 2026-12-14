#!/usr/bin/env python3
"""Source assertions only; Android build and device tests remain separately required."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
app = root / 'app/src/main/java/com/apple/android/music'
read = lambda f: (app / f).read_text(encoding='utf-8')
full, model, settings = map(read, ['FullPlayer.kt','MusicModels.kt','Screens.kt'])
base = 'player/immersive/'
art, seek, screen, overlays = [read(base+f) for f in ['ImmersivePlayerArtwork.kt','ImmersiveSeekBar.kt','ImmersivePlayerScreen.kt','ImmersivePlayerOverlays.kt']]
keys = ('immersivePlayer','immersivePalette','immersiveMotion','immersiveSeekGlow','immersiveChorus','immersiveThreeLines','immersiveRemaining')
checks = {
 'new appearance settings constructor/read/write and controls': all(f'val {k}: Boolean = true' in model and f'boolPreference("{k}", true)' in model and f'.putBoolean("{k}", next.{k})' in model and f'copy({k} = it)' in settings for k in keys),
 'high contrast persistence and actual palette use': 'val immersiveHighContrast: Boolean = false' in model and 'boolPreference("immersiveHighContrast", false)' in model and '.putBoolean("immersiveHighContrast", next.immersiveHighContrast)' in model and 'copy(immersiveHighContrast = it)' in settings and 'ImmersiveArtworkPolicy.inkAlpha' in full+screen+seek,
 'legacy fallback and stage entry remain': all(t in full for t in ['ImmersivePlayerScreen(', 'LocalNLFold.current?.separating != true','density.fontScale <= 1.25f','PlayerHeader(', 'UpstreamLyricStage(','PlayerArtworkFlight(']),
 'isolated artwork mask and no stretch': all(t in art for t in ['CompositingStrategy.Offscreen','BlendMode.DstIn','ContentScale.Crop','ImmersiveArtworkFlight(']),
 'bounded off-thread palette and image cache': all(t in art for t in ['size > 32','withContext(Dispatchers.Default)','LaunchedEffect(cacheKey, bitmap)']) and 'rememberArtworkBitmap(song.cover,song,thumbnailPx=' in screen,
 'existing lyric clock reused and safe line access': 'ImmersiveLyricPreview(' in full and 'val position = rememberLyricPosition(player, lines)' in full and 'lines.getOrNull(active)' in full and 'Modifier.timedLyricInk(line, position' in full,
 'seek cancellation, accessibility and real source': all(t in seek for t in ['awaitEachGesture','if(change.isConsumed) break','finally { pending=null }','setProgress { seek(it); true }','player.seekTo(','nlmusicActualQuality','CurrentMusicServices.chorus']),
 'five actual action/transport entries and overlay functions': all(t in screen for t in ['user.addFavorite(favoriteSong)','onSleep','VendorEffectsDialog','PlayerSourceSpeedRow','player.setMode(next)','player::toggle','player.skip(-1)','player.skip(1)','ImmersiveQueueDialog','ImmersiveCommentsDialog']),
 'actual comments with sorting and paging': all(t in overlays for t in ['MusicDetailApi.comments(song,hot,page','true to "热门"','false to "最新"','data?.nextCursor','page++','加载失败']),
 'UI gesture confined to artwork; insets and motion scope': all(t in screen for t in ['height(fadeEnd).pointerInput','statusBarsPadding()','navigationBarsPadding()','LocalPageMotionAllowed.current','ValueAnimator.areAnimatorsEnabled()','parentModal','dragOffset']),
 'no media player or separate clock created by new modules': 'ExoPlayer' not in art+seek+screen+overlays and 'MediaPlayer(' not in art+seek+screen+overlays and 'PlaybackUiClock(' not in art+seek+screen+overlays,
}
for name, ok in checks.items(): print(('PASS ' if ok else 'FAIL ')+name)
assert all(checks.values())
print(f'PASS {len(checks)} immersive wiring checks (source assertions)')
