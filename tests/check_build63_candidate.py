"""Source-level contract checks only; Android compilation and device tests are separate."""
from pathlib import Path
base = Path(__file__).resolve().parents[1] / "app/src/main/java/com/apple/android/music"
def read(f): return (base / f).read_text()
s = read("MediaPlaybackService.kt")
p = read("PlatformPlaybackReporter.kt")
a = read("AudioPlayer.kt")
l = read("LyricPush.kt")
n = read("MainActivity.kt")
f = read("FullPlayer.kt")
assert s.count('putString("oplus.media.config", "1")') == 2
assert s.count('if (hasLyrics) 101L else 102L') == 2
assert 'put("noLyric", true)' in s and 'MediaMetadata.Builder().apply' in s
assert 'lastClockRevision != player.lyricClockRevision' in s
assert 'pushDocumentKey == docKey' in s and 'serviceLyrics = lines' in s
assert 'Lyricon 词幕' in l and 'Lyricon 词木' not in l
assert 'trackKey", doc.trackKey' in l and 'sessionGeneration", doc.generation' in l
assert 'retryOnConnectionFailure(false)' in p and 'verifiedSession(s.provider) == s.cookie' in p
assert 'consentRevision' in p and 'getBoolean(provider.id, false)' in p
assert 'platformReporter.observe(song, isPlaying' in a and 'platformReporter.finish("finished")' in a
assert 'KugouMembership.parse(vipDetail(normalized))' in read("KugouAccountAdapter.kt")
assert 'maxByOrNull' in read("KugouMembership.kt")
assert 'sceneHistory.parentOf(destination)' in n and 'retainedDetailTracks' in n
assert 'val expansion = remember { Animatable(0f) }' in f and 'dockBounds?.value' in f
assert 'PlayerArtworkFlight(player.track, playerExpanded' not in n
assert 'OffsetListeningPreview' in read("DesktopLyricsSettings.kt")
assert 'rollback.commit()' in read("MusicModels.kt")
assert 'lyricTimelinePosition' in read("DesktopLyricsOverlay.kt")
assert 'value.all(Char::isWhitespace)' in read("LyricsData.kt")
print("PASS Build63 source contracts (not Android compilation or runtime)")
