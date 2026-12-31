from pathlib import Path
root=Path(__file__).resolve().parents[1]
app=root/'app/src/main/java/com/apple/android/music'
from ui_resource_source import resolve_static_ui
def read(name): return resolve_static_ui((app/name).read_text())
checks={
 'Bilibili extended DASH': ('BilibiliProvider.kt', ['"4048"', 'optJSONObject("flac")', 'optJSONObject("dolby")','BilibiliAudioPolicy.eligible','nlmusicActualQuality']),
 'Bilibili archive dedicated audio': ('SongDownloads.kt',['BilibiliProvider.resolve(song','audioOnly = true','verifyBilibiliAudio','selected.actualQuality']),
 'Bilibili actual chart images': ('BilibiliProvider.kt',['fun charts()', 'item.copy(cover =','feed.chart']),
 'Encrypted multi-account': ('BilibiliSessionStorage.kt',['"accounts"','AES/GCM/NoPadding','noBackupFilesDir']),
 'Official hosted password authorization': ('BilibiliWebLoginDialog.kt',['https://passport.bilibili.com/login','BilibiliProvider.authorizeWeb','MIXED_CONTENT_NEVER_ALLOW']),
 'Unified account refresh and playlist search': ('MainActivity.kt',['BilibiliProvider.sessionGeneration','syncBilibiliLibrary','playlistSearchItems','OfflineHomeScreen']),
 'Account recheck and retry': ('MusicAccounts.kt',['checkAllAccounts()','retryAllSync()','lastSync(provider']),
 'Health routing': ('UserApiEngine.kt',['SourceHealth.score','SourceHealth.record','SourceHealth.cooling','reportResolutionPhase']),
 'Secondary playlist sorting': ('Screens.kt',['次级排序','secondSort','favoriteSecondSort','playCounts']),
 'Offline complete cache only': ('MusicResourceCache.kt',['allCompleteTracks','cache.isCached(url, 0, length)','nlmusicCachedOnly']),
 'Existing liquid navigation morph': ('MeloxBottomChrome.kt',['GlasmioNavigationBar','GlasmioFloatingSearchButton','compactProgress']),
}
for name,(file,tokens) in checks.items():
 assert all(token in read(file) for token in tokens),name
 print('PASS',name)

assert not (app/"PlayerMvBackdrop.kt").exists()
assert "PlayerMvAction" not in read("FullPlayer.kt") + read("player/immersive/ImmersivePlayerScreen.kt")
print("PASS MV removal")
