"""Build59 source integration. Runtime gesture/device tests must run on Android."""
from pathlib import Path
from xml.etree import ElementTree as ET
root=Path(__file__).resolve().parents[1]
app=root/'app/src/main/java/com/apple/android/music'
def read(name): return (app/name).read_text()
dl=read('MyDownloadsScreen.kt')
idx=read('DownloadedAudioIndex.kt')
main=read('MainActivity.kt')
back=read('NLBackHandler.kt')
sources=read('PlaybackSources.kt')
background=read('PrimaryPageBackground.kt')
widgets=read('ColorOsWidgets.kt')
motion=(root/'coui-kit/src/main/java/com/itos/coui/slider/CouiSliderMotion.kt').read_text()
slider=(root/'coui-kit/src/main/java/com/itos/coui/slider/Slider.kt').read_text()
glass=(root/'glasmio-ui/src/main/java/io/github/neoruaa/glasmio/ui/GlassControls.kt').read_text().split('fun GlasmioSlider(',1)[1].split('fun GlasmioCard(',1)[0]
checks={
 'batch action only for downloads, not ListenSave': 'if (!listenSave && batchMode)' in dl and 'batchMode && !listenSave' in dl,
 'selection retained by exact committed copy': 'DownloadBatchPolicy.CopyKey(song.libraryKey, song.playableUri)' in dl and 'DownloadBatchPolicy.retain(selected, available)' in dl,
 'batch confirmation uses only selected visible snapshot': 'deleting = current.orEmpty().filter { copyKey(it) in selectedVisible }' in dl and 'val targets = deleting' in dl,
 'exact URI and identity guard': 'key.substringBeforeLast' in idx and 'uri.scheme != "content" || keys.isEmpty()' in idx and 'DocumentsContract.deleteDocument' in idx,
 'single invalidation per batch + concurrent replacement preserved': 'if (removed.isNotEmpty()) changed(removed.map { it.libraryKey })' in idx and 'keys.filter { matches(current[it]) }' in idx,
 'skip active file on main looper, continue after failure': 'DownloadBatchPolicy.inUse(song.playableUri, player.track?.playableUri)' in dl and 'withContext(Dispatchers.Main.immediate)' in idx and 'catch (_: Exception) { failed++ }' in idx,
 'batch selection exits before navigating': 'enabled = pageActive && !listenSave && batchMode' in dl,
 'no Current account, authenticated connector or reporting in runtime': all(not (app/n).exists() for n in ('CurrentMusicSettings.kt','CurrentMusicAccess.kt','CurrentListeningPublisher.kt','CurrentProtocol.kt')) and all(not any(token in f.read_text() for token in ('CurrentMusicAccess','CurrentMusicSettings','CurrentListeningPublisher')) for f in app.rglob('*.kt')),
 'public Current services and LX fallback remain': 'CurrentMusicServices.resolveNetEase' in sources and 'MusicRuntime.sources(context).resolve' in sources,
 'retired private vault only': 'deleteSharedPreferences("nlmusic_current_access_v1")' in read('NLmusicApplication.java') and 'keys.deleteEntry("nlmusic.current.session.v1")' in read('NLmusicApplication.java'),
 'ColorOS direct motion ignores echoes while pressed, snaps to finger': 'directManipulation && pressed' in motion and 'if (directManipulation) position.snapTo(x)' in motion,
 'ColorOS releases without fling, has compatibility path': 'if (directManipulation && !section)' in motion and 'onValueChangeFinished()' in motion and 'directManipulation = true' in widgets and 'spotlightEnabled = !MusicRuntime.startupCompatibilityFallback' in widgets,
 'COUI stationary coordinates, cancellation and throttled haptics': 'if (directManipulation) 0f else touch.translationX.value' in slider and '(onCancelled ?: onFinished).invoke()' in slider and 'now - lastHaptic >= 45L' in slider,
 'Glasmio single recognizer, vertical scroll and 48dp touch target': glass.count('pointerInput(enabled, valueRange, animation)')==1 and 'awaitEachGesture' in glass and 'viewConfiguration.touchSlop' in glass and '.height(48.dp)' in glass,
 'background blur preview debounces; persistence on release': 'delay(90L)' in background and 'previewBlur' in background and 'onValueChangeFinished' in background and 'onValueChangeCancelled' in background,
 'platform API34 progress with Android13 completion fallback': 'Build.VERSION.SDK_INT >= 34' in back and 'BackHandler(enabled = enabled && !predictive)' in back and 'PredictiveBackHandler(enabled = enabled && predictive)' in back,
 'predictive completion guarded and cancel restores': 'events.collect' in back and 'committed = true' in back and 'gestureEnd?.invoke(committed)' in back and 'Animatable(last).animateTo(0f' in back,
 'page preview seeks actual parent; cancel rewinds': 'SeekableTransitionState(destination)' in main and 'pageSeek.seekTo(event.progress' in main and 'pageSeek.snapTo(destination)' in main and 'musicBackSecondary(secondary)' in main and 'EDGE_RIGHT' in main,
 'search uses actual morph and IME gate': 'transition?.seekTo(1f - event.progress' in read('ColorOsUi.kt') and 'transition?.restoreOpen()' in read('ColorOsUi.kt') and '!imeVisible' in read('ColorOsUi.kt'),
 'player and dialogs retain back precedence': 'resetOnCommit = false' in read('FullPlayer.kt') and 'BackHandler(enabled = !target && present)' in read('FullPlayer.kt'),
 'Android manifest opt-in present': ET.parse(root/'app/src/main/AndroidManifest.xml').getroot().find('application').attrib.get('{http://schemas.android.com/apk/res/android}enableOnBackInvokedCallback')=='true',
 'package/API33 & R8 Full preserved': 'applicationId = "com.apple.android.music"' in (root/'app/build.gradle.kts').read_text() and 'minSdk = 33' in (root/'app/build.gradle.kts').read_text() and 'android.enableR8.fullMode=true' in (root/'gradle.properties').read_text(),
}
for name,ok in checks.items():
 print(('PASS ' if ok else 'FAIL ')+name)
assert all(checks.values())
print(f'PASS {len(checks)} Build59 source integration checks (not Android execution)')
