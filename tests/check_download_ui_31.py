#!/usr/bin/env python3
"""Source wiring/geometry checks, not a substitute for Android compilation or device tests."""
from pathlib import Path
from math import isclose
ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'app/src/main/java/com/apple/android/music'
get = lambda n: (APP / n).read_text(encoding='utf-8')
main, screens, stats, wall, engine, rules, task, model, route = map(get, [
    'MainActivity.kt', 'Screens.kt', 'StatisticsAndStorageScreens.kt', 'ListeningWallExporter.kt',
    'UserApiEngine.kt', 'SongDownloadConfig.kt', 'SongDownloads.kt', 'MusicModels.kt', 'PageNavigation.kt'])
nav = (ROOT/'glasmio-scaffold/src/main/java/io/github/neoruaa/glasmio/scaffold/GlasmioFloatingSearch.kt').read_text()
gradle = (ROOT/'app/build.gradle.kts').read_text()
checks = {
    'import icon is no longer a list': 'AppIcon("square.and.arrow.down", "导入在线歌单")' in main,
    'stats refresh is on actual toolbar and controls query': 'statsRefresh++' in main and 'collapse, statsRefresh)' in main
        and 'LaunchedEffect(user, refresh)' in stats and '刷新统计' not in stats,
    'both preview and export use verified covers': 'loadListeningWallCovers(candidates)' in stats and 'awaitAll().filterNotNull()' in wall
        and 'if (covers.isNotEmpty()) Box' in wall and 'covers[(row * 3 + column) % covers.size]' in wall and 'exportCovers, kind' in stats,
    'compact player centered in both routes': 'val x = (total - child.width) / 2' in main
        and main.count('.miniPlayerMorph(') >= 3 and 'maxWidth - 166.dp' in main,
    'detached search material is theme aware': 'surfaceFill = if (LocalGlassColors.current.isDark)' in nav
        and 'navigationSurfaceAlphaMultiplier = if (surfaceFill != null) 1.85f' in nav,
    'text corrections only': 'GlasmioCascadeChoiceRow("UI样式"' in screens and '调整软件全局的文本' in screens
        and '默认启用；不主动抢占' not in screens,
    'download settings route and every ordinary song row': 'secondary = "downloads"' in main
        and 'screen.secondary == "downloads" -> DownloadSettingsScreen' in main and '"downloads" -> "下载设置"' in route
        and 'SongDownloads.start(context, song, user.downloadSettings)' in screens and 'allowDownload = false' in screens,
    'seven exact tiers and default configuration': all(q in rules for q in ['"128k"', '"320k"', '"flac"', '"flac24bit"', '"atmos"', '"atmos_plus"', '"master"'])
        and 'val quality: DownloadQuality = DownloadQuality.HIGH' in rules and 'val template: String = "歌名-歌手"' in rules
        and all(f'val {p}: Boolean = true' in rules for p in ['writeTags','embedPicture','embedLyrics','embedTranslation','embedRomanization','embedEnhanced']),
    'settings persist independently': all(k in model for k in ['download.path','download.quality','download.template','download.tags','download.picture','download.lyrics','download.translation','download.romanization','download.enhanced']),
    'single source with optional descending quality attempts': 'downloadOnly = true' in task and 'val c = if (downloadOnly) listOfNotNull(' in engine
        and 'track.platform.key !in explicitlyDeclared' in engine and 'requested.lowercase() !in availableQualities' in engine
        and 'downloadSource = source' in task and 'settings.tryQualities' in task and 'allowLowerQuality' in rules,
    'HEAD size optional and GET validated': '"HEAD", 5_000' in task and '"GET", 30_000' in task
        and 'DownloadRules.badType(type)' in task and 'DownloadRules.detectedExtension(first)' in task and 'downloaded != expected' in task,
    'media store pending, no overwrite, cleanup': 'MediaStore.VOLUME_EXTERNAL_PRIMARY' in task and 'MediaStore.Downloads.IS_PENDING, 1' in task
        and 'MediaStore.Downloads.IS_PENDING, 0' in task and 'resolver.delete(uri, null, null)' in task
        and 'raw?.delete()' in task and 'tagged?.delete()' in task and 'if (id in jobs) return' in task,
    'metadata and selected lyric variants': 'AudioFileIO.read' in task and 'FieldKey.LYRICS' in task and 'AndroidArtwork' in task
        and 'settings.embedTranslation' in rules and 'settings.embedRomanization' in rules and '[awlrc:$fields]' in rules
        and 'original.copyTo(copy, overwrite = true)' in task and 'tagged ?: original' in task,
    'analytics endpoint fixed and Android identity preserved': 'https://www.nailong.link/nlmusic/nailong-analytics/public/api.php?action=ingest' in gradle
        and 'applicationId = "com.apple.android.music"' in gradle and 'minSdk = 33' in gradle,
}
# Compute compact settled geometry using the exact source constants. Left and right
# 48dp controls are inset 20 + (62 - 48) / 2 = 27dp. The center never overlaps either.
for width in (280, 320, 360, 411, 600, 840):
    player_width = min(260, max(1, width-166))
    player_left = (width-player_width)/2
    player_right = player_left+player_width
    assert player_left >= 27+48+8 and player_right <= width-(27+48+8), width
    assert isclose((player_left+player_right)/2, width/2)
for name, okay in checks.items():
    print(('PASS' if okay else 'FAIL'), name)
assert all(checks.values())
print(f'PASS {len(checks)} new source assertions and 6 compact endpoint widths.')
