from pathlib import Path
import hashlib, re, struct
root=Path(__file__).resolve().parents[1]
a=root/"app/src/main/java/com/apple/android/music"
def read(n): return (a/n).read_text()
checks=[
("mic permission and UI", "android.permission.RECORD_AUDIO" in (root/"app/src/main/AndroidManifest.xml").read_text() and "RecognitionDialog(" in read("MainActivity.kt")),
("both recognition routes", "KugouAccountAdapter.match" in read("SongRecognition.kt") and "NeteaseFingerprinter" in read("SongRecognition.kt")),
("local audio bounded decode", "MediaCodec" in read("RecognitionAudioFile.kt") and "MediaExtractor" in read("RecognitionAudioFile.kt")),
("Kugou QR and encrypted account storage", "KugouNativeQr" in read("MusicAccounts.kt") and "MusicAccountProvider.KUGOU" in read("CookieAccountDialog.kt") and "AES/GCM/NoPadding" in read("MusicAccounts.kt")),
("four postures and hardware source", all(s in read("FoldWindow.kt") for s in ["Normal","Flat","Book","Tabletop","WindowInfoTracker","FoldingFeature"])),
("fold player components", "FoldRow(" in read("FullPlayer.kt") and "FoldColumn(" in read("FullPlayer.kt") and "TabletopClock(lyricInk)" in read("FullPlayer.kt") and "FoldRow(" in read("player/immersive/ImmersivePlayerScreen.kt") and "FoldColumn(" in read("player/immersive/ImmersivePlayerScreen.kt")),
("runtime-only debugging and measured frames", "FrameMetrics.TOTAL_DURATION" in read("DeveloperOverlay.kt") and "TYPE_APPLICATION_OVERLAY" in read("DeveloperOverlay.kt") and "versionTapCount>=7" in read("SettingsDetail.kt")),
("render gates", "val motionAllowed = settledMotionAllowed && !DebugRender.pauseDecoration" in read("MainActivity.kt") and "materialAllowed && !DebugRender.disableMaterial" in read("MainActivity.kt") and "GlassRenderPolicy.liveCapture(materialAllowed, !DebugRender.disableMaterial)" in read("MainActivity.kt") and "DebugRender.lyrics" in read("FullPlayer.kt")),
("real PCM bridge", "NeteaseOriginalAudioProcessor(" in read("LyricRhythmRenderers.kt") and "KugouOriginalAudioProcessor(" in read("LyricRhythmRenderers.kt")),
("account-scoped prediction", "preloadedAccount" in read("AudioPlayer.kt") and "stillAuthorized()" in read("MusicRuntime.kt") and "AudioProbe.inspect" in read("MusicRuntime.kt")),
("authorized VIP route and ten minute cooldown", "vipHint" in read("QishuiProvider.kt") and "10 * 60_000L" in read("QishuiProvider.kt") and "useSigner = signed" in read("QishuiProvider.kt")),
("route telemetry", "eventListenerFactory" in read("SourceTransport.kt") and "responseHeadersEnd" in read("SourceTransport.kt")),
]
for name,passed in checks:
    assert passed,name
    print("PASS",name)
vendor=root/"app/src/main/assets/nlmusic-native"
loader=(root/"app/src/main/java/io/github/currencortex/music/core/media/VendorEffectAssets.kt").read_text()
hashes=dict(re.findall(r'"([^"]+)" to "([a-f0-9]{64})"',loader))
assert len(hashes)==14
for name,digest in hashes.items():
    b=(vendor/name).read_bytes()
    assert hashlib.sha256(b).hexdigest()==digest,name
    if name.endswith(".so"):
        assert b[:4]==b"\x7fELF" and b[4]==2 and struct.unpack_from("<H",b,18)[0]==183,name
    print("PASS pinned asset",name)
print("PASS source wiring + 14 pinned assets; not an Android compile or device run")
