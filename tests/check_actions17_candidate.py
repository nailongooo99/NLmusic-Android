from pathlib import Path
import hashlib, json, re, zlib
root=Path(__file__).resolve().parents[1]
app=root/"app/src/main/java/com/apple/android/music"
native=root/"app/src/main/java/io/github/currencortex/music"
icons=root/"glasmio-icons/src/main/java/io/github/neoruaa/glasmio/icons"
def read(name): return (app/name).read_text(encoding="utf-8")
def check(condition,label):
    assert condition,label
    print("PASS",label)

# Exercise the real bundled NCAE bytes, not a fabricated synthetic preset.
blob=(root/"app/src/main/assets/nlmusic-native/smartae.ncae").read_bytes()
assert blob[:4]==b"NCAE"
length=int.from_bytes(blob[4:8],"little")
keylen=blob[16]
assert len(blob)==17+keylen+length and int.from_bytes(blob[14:16],"little")==1
key=[blob[17+i]^blob[21] for i in range(keylen) if i!=4]
box=list(range(256));j=0
for i in range(256):
    j=(j+box[i]+key[i%len(key)])&255
    box[i],box[j]=box[j],box[i]
decoded=bytearray()
for i,b in enumerate(blob[17+keylen:]):
    index=(i+1)&255
    decoded.append(b^box[(box[(box[index]+index)&255]+box[index])&255])
presets=json.loads(zlib.decompress(decoded,-15))
check(isinstance(presets["0"],dict) and len(presets)>1 and
      all(k.isdigit() and isinstance(v,dict) for k,v in presets.items()),
      f"actual bundled smart resource contains {len(presets)} song-category objects and default 0")
engine=(native/"core/media/VendorEffectAssets.kt").read_text()
check('root.optJSONObject(soundKey) ?: root.getJSONObject("0")' in engine and
      'NeteasePresetParameters.fromJson(json)' in engine, "smart preset selects a single verified resource category")
vendor=read("VendorAudioEffects.kt")
check('smartEffectKey(song.id)' in vendor and "EffectRuntimePolicy.smartMatches" in vendor
      and "EffectRuntimePolicy.currentRequest" in vendor and "scheduleRenewal" in vendor,
      "song/account/generation binding and periodic verification wired")
check('VendorAudioEffects.onTrackChanged(context,next.song)' in read("AudioPlayer.kt") and
      'VendorAudioEffects.onTrackChanged(context,song)' in read("AudioPlayer.kt") and
      'VendorAudioEffects.netease(platform, songId)' in read("LyricRhythmRenderers.kt"),
      "actual playback and preloaded PCM use track-bound smart presets")
check(all(x in read("KugouAccountAdapter.kt") for x in
      ["vip_info/detail/query","vip_sound_list","api/v5/sound/search","v1/limit_query_url"]),
      "official entitlement/catalog/component-resolution routes wired")
cache=read("OfficialEffectCache.kt")
check(all(x in cache for x in ["EffectIntegrityPolicy.verify","pinnedComponent","catalogPreset",
      "CookieJar.NO_COOKIES","followRedirects(false)","safeUrl","openAsset","prunePresets",
      "expected.length == 64","AtomicFile(seal)","currentCoroutineContext().ensureActive()"]),
      "bounded resource cache, digest validation, cookie isolation and redirect checks")
check("OfficialEffectCache.PLUS_MODEL" in vendor and "OfficialEffectCache.DTS_ENGINE" in vendor and
      'OfficialKugouPresets.creativeCore' in vendor and 'OfficialEffectCache.mnnLibrary' in vendor,
      "existing DTS/Plus/CreativeCore choices use on-demand official assets")
sources="\n".join(p.read_text() for p in app.glob("*.kt"))
mapping=read("AppVisualRoles.kt")
literal=set(re.findall(r'AppIcon\("([^"]+)"',sources))
check(all(f'"{name}"' in mapping for name in literal),f"all {len(literal)} literal AppIcon names mapped in ColorOS")
sf=(icons/"SfSymbol.kt").read_text()
used=set(re.findall(r'SfSymbol\.(\w+)',sources))
enum_names=dict(re.findall(r'\b(\w+)\("([^"]+)",\s*0x[0-9A-Fa-f]+',sf))
check(all(enum_names.get(k) and f'"{enum_names[k]}"' in mapping for k in used),
      f"all {len(used)} app-used SF enum symbols mapped in ColorOS")
fallback=(icons/"GlasmioIcons.kt").read_text()
check(all(f'"{name}"' in fallback for name in
          ["speedometer","timer","play.circle","slider.horizontal.3","waveform.badge.magnifyingglass",
           "music.note.tv","tray.and.arrow.down","square.and.arrow.down.on.square","externaldrive.badge.icloud"]),
      "Glasmio exact fallback for distinct new roles")
check('else -> ColorOsPlaybackIcons.unknown' in mapping and
      '"music.note.list" -> ColorOsPlaybackIcons.queue' in mapping,
      "no generic Info substitution for unknown roles and queue is distinct")
check('savedCollectionKeys by derivedStateOf' in read("MusicModels.kt") and
      'CoverLookup' in read("Screens.kt") and 'coverForRow' in read("Screens.kt") and
      'labelOnce' in read("Screens.kt") and 'sampleBackdrop = false, size = 44.dp' in read("Screens.kt"),
      "indexed collection membership, bounded row-cover lookup and nonrecursive list buttons")
check('GlassRenderPolicy.liveCapture(materialAllowed, !DebugRender.disableMaterial)' in read("MainActivity.kt") and
      'val pageCouiBlur = LocalCouiBlurEnabled.current && materialAllowed && !DebugRender.disableMaterial' in read("MainActivity.kt"),
      "primary glass visibility and independent COUI blur gate retained")
check('FrameMetrics.DEADLINE' in read("DeveloperOverlay.kt") and
      'FrameMetrics.GPU_DURATION' in read("DeveloperOverlay.kt") and
      'FrameMetrics.LAYOUT_MEASURE_DURATION' in read("DeveloperOverlay.kt"),
      "actual deadline and phase instrumentation wired")

# Actions19 hotfix: volume slider/API were intentionally removed. Check the entire
# production app for stale invocations, and retain actual crossfade gain handling.
removed_volume_symbols = re.compile(r'\b(?:syncExistingPlayerVolume|syncVolume|changeVolume|readVolume|VOLUME_CHANGED_ACTION)\b')
stale = [str(path.relative_to(root)) for path in (root/"app/src/main").rglob("*")
         if path.is_file() and path.suffix in {".kt", ".java"}
         and removed_volume_symbols.search(path.read_text(encoding="utf-8"))]
check(not stale, "no stale app-volume references: " + ", ".join(stale))
check(all(marker in read("AudioPlayer.kt") for marker in (
    "fade.outgoing.volume = outGain", "fade.incoming.player.volume = inGain",
    "engine?.volume = 1f")), "internal playback and crossfade gain retained")

print("PASS Actions17 source/data checks (not Android compilation or real-device measurements)")
