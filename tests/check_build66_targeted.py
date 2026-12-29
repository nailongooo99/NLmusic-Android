"""Scope and integration regression checks; these do not replace Android compilation."""
from pathlib import Path
import re
root=Path(__file__).resolve().parents[1]
base=root/'app/src/main/java/com/apple/android/music'
read=lambda f:(base/f).read_text()
s=read('Screens.kt')
q=read('LibraryQuickActions.kt')
row=s[s.index('internal fun SongRow('):s.index('fun PlatformSelector(')]
assert row.index('user.addFavorite(song)') < row.index('AppIcon("ellipsis"')
assert row.index('DownloadConfirmations.song(song, user.downloadSettings)') < row.index('AppIcon("ellipsis"')
assert 'QuickAction("下载歌曲"' not in q and 'QuickAction(if (user.isFavorite' not in q
assert all(f'add(QuickAction("{x}"' in q for x in ('MV','成绩单','曲谱'))
assert 'song.platform == Platform.KUGOU' not in q
x=read('SongExtraDialog.kt')
assert 'resolveKugouExtraTrack(song)' in x and 'songExtras(target,' in x
assert 'KugouSheetViewer' in x and 'KugouMvViewer' in x and 'openOfficialPage' not in x
v=read('KugouExtraViewer.kt')
assert 'WebView(context)' in v and 'allowFileAccess = false' in v and 'onRelease' in v
assert 'officialSheetUrl' in v and 'VideoView(ctx)' in v and 'stopPlayback()' in v
a=read('KugouAccountAdapter.kt')
assert all(t in a for t in ('/kmr/v1/audio/mv','/v1/video','/v2/interface/index','/v1/get_list','/playhistory/v1/get_songs','/playhistory/v1/upload_songs','AES/CBC/PKCS5Padding'))
assert 'verifiedSession(MusicAccountProvider.KUGOU) == raw' in a
m=read('MusicAccounts.kt')
assert 'show_cloud:${provider.id}:$id", true' in m and 'ownsKugou(owner)' in m
assert 'R.string.ui_cloud_visible' in m and '在我的页面显示云盘' in (root/'app/src/main/res/values/strings_interface.xml').read_text() and 'biliHistoryEnabled()' in m
n=read('MainActivity.kt')
# Actions #68: the Compose sync effect must have a live provider-specific ID
# declaration in scope, before it is used, to restart when the user switches accounts.
qishui_id = re.search(
    r'\bval\s+qishuiProfileId\s*=\s*accountSummaries\.firstOrNull\s*\{\s*it\.provider\s*==\s*MusicAccountProvider\.QISHUI\s*\}\s*\?\.neteaseProfile\?\.id',
    n,
)
qishui_sync = n.index('LaunchedEffect(qishuiAccountCookie != null, qishuiProfileId, accountSyncActive, statsRefresh)')
assert qishui_id is not None and qishui_id.end() < qishui_sync, 'Qishui sync identity is missing or declared after its use'
assert '60_000L - (android.os.SystemClock.elapsedRealtime() - started)' in n
assert 'showNeteaseCloud' in n and 'showKugouCloud' in n and 'KugouCloudScreen' in n
assert 'lastSearchPlatformKey = searchPlatform.key' in n and 'platform = searchPlatform,' in n
assert 'searchAllPlatforms = user.settings.lastSearchAllPlatforms ?: user.settings.defaultSearchAllPlatforms' in n
assert 'homePlatformKey = it.key' in n
model=read('MusicModels.kt')
assert 'boolPreference("lyricPush.xiaomiIsland", true)' in model
assert 'lastSearchPlatformKey' in model and 'lastSearchAllPlatforms' in model
assert 'getBoolean(provider.id, true)' in read('PlatformPlaybackReporter.kt')
p=read('PageNavigation.kt')
assert '"settings:xiaomiIsland", "settings:colorOsIsland" -> "settings:playback"' in p
island=read('IslandLyrics.kt')
assert all(t in island for t in ('Lifecycle.Event.ON_RESUME','POST_NOTIFICATIONS','IslandTextPolicy.window','leftCoverChars','rightChars','shareData','setContentIntent','dismissMs'))
assert 'onSection("xiaomiIsland")' in s and 'onSection("colorOsIsland")' in s
assert 'android.enableR8.fullMode=true' in (root/'gradle.properties').read_text()
gradle=(root/'app/build.gradle.kts').read_text()
assert all(t in gradle for t in ('applicationId = "com.apple.android.music"', 'minSdk = 33','isMinifyEnabled = true','isShrinkResources = true'))
assert 'coui-2.3.0.zip文件中的样式为准' in (root/'README.md').read_text()
print("PASS Build66 source wiring, provider contracts, navigation, R8 identity (not Android execution)")
