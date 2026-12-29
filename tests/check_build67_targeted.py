from pathlib import Path
root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/com/apple/android/music'
read=lambda n:(src/n).read_text()
viewer=read('KugouExtraViewer.kt')
assert 'KugouExtraMatchPolicy.score' in viewer and 'song.title.trim()' in viewer
assert 'settings.useWideViewPort = true' in viewer and 'settings.builtInZoomControls = true' in viewer and 'settings.displayZoomControls = false' in viewer and 'settings.loadWithOverviewMode = true' in viewer and 'onReceivedHttpError' in viewer
assert "window.dispatchEvent(new Event('resize'))" in viewer and 'display:none' not in viewer.split('private const val SHEET_PRESENTATION_CSS', 1)[-1]
assert 'loadedGeneration != retry' in viewer and 'allowFileAccess = false' in viewer
assert 'KugouMvMetadata.rows' in read('SongExtraDialog.kt')
adapter=read('KugouAccountAdapter.kt')
assert 'KugouMvMetadata.qualities' in adapter and 'filter(::isOfficialMvUrl)' in adapter and 'rawUrls.isEmpty()' in adapter
assert 'verifiedSession(MusicAccountProvider.KUGOU) == raw' in adapter
assert 'code == 20028' in read('KugouCredentialLogin.kt')
assert 'PlayerDockPolicy.validLayer(size.width, size.height)' in read('FullPlayer.kt')
assert 'dock.width.coerceIn(1f, size.width)' not in read('FullPlayer.kt')
assert 'android.enableR8.fullMode=true' in (root/'gradle.properties').read_text()
assert 'minSdk = 33' in (root/'app/build.gradle.kts').read_text()
print('PASS Build67 source wiring and R8 invariants (not Android compilation)')
