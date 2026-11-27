#!/usr/bin/env python3
"""Offline playback-chain regressions. Not a live source or Android device test."""
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
KOTLIN = ROOT / 'app/src/main/java/com/apple/android/music'
get = lambda name: (KOTLIN / name).read_text(encoding='utf-8')
engine, source, player, cache = [get(n) for n in ('UserApiEngine.kt', 'RemoteSources.kt', 'AudioPlayer.kt', 'MusicResourceCache.kt')]
runtime, current, safenet = [get(n) for n in ('MusicRuntime.kt', 'CurrentMusicServices.kt', 'UpdateManager.kt')]
js = (ROOT / 'app/src/main/assets/lx-user-api-bridge.js').read_text(encoding='utf-8')
manifest = ROOT / 'app/src/main/AndroidManifest.xml'
ET.parse(manifest)  # Explicitly catches invalid comments inside an XML start tag.
checks = {
    'AndroidManifest.xml parses and permits LX HTTP media': 'usesCleartextTraffic="true"' in manifest.read_text(),
    'LX standard inited event accepted without status field': '!info.has("status") || info.optBoolean("status", true)' in engine,
    'LX sources validated by advertised action and quality': 'actions.optString(it) == "musicUrl"' in engine and 'requested.lowercase() !in availableQualities' in engine,
    'actual HTTP(S) music URL is not rewritten': 'return mediaUrl.replace' not in js and 'url: mediaUrl' in js,
    'private/local music hosts rejected': 'fun validAudio' in safenet and 'localhost' in safenet and '.endsWith(".local"' in safenet,
    'user-supplied JS evaluated before optional cloud candidates': 'user.customScriptUrls + cloud.sourceUrls' in engine,
    'cloud Markdown links and cached plain JS URLs both parsed': 'parseIndex(text: String)' in source and 'urls.findAll(line)' in source,
    'HTTPS-only source JS downloads': 'SafeNet.validHttps(value)' in source and 'SafeNet.read(link' in engine,
    'HTTP source API GET/POST form and multipart supported': 'options.optJSONObject("form")' in engine and 'options.optJSONObject("formData")' in engine,
    'binary source HTTP response round-trips as bytes': 'binaryBase64' in engine and 'b64ToBytes(payload.binaryBase64)' in js,
    'source callback response includes url, source, and type': "action: 'musicUrl', info: { musicInfo: info, type: quality }" in js,
    'failed expired URL is not reused': 'session.rejectedUrls' in runtime and 'uri in rejectedUrls' in engine,
    'cloud refresh bounded to one retry': 'session.shouldRefreshIndex(indexIsEmpty = true)' in runtime,
    'cross-platform alternatives require song/artist/duration match': 'verifiedVersionMatch(' in runtime,
    'NetEase 128/320/FLAC quality maps to actual request levels': 'quality.lowercase(java.util.Locale.ROOT)' in current and '"128k" -> "standard"' in current and '"320k" -> "exhigh"' in current,
    'Media3 accepts HTTP(S) and evicts invalid cache': 'SafeNet.validAudio(uri)' in player and 'invalidateAudioUrl(context, song.playableUri)' in player and 'fun invalidateAudioUrl' in cache,
    'Kotlin error diagnostics support HTTP status': 'httpStatus(error)' in player,
    'original readme prompt untouched': '## 固定必看提示词' in (ROOT / 'README.md').read_text(),
}
for label, okay in checks.items():
    print(('PASS' if okay else 'FAIL'), label)
assert all(checks.values()), 'Playback-chain regression detected'
print(f'PASS {len(checks)} offline LX playback pipeline checks; live licensed source still required.')
