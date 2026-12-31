#!/usr/bin/env python3
"""Source wiring regression tests; Kotlin DSP numerical tests run separately under Gradle."""
from pathlib import Path
from ui_resource_source import resolve_static_ui
import hashlib
import re
root=Path(__file__).resolve().parents[1]
app=root/"app/src/main/java/com/apple/android/music"
ref=root/"app/src/main/java/io/github/currencortex/music"
def read(name): return resolve_static_ui((app/name).read_text(encoding="utf-8"))
def must(text,*tokens):
    for token in tokens: assert token in text, token
must(read("MusicModels.kt"), 'BILIBILI("bili"', 'Platform.BILIBILI')
must(read("MusicCatalogAdapters.kt"), 'BilibiliProvider.search(q, page)', 'BilibiliProvider.tracks(collection, page)')
must(read("BilibiliProvider.kt"), '/x/web-interface/wbi/search/type', '/x/player/wbi/playurl', '/x/v3/fav/folder/$path/list',
    '/x/player/wbi/v2', 'subtitle_url', 'ai_type', 'tracks.firstOrNull { it.code==code }',
    'roam-chart', 'roam-explore', 'checkSession(s)', 'qrcode/generate', 'qrcode/poll',
    'checked=rejected.toMutableSet()', 'optJSONObject("data")?.optJSONObject("wbi_img")')
must(read("BilibiliDialogs.kt"), "暂无字幕", 'AppAlertDialog', 'AppButton', 'BilibiliProvider.chooseSubtitle')
must(read("LyricRepository.kt"), 'if (song.platform == Platform.BILIBILI) return Match')
must(read("MusicRuntime.kt"), 'if (origin.platform != Platform.BILIBILI) {', 'if (session.beginCrossPlatformFallback())', 'session.nextAlternative()')
must(read("MediaResponsePolicy.kt"), 'domain.endsWith(".bilivideo.com")')
must(read("MusicResourceCache.kt"), 'track.platform != Platform.BILIBILI')
must(read("VendorAudioEffects.kt"), '音频音效系统', 'AdaptiveAudioControls()')
must(read("AdaptiveAudioControls.kt"), '十段均衡器', '动态 EQ', '音色方向', '效果强度', '响应速度', '虚拟低频', '马达驱动',
    'AppSwitchPreference', 'AppSlider', 'AppButton')
must(read("LyricRhythmRenderers.kt"), 'AdaptiveAudioProcessor(AdaptiveAudioPreferences::effective, haptics)', 'adaptive, TeeAudioProcessor')
must(read("AudioPlayer.kt"), 'hapticSlots[deck]?.poll(deck.currentPosition*1000L,period)', 'deck?.isPlaying == true', 'stopHaptics()')
must((root/"app/src/main/AndroidManifest.xml").read_text(), 'android.permission.VIBRATE')
must((ref/"data/settings/AdaptiveAudioSettings.kt").read_text(), 'listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)')
must((root/"gradle.properties").read_text(), 'android.enableR8.fullMode=true')
must((root/"app/build.gradle.kts").read_text(), 'minSdk = 33','applicationId = "com.apple.android.music"','isMinifyEnabled = true','isShrinkResources = true')
must((root/".github/workflows/release.yml").read_text(), 'scripts/build_signed_release.sh')
print("PASS: Bilibili/adaptive-audio source wiring, provider isolation and R8 release invariants")
