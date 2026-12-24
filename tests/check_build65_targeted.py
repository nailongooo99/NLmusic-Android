"""Checks wiring only; JVM tests run separately and Gradle/device verification is essential."""
from pathlib import Path
import xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[1]
base = root / 'app/src/main/java/com/apple/android/music'
read = lambda x: (base / x).read_text()
manifest = ET.parse(root / 'app/src/main/AndroidManifest.xml')
ns = '{http://schemas.android.com/apk/res/android}'
main_activity = next(x for x in manifest.iter('activity') if x.get(ns + 'name') == 'com.apple.android.music.MainActivity')
assert main_activity.get(ns + 'launchMode') == 'singleTask'
assert any(x.get(ns + 'name') == 'android.permission.POST_NOTIFICATIONS' for x in manifest.iter('uses-permission'))
service = read('MediaPlaybackService.kt')
assert service.count('openMainActivity(') == 2
assert 'Looper.myLooper() != Looper.getMainLooper()' in service
assert 'xiaomiIsland.clear()' in service and 'xiaomiIsland.update(' in service
assert 'push.colorOsLockscreen ||' in service and 'needsLyrics' in service
assert 'pushDocumentKey == docKey' in service
assert 'val predictiveBack: Boolean = false' in read('MusicModels.kt')
assert 'boolPreference("predictiveBack", false)' in read('MusicModels.kt')
prefs = read('IslandLyrics.kt')
assert all(x in prefs for x in ['POST_NOTIFICATIONS', 'FocusNotification.buildV3', 'doc.trackKey != track.libraryKey', 'manager.cancel(id)', 'retryAfter'])
assert 'colorOsLockscreen = it, colorOs = it' in prefs
assert 'v1/get_union_vip' in read('KugouAccountAdapter.kt')
assert 'maxByOrNull' in read('KugouMembership.kt')
assert 'Build65Policy.kugouRightLabel' in read('KugouMembership.kt')
quick = read('LibraryQuickActions.kt')
assert 'actions.chunked(4)' in quick
assert all(x in quick for x in ['收藏','下一曲播放','添加到歌单','MV','评论','成绩单','曲谱','查看歌手','查看专辑','下载歌曲'])
screens = read('Screens.kt')
assert 'onLongClick = { longPress(); quickMenu = true }' in screens
assert 'AppIcon("ellipsis", "更多' in screens
assert 'Modifier.rotate(90f)' in screens
assert 'SongExtraDialog(' in quick
assert 'items(current.distinctBy(::copyKey)' in read('MyDownloadsScreen.kt')
brush = read('ArtistBrushScreens.kt')
assert all(x in brush for x in ['mutableStateOf(false)', 'requestScrollToPage(selected)', 'brushWaveModifier', 'VerticalPager(', 'player.requestTrack(track)', 'player.leaveBrushOrder'])
assert 'if (!verticalMode || !pageActive || !foreground) return@LaunchedEffect' in brush
assert 'RuntimeShader(WAVE_SHADER)' in read('BrushWaveTransition.kt')
assert 'Build65Policy.argumentKind(e.getMessage())' in read('EmergencyCrashCollector.java')
assert 'android.enableR8.fullMode=true' in (root/'gradle.properties').read_text()
assert all(x in (root/'app/build.gradle.kts').read_text() for x in ['minSdk = 33', 'isMinifyEnabled = true', 'isShrinkResources = true'])
print('PASS Build65 source wiring / manifest / R8 invariants (not compilation)')
