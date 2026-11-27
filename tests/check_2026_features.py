#!/usr/bin/env python3
"""All 12 new requests wired together. Source-level tests, NOT Android builds."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parent.parent
app = root / "app/src/main/java/com/apple/android/music"
def src(name): return (app / name).read_text(encoding="utf-8")
models, parser, detail, full, desktop, overlay = map(src, [
    'MusicModels.kt','LyricsData.kt','MusicDetailApi.kt','FullPlayer.kt',
    'DesktopLyricsSettings.kt','DesktopLyricsOverlay.kt'])
screens, main, stats, statsui, cache, backup, service = map(src, [
    'Screens.kt','MainActivity.kt','ListeningStatistics.kt',
    'StatisticsAndStorageScreens.kt','MusicResourceCache.kt','BackupCodec.kt','MediaPlaybackService.kt'])
player, details, api = map(src,['AudioPlayer.kt','SettingsDetail.kt','MusicRuntime.kt'])
checks = {
    '1 JSON and LRC filters with word/line animation':
        'jsonFragment' in parser and 'lrcTime' in parser and 'lyric-focus-scale' in full and
        'layout.getPathForRange' in full and 'TimedLyricSweep(line.words' in full and 'word.startMs' in src('TimedLyricSweep.kt') and 'word.durationMs' in src('TimedLyricSweep.kt'),
    '1 cross-source multi-format lyric parsing':
        all(f'LyricFormat.{kind}' in detail for kind in ['YRC','QRC','KRC','LRCX','MRC']),
    '2 four action buttons with lyric settings':
        'Text("词"' in full and 'Text("评"' in full and 'DesktopLyricsSettingsDialog(user)' in full,
    '2 overlay settings defaults persisted':
        all(k in models for k in ['val enabled: Boolean = false','val locked: Boolean = false',
            'val animate: Boolean = true','val singleLine: Boolean = false','val color: String = "#07C556"',
            'val fontSize: Int = 80','val widthPercent: Int = 100','val maxLines: Int = 2',
            'val opacityPercent: Int = 100', 'val horizontal: String = "center"','val vertical: String = "top"'])
        and all(k in desktop for k in ['显示桌面歌词','锁定歌词窗口','歌词切换动画','单行歌词',
            '歌词主题色','歌词字体大小','窗口百分比宽度','最大行数','歌词字体透明度',
            '歌词水平对齐方式','歌词垂直对齐方式']),
    '2 Android overlay permission and drag/lock':
        'SYSTEM_ALERT_WINDOW' in (root/'app/src/main/AndroidManifest.xml').read_text() and
        'ACTION_MANAGE_OVERLAY_PERMISSION' in desktop and
        'TYPE_APPLICATION_OVERLAY' in overlay and 'FLAG_NOT_TOUCHABLE' in overlay and
        'MotionEvent.ACTION_MOVE' in overlay,
    '3 romanization defaults ON and controls lyrics':
        'val lyricRomanization: Boolean = true' in models and
        '显示歌词罗马音' in screens and 'user.settings.lyricRomanization' in full,
    '4 Bluetooth lyrics default OFF and re-enable warning':
        'val bluetoothFullLyrics: Boolean = false' in models and
        'if (requested && !s.bluetoothFullLyrics) bluetoothWarning = true' in screens and
        'isEnabled = !bluetoothWarning' in screens and
        '警惕在驾驶途中观看歌词内容，一定要注意安全，避免出现意外事故！' in screens and
        'METADATA_KEY_DISPLAY_TITLE' in service,
    '5 simultaneous play default ON and audio focus toggled':
        'val simultaneousPlayback: Boolean = true' in models and
        '!library.settings.simultaneousPlayback' in player and
        'updateAudioFocusPreference' in player,
    '6 20GiB bounded multiresource disk caching':
        '20L * 1024 * 1024 * 1024' in cache and 'LeastRecentlyUsedCacheEvictor' in cache and
        'ARTWORK_BUDGET' in cache and 'LYRICS_BUDGET' in cache and
        'CacheDataSource.Factory()' in player,
    '7 storage chart and cache cleanup warning':
        'StorageStatsManager' in cache and 'StatFs' in cache and
        'appFrac' in statsui and 'otherFrac' in statsui and
        'items(visible' in statsui and 'selected = emptySet()' in statsui and
        'MusicResourceCache.clearEntries(context, targets)' in statsui,
    '8 close affordance on status popup':
        'dismissedBubble = statusMessage' in main and 'SfSymbol.Close' in main,
    '9 new vector dragon icon and proper package':
        (root/'app/src/main/res/drawable/ic_launcher.xml').exists() and
        'applicationId = "com.apple.android.music"' in (root/'app/build.gradle.kts').read_text(),
    '10 comment glyph': 'Text("评"' in full,
    '11 distinct queue playback icons + labels':
        all(k in models for k in ['"list.number"','"shuffle"','"repeat"','"repeat.1"']) and
        'value.label' in full and 'value.symbol' in full,
    '12 stats route on My left of playlist-import':
        'Text("听歌统计"' in main and 'secondary = "stats"' in main and
        main.index('Text("听歌统计"') < main.index('AppIcon("square.and.arrow.down", "导入在线歌单")') and
        main.index('secondary == "stats" -> ListeningStatisticsScreen') < main.index('tab == "mine" -> MineScreen'),
    '12 stats history, streak, calendar/trends/ranks/dayparts':
        all(k in stats for k in ['SystemClock.elapsedRealtime', 'SQLiteOpenHelper',
            'LocalDate', 'streak', 'trend', 'calendar', 'uniqueSongs', 'dayparts',
            'plays', 'artists']) and
        all(k in statsui for k in ['今天','本周','本月','累计','每日听歌趋势',
            '听歌日历','最爱歌曲榜','最爱歌手榜','听歌时间分布','连续听歌天数']),
    '12 versioned stats backup, old v1 supported':
        '"statistics"' in backup and 'private const val VERSION = 4' in backup and 'preferredSources' in backup and
        'version in 1..VERSION' in backup and 'statistics.restore(' in models and
        '听歌统计' in details,
    'glasmio libraries still present and reference LX retained':
        (root/'glasmio-ui/src/main/java').is_dir() and
        (root/'reference/lx-music-mobile/src/utils/musicSdk/wy/lyric.js').is_file(),
}
for name, outcome in checks.items():
    print(('PASS' if outcome else 'FAIL') + ' ' + name)
assert all(checks.values()), 'An app feature is not wired into its app usage'
ET.parse(root/'app/src/main/res/drawable/ic_launcher.xml')
print(f'{len(checks)} requested-feature integration checks passed, vector icon XML valid')
