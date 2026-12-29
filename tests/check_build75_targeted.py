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
qq=s('CurrentQqSession.kt')
for token in ('followRedirects(false)','followSslRedirects(false)','X-QQ-Session','Authorization','login/status','require(SafeNet.validHttps','SourceAddressPolicy.allowed','raw.optBoolean("drm")','preview'):
    assert token in qq,token
assert 'qualityMembershipKey' in s('QishuiProvider.kt') and 'qishuiProfileWithKnownQuality' in s('MusicAccounts.kt')
assert 'MAX_DEFER_MS = 900L' in s('InteractionNetworkGate.kt')
assert 'awaitIdleOnWorker()' not in s('SongDownloads.kt')
assert 'awaitIdleOnWorker()' not in s('AudioPlayer.kt').split('override fun read(buffer: ByteArray, offset: Int, length: Int): Int {',1)[-1].split('override fun getUri()',1)[0]
assert 'scroll.state.heightOffset - before' in s('ColorOsUi.kt')
assert 'followScroll = false' in s('ColorOsUi.kt')
assert 'rememberCOUIFlingBehavior' in s('AppScrollPhysics.kt')
for file in ('COUIFlingBehavior.kt','COUIOverScroller.kt','OverscrollFactory.kt','ScrollEdgeHaptic.kt'):
    assert (src/'coui23'/file).is_file()
print('PASS: authorized QQ, Qishui retention, bounded deferral and COUI source contracts')
