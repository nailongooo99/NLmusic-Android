#!/usr/bin/env python3
"""Offline source wiring checks for 3.3; Android compilation/rendering still required."""
from pathlib import Path
import re
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
read = lambda name: (app / name).read_text(encoding="utf8")
player, panel, model, overlay, rules, download, engine, screen, settings, policy = map(read, (
    "FullPlayer.kt", "DesktopLyricsSettings.kt", "MusicModels.kt", "DesktopLyricsOverlay.kt",
    "SongDownloadConfig.kt", "SongDownloads.kt", "UserApiEngine.kt", "Screens.kt",
    "SettingsDetail.kt", "LyricDisplayPolicy.kt"))
gradle = (root / "app/build.gradle.kts").read_text()
tiers = re.findall(r'^\s*\w+\("([^"]+)", "[^"]+"\)[,;]', rules, re.M)
checks = {
    "developer identity": 'AppListRow("开发者", detail = "酷安@nailongooo")' in settings,
    "gear follows favorite in the same header and both layouts": player.index('AppIcon("gearshape", "歌词设置"') > player.index('user.addFavorite(song)')
        and player.count('onLyricSettings = if (pane == PlayerPane.LYRICS)') == 2
        and player.count('PlayerLyricsSettingsDialog(user)') == 2,
    "theme-native dialog and picker": all(x in panel for x in ('fun PlayerLyricsSettingsDialog(', 'DesktopSlider("歌词字体大小"',
        'AppAlertDialog(onDismissRequest = onClose, title = "歌词设置")', 'GlasmioColorPicker(', 'io.github.suqi8.coui.kmp.basic.ColorPicker(')),
    "bounded integer size and explicit save": 'size.coerceIn(1, 200)' in policy
        and 'fontText.toIntOrNull()?.takeIf { it in 1..200 }' in panel
        and 'user.settings.copy(playerLyrics = draft.copy(fontSize = valid).normalized())' in panel,
    "persist independent player colors and font": all(model.count(x) >= 2 for x in
        ('"playerLyric.fontSize"', '"playerLyric.playedColor"', '"playerLyric.unplayedColor"'))
        and 'playerLyrics = next.playerLyrics.normalized()' in model,
    "selected colors are used for active, past, future and unsung words": all(x in player for x in (
        'past = active >= 0 && line.startMs < lines[active].startMs', 'if (active || past) playedInk else unplayedInk',
        'baseInk = unplayedInk', 'color = if (timed) unplayedInk else shape.color', 'val base = baseInk')),
    "size affects glyph layout and secondary text, not playback time": 'fontSize = fontSize.sp' in player
        and 'secondarySize.sp' in player and 'remember(line, shape.fontSize)' in player
        and 'player.lyricClockAnchor(now)' in player,
    "scroll blur follows the saved browsing option; halo stays enabled": '(!appearance.clearBlurWhileBrowsing || !browsing)' in player
        and 'if (active && AppleLyricsPreset.glowEnabled)' in player
        and 'active, !pauseLyricMotion, shape' in player,
    "translation comes from the same lyric cue and is prioritized": 'group.translation' in overlay
        and 'text.append(translated)' in overlay and 'RelativeSizeSpan(.75f)' in overlay
        and 'if (groups.first().translation.isNotBlank()) 2 else 1' in overlay,
    "single-line means one cue; translation gets its own rows": 'if (prefs.singleLine) 1 else prefs.maxLines.coerceIn(1, 5)' in overlay
        and 'val visibleRows = if (bilingual) rows else originalRows' in overlay
        and 'StaticLayout.Builder.obtain' in overlay,
    "timed sweep never paints translation": 'widget.setCue(string, timed, color, display.timedLength, display.primaryStart)' in overlay
        and 'if (offset >= timedEnd) break' in overlay
        and 'coerceAtMost(minOf(timedEnd, paragraph.text.length))' in overlay,
    "all seven tiers and descending bounded slice": tiers == ['128k','320k','flac','flac24bit','atmos','atmos_plus','master']
        and 'entries.take(ordinal + 1).asReversed() else listOf(this)' in rules,
    "optional persistent fallback and unchanged default quality": 'val allowLowerQuality: Boolean = true' in rules
        and model.count('"download.allowLowerQuality"') == 2 and 'Text("自动降低下载音质")' in screen
        and 'DownloadQuality.fromId(stringPreference("download.quality", "320k"))' in model,
    "retry catches only explicit candidate failures": 'catch (failure: DownloadQualityUnavailable)' in rules
        and 'return attempt(candidate, index)' in rules
        and 'if (index == candidates.lastIndex)' in rules
        and 'currentCoroutineContext().ensureActive()' in download,
    "download uses configured source policy and never changes selected default": 'selectDownloadSource(song)' in download
        and 'downloadSource = source' in download and 'ordered.filter { it == downloadSource }' in engine and 'mode.groups(custom.isNotEmpty())' in engine
        and 'settings.copy(quality = quality)' in download and 'updateDownloadSettings' not in download,
    "failure cleans staging, validates actual audio, and publishes actual candidate": all(x in download for x in (
        'raw?.delete()', 'tagged?.delete()', 'verifyAudio(original, song, settings.quality)', 'DownloadRules.id3AudioOffset(header)',
        'song.platform.key, song.id, settings.quality.id)', 'published.set(it)', 'quality = quality, status = DownloadStatus.RUNNING')),
    "signed R8 release and app identity unchanged": all(x in gradle for x in ('signingConfig = signingConfigs.getByName("debug")',
        'isMinifyEnabled = true','proguard-android-optimize.txt','applicationId = "com.apple.android.music"',
        'minSdk = 33','versionName = "3.5"','versionCode = 8')),
}
for title, passed in checks.items():
    print(("PASS " if passed else "FAIL ") + title)
assert all(checks.values())
print(f"{len(checks)} focused source invariants passed")
