#!/usr/bin/env python3
"""Hotfix2 source/resource contracts. Device tests are documented separately."""
from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
src=root/"app/src/main/java/com/apple/android/music"
def read(name): return (src/name).read_text()
m,o,d,u,r,s,f,b=map(read,["MusicModels.kt","DesktopLyricsOverlay.kt","DesktopLyricsSettings.kt","MyDownloadsScreen.kt","MusicRuntime.kt","SongDownloads.kt","FullPlayer.kt","BackupPersonalization.kt"])
checks={
 "capture default and surface isolation": 'val hideOnCapture: Boolean = false' in m and 'boolPreference("desktopLyric.hideOnCapture", false)' in m and 'setSecure(true)' in o and 'FLAG_SECURE' not in o and 'secureDrawingOnly' in o,
 "confirmation uses frozen duration": 'cleanupConfirmMonths = cleanupMonths' in u and 'confirmedMonths' in u and 'clearOlderThan' in u and u.count('clearOlderThan') == 1,
 "bounded download fallback": 'beginDownloadFallback()' in r and '150_000L' in r and 'playbackRecovery = true' in s and 'SourceMediaCheck.ready(app, candidate)' in s and 'PlaybackRecoveryFiles' in s,
 "private file provider": 'android:exported="false"' in (root/"app/src/main/AndroidManifest.xml").read_text() and (root/"app/src/main/res/xml/playback_recovery_paths.xml").is_file(),
 "metadata preference and backup": 'retainMetadataWhenIdle: Boolean = true' in m and 'retainMetadataWhenIdle' in d and 'retainMetadataWhenIdle' in b and 'chromeVisible || retainMetadata' in f,
 "same wave both directions": 'waveOpening = tapWave' in f and 'tween(2400' in f,
 "R8 full": 'android.enableR8.fullMode=true' in (root/"gradle.properties").read_text(),
}
resources=[]
for p in (root/"app/src/main/res").glob("values*/strings_interface.xml"):
    elems=ET.parse(p).getroot()
    names=[e.attrib["name"] for e in elems if e.tag=="string"]
    assert len(names)==len(set(names)),p
    resources.append(set(names))
checks["six locale resource keys match"]=len(resources)==6 and all(x==resources[0] for x in resources)
for name,ok in checks.items(): print("PASS" if ok else "FAIL",name)
assert all(checks.values())
