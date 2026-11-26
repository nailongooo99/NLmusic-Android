#!/usr/bin/env python3
"""Twelve user-requested fixes; source wiring checks, NOT an Android APK build."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/java/com/apple/android/music'
def read(name): return (src / name).read_text(encoding='utf-8')
A, S, M, L, D, R, F, O, N, G, API = [read(x) for x in (
    'Announcement.kt', 'Screens.kt', 'MusicModels.kt', 'LyricsData.kt',
    'DesktopLyricsSettings.kt', 'LyricRepository.kt', 'FullPlayer.kt',
    'DesktopLyricsOverlay.kt', 'MainActivity.kt', 'MusicDetailApi.kt', 'MusicApi.kt')]
checks = {
    '01 Announcements show only Markdown and Confirm':
        'MarkdownContent(repo.content' in A and 'Text("确认")' in A and
        '请阅读以下官方公告' not in A,
    '02 Official announcement entry renamed 公告':
        'AppListRow("公告"' in S and '查看官方公告' not in S,
    '03 Announcement entry subtitle removed':
        '显示最新 Markdown' not in S and
        re.search(r'AppListRow\("公告",\s*showTopSeparator', S) is not None,
    '04 Full lyrics support all formats and preserve late lines':
        'take(32)' not in L and 'take(20_000)' not in L and
        'fun completeWithBase(' in L and
        all(f'LyricFormat.{x}' in G for x in ['YRC','QRC','KRC','LRCX','MRC']) and
        G.count('LyricsParser.completeWithBase(') >= 4 and
        'AppleMusicLyricRow(' in F and 'AppleMusicTimedInk(line, position, active, shape' in F and
        'complete-v4:' in R,
    '04b Timing tags are not eaten by HTML decoder':
        'LyricsParser.parse(cleanLyricText(raw), format)' in G and
        'Html.fromHtml' not in G[G.index('private fun parsed('):G.index('private fun txCall(')],
    '04c Desktop shows shared complete lyric data':
        'LyricRepository.get(context, track)' in O and
        'LyricsParser.activeIndex(lines,' in O and 'SpannableStringBuilder' in O,
    '05 New users receive desktop lyric size 80':
        'val fontSize: Int = 80' in M and 'intPreference("desktopLyric.fontSize", 80)' in M,
    '06 Desktop tooltip text exact':
        '可将歌词拖动到喜欢的位置；锁定歌词后支持触摸穿透。' in D and
        '支持Android 13+系统悬浮窗' not in D,
    '07 Top-right Done stays outside scroll content':
        'titleContent = {' in D and 'AppButton(onClick = onClose' in D and
        D.index('AppButton(onClick = onClose') < D.index('verticalScroll(rememberScrollState())'),
    '08 Storage entry has no subtitle':
        re.search(r'AppListRow\("存储空间管理",\s*onClick\s*=\s*onStorage', S) is not None and
        '设备空间占比' not in S,
    '09 Both history clearing paths have confirmation':
        S.count('ConfirmClearSearchHistory(user)') == 2 and
        S.count('onClick = { clearHistoryConfirmation = true }') == 2 and
        'role = GlasmioAlertButtonRole.Destructive' in S and
        S.count('user.clearSearches()') == 1,
    '10 No recursively sampled GlassSurface in My toolbar':
        'AppPinnedPage(' in N and 'Text("听歌统计"' in N and
        'GlassSurface(modifier = Modifier.padding(end = 4.dp)' not in N,
    '11 Home grids paginate both charts and featured in pages of 9':
        'charts.items.drop((currentChartPage - 1) * 9).take(9)' in S and
        'featured.items.drop((currentFeaturedPage - 1) * 9).take(9)' in S and
        'onChartPage(currentChartPage + 1)' in S and 'onFeaturedNext' in N and
        'featuredPage by remember(platform)' in N and 'chartPage by remember(platform)' in N,
    '12 Playlist starts on first real platform sort':
        'remember(platform) { mutableStateOf(platform.availableSorts().first()) }' in N and
        'Platform.NETEASE -> listOf(SortType.HOT, SortType.NEW)' in M and
        'if (sort !in p.availableSorts())' in API,
    'Mobile orientation and OEM overlay clamping':
        'lastWindowWidth' in O and 'lastWindowHeight' in O and
        '(availableHeight - params.height).coerceAtLeast(0)' in O and
        'FLAG_NOT_TOUCHABLE' in O,
    'Package, minSdk and version unchanged':
        all(x in (root/'app/build.gradle.kts').read_text(encoding='utf8') for x in [
            'applicationId = "com.apple.android.music"','minSdk = 33',
            'versionName = "3.0"','versionCode = 3']),
    'Fixed must-read prompt retained verbatim in README':
        '请严格按照我的要求进行生成/修复，软件的所有ui等设计风格/语言都必须参考我给你上传的Glasmio-main.zip（https://github.com/NEORUAA/Glasmio 项目源码）、 coui-coui17.zip（ https://github.com/suqi8/coui  项目源码）文件中的样式为准，禁止使用其他设计语言！，如有疑问请先提出，如无疑问，请将优化后的最终完整项目文件zip打包发我，其他地方别动，禁止修改其他任何代码！。' in (root/'README.md').read_text(encoding='utf8'),
}
for name, ok in checks.items():
    print(('PASS ' if ok else 'FAIL ') + name)
assert all(checks.values()), 'A required feature is missing or disconnected'
print(f'{len(checks)} source wiring checks passed. Requires real Android build and device QA.')
