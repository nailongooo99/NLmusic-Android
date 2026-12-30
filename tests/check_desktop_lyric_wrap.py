#!/usr/bin/env python3
"""Verify source wiring; actual Android layout and karaoke rendering require device tests."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/apple/android/music"
read = lambda name: (src / name).read_text()
overlay = read("DesktopLyricsOverlay.kt")
model = read("MusicModels.kt")
settings = read("DesktopLyricsSettings.kt")
backup = read("BackupPersonalization.kt")
assert 'val wrapMode: String = DesktopLyricWrapPolicy.JUMP' in model
assert model.count('"desktopLyric.wrapMode"') == 2
assert 'DesktopLyricWrapPolicy.normalize(next.desktop.wrapMode)' in model
assert '"desktopLyric.wrapMode" to "String"' in backup
assert 'DesktopLyricWrapPolicy.normalize(checked as? String)' in backup
assert 'AppSegmentedControl(' in settings and 'selected = s.wrapMode' in settings
assert 'update { it.copy(wrapMode = value) }' in settings
assert 'DesktopLyricWrapPolicy.visibleIndices(index, lines.size, allowed, prefs.wrapMode)' in overlay
assert 'if (prefs.singleLine) 1 else prefs.maxLines.coerceIn(1, 5)' in overlay
assert 'indices.indexOf(index)' in overlay
assert 'display.primaryStart + display.primaryLength' in overlay
assert 'widget.setCue(string, timed, color, display.timedLength, display.primaryStart)' in overlay
assert 'var offset = timedStart' in overlay and 'if (offset >= timedEnd) break' in overlay
assert 'minOf(timedEnd, paragraph.text.length)' in overlay
assert 'if (prefs.animate && !alternating' in overlay
assert 'lastIndex = -2' in overlay
assert 'RelativeSizeSpan(.75f)' in overlay
assert 'val visibleGroups = groups.take' in overlay
for f in (root / "app/src/main/res").glob("values*/strings_interface.xml"):
    keys = {item.attrib["name"] for item in ET.parse(f).getroot()}
    assert all("desktop_lyric_wrap_" + suffix in keys for suffix in ("mode", "jump", "continue", "help")), f
    assert not any(key.startswith("current_qq_") for key in keys), f
print("PASS: preferences, backup, settings UI, glyph range, animation, locale and Current QQ removal wiring")
