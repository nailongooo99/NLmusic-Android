#!/usr/bin/env python3
"""Build75 pre-Android source contracts; not a replacement for compilation/device tests."""
from pathlib import Path
import re, xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
main=root/'app/src/main'
src=main/'java/com/apple/android/music'
def s(name): return (src/name).read_text()
locales=sorted((main/'res').glob('values*/strings_interface.xml'))
assert len(locales)==6
def parse(file):
    elements=ET.parse(file).getroot()
    values={x.attrib['name']: ''.join(x.itertext()) for x in elements}
    assert len(values)==len(elements), file
    return values
base=parse(main/'res/values/strings_interface.xml')
def placeholders(x): return sorted(re.findall(r'%\d+\$[dsf]',x))
for f in locales:
    data=parse(f)
    assert set(data)==set(base),f
    for k,v in data.items():
        assert placeholders(v)==placeholders(base[k]),(f,k)
print(f'PASS: {len(base)} interface keys × {len(locales)} locales; indexed placeholders agree')
# Current QQ authorization was intentionally removed; the NetEase Current route stays.
for removed in ('CurrentQqSession.kt', 'CurrentQqConnectionDialog.kt', 'CurrentQqQuality.kt'):
    assert not (src/removed).exists(), removed
for file in src.rglob('*.kt'):
    text=file.read_text()
    assert not re.search(r'CurrentQq(Session|ConnectionDialog|Quality)|R\.string\.current_qq_|"current-qq"',text),file
assert not any(key.startswith('current_qq_') for key in base)
assert 'CurrentMusicServices.resolveNetEase' in s('PlaybackSources.kt')
assert 'MusicRuntime.sources(context).resolve' in s('PlaybackSources.kt')
assert 'qualityMembershipKey' in s('QishuiProvider.kt') and 'qishuiProfileWithKnownQuality' in s('MusicAccounts.kt')
assert 'MAX_DEFER_MS = 900L' in s('InteractionNetworkGate.kt')
assert 'awaitIdleOnWorker()' not in s('SongDownloads.kt')
assert 'awaitIdleOnWorker()' not in s('AudioPlayer.kt').split('override fun read(buffer: ByteArray, offset: Int, length: Int): Int {',1)[-1].split('override fun getUri()',1)[0]
assert 'scroll.state.heightOffset - before' in s('ColorOsUi.kt')
assert 'followScroll = false' in s('ColorOsUi.kt')
assert 'rememberCOUIFlingBehavior' in s('AppScrollPhysics.kt')
for file in ('COUIFlingBehavior.kt','COUIOverScroller.kt','OverscrollFactory.kt','ScrollEdgeHaptic.kt'):
    assert (src/'coui23'/file).is_file()
print('PASS: Current QQ removed, Qishui retention, bounded deferral and COUI source contracts')

# Actions #73: both mini players must lock the axis once and update drag on EVERY
# event. Explicit braces prevent ambiguous nesting in Android Lint.
screens=s('Screens.kt')
for entry in ('fun MiniPlayer(', 'fun ColorOsMiniPlayer('):
    section=screens.split(entry, 1)[1]
    gesture=section.split('detectDragGestures(', 1)[1].split('onDragCancel = { releaseSwipe() }', 1)[0]
    drag=gesture.split('onDrag = { change, amount ->', 1)[1].split('onDragEnd = {', 1)[0]
    pattern=(r'(?m)^( +)if \(axis == 0\) \{\n'
             r'\1    axis = if \(kotlin\.math\.abs\(dx\) > kotlin\.math\.abs\(dy\)\) 1 else 2\n'
             r'\1\}\n'
             r'\1drag = if \(axis == 1\) dx\.coerceIn\(-160f, 160f\) else 0f\n'
             r'\1change\.consume\(\)')
    assert re.search(pattern, drag), entry
    assert 'if (dx > threshold) {' in gesture and 'else if (dx < -threshold) {' in gesture, entry
    assert gesture.count('releaseSwipe()') == 1, entry
    assert 'val threshold = 52.dp.toPx()' in gesture, entry
print('PASS: both mini player drag callbacks have explicit, unambiguous control-flow blocks')
