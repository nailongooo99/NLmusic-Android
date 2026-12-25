from pathlib import Path
from ui_resource_source import resolve_static_ui
import xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(name): return resolve_static_ui((app / name).read_text())
checks = {
    "deferral persistence": ("UpdateManager.kt", ["skipKey(version)", "deferredVersionThisLaunch", ".commit()", "UpdateDeferralPolicy.remaining"]),
    "lyric offset main": ("FullPlayer.kt", ["user.lyricOffset(song, player.queueOriginTrack)", "shiftedLyrics(raw, offset)"]),
    "lyric offset brush": ("BrushLyrics.kt", ["user.lyricOffset", "shiftedLyrics(raw, offset)"]),
    # Build63 moved the calculation into a shared, bounded timeline helper.
    # Keep checking the whole desktop path (generation -> offset -> raw clock -> lookup),
    # not the old inlined subtraction or a bare helper name.
    "lyric offset desktop": ("DesktopLyricsOverlay.kt", [
        "Triple(song?.libraryKey, player.queueOriginTrack?.libraryKey, user.lyricOffsetGeneration)",
        "user.lyricOffset(it, player.queueOriginTrack)",
        "val offset = offsetCacheValue",
        "val position = lyricTimelinePosition(rawPosition.toLong(), offset)",
        "LyricsParser.activeIndex(lines, position)",
        "widget.updateClock(position.toLong())",
    ]),
    "lyric offset shared clock": ("SongLyricOffset.kt", [
        "internal fun lyricTimelinePosition(positionMs: Long, offsetMs: Int): Long",
        "positionMs.coerceIn(0L, Int.MAX_VALUE.toLong()) - offsetMs.coerceIn(-60000, 60000)",
    ]),
    "predictive cancel": ("NLBackHandler.kt", ["PredictiveBackHandler", "events.collect", "gestureEnd?.invoke(committed)", "Animatable(last).animateTo(0f"]),
    "recognition modes": ("SongRecognition.kt", ['selectMode("mix")', 'selectMode("projection")', 'selectMode("desktop")']),
    "capture cleanup": ("RecognitionCaptureService.kt", ["registerCallback", "releaseProjection()", "recorder.release()", "stopForeground"]),
    "membership details": ("NeteaseAccountSession.kt", ["redplus", "associator", "membershipExpiresAt"]),
    "sleep boundary": ("AudioPlayer.kt", ["sleepWaitingForEnd", "finishSleepTimer()", "sleepExtendToEnd"]),
    "artist split": ("ArtistBrushScreens.kt", ["艺人百科", 'artistTab == "albums"', 'artistTab == "songs"']),
    "archive extension": ("ListenSave.kt", ['AUDIO_EXTENSION = "NLmusicYinyue"']),
    "download verification": ("SongDownloads.kt", ["fullRange", "verifyBilibiliAudio", "rejected += selected.url", "nlmusicArchiveFormat"]),
    "timestamps": ("MusicApi.kt", ["updatedAt", "stampFetched()", "savedAt"]),
    "avatar picker": ("MusicAccounts.kt", ["avatarPicker", "membershipDisplay"]),
    "transparent controls": ("ColorOsWidgets.kt", ["LocalTransparentBackgroundControls", "Color.Transparent"]),
    "scale reset": ("Screens.kt", ["uiScalePercent = 90", "恢复默认（90%）"]),
}
for label, (name, tokens) in checks.items():
    assert all(t in read(name) for t in tokens), label
    print("PASS source wiring:", label)
assert not (app / "PlayerMvBackdrop.kt").exists()
brush = read("ArtistBrushScreens.kt")
assert "if (verticalMode && pageActive && foreground) player.enterBrushOrder" in brush
assert "if (!verticalMode || !pageActive || !foreground) return@LaunchedEffect" in brush
assert "var verticalMode by remember(feedKey) { mutableStateOf(false) }" in brush
ET.parse(root / "app/src/main/AndroidManifest.xml")
assert "android.enableR8.fullMode=true" in (root / "gradle.properties").read_text()
assert "minSdk = 33" in (root / "app/build.gradle.kts").read_text()
print("PASS MV removal, list-mode passive / explicit vertical brush, manifest XML, R8 and minSdk")
