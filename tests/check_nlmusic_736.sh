#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$(pwd)"
out="$(mktemp -d "$ROOT/.test-736.XXXXXXXX")"
trap 'rm -rf "$out"' EXIT
if command -v javac >/dev/null; then
  javac -d "$out" app/src/main/java/com/apple/android/music/LanSyncProtocol.java tests/LanSyncSelfTest.java
  java -cp "$out" com.apple.android.music.LanSyncSelfTest
else
  # Source-file launcher (JDK 21 with compiler module, but no javac binary).
  python3 - "$out" <<'PYJAVA'
from pathlib import Path
import sys
protocol=Path("app/src/main/java/com/apple/android/music/LanSyncProtocol.java").read_text()
test=Path("tests/LanSyncSelfTest.java").read_text()
imports="\n".join(l for l in protocol.splitlines() if l.startswith("import "))
body="\n".join(l for l in protocol.splitlines() if not l.startswith(("import ","package ")))
test=test.replace("import java.util.Arrays;","import java.util.Arrays;\n"+imports)
Path(sys.argv[1],"LanSyncSelfTest.java").write_text(test+"\n"+body)
PYJAVA
  java "$out/LanSyncSelfTest.java"
fi
python3 - "$out" <<'PY'
from pathlib import Path
import re, sys, xml.etree.ElementTree as ET
app=Path('app/src/main')
res=app/'res'
files=[res/'values/strings_interface.xml']+sorted(res.glob('values-*/strings_interface.xml'))
def read(f):
    items=[(e.attrib['name'],e.text or '') for e in ET.parse(f).getroot()]
    assert len(items)==len(dict(items)),f
    return dict(items)
base=read(files[0])
assert len(files)==6 and len(base)>=400
for f in files:
    data=read(f)
    assert data.keys()==base.keys(),f
    for k,v in base.items():
        assert sorted(re.findall(r'%\d+\$[sd]',v))==sorted(re.findall(r'%\d+\$[sd]',data[k])),(f,k)
s=(app/'java/com/apple/android/music/LanRoomSocket.kt').read_text()
assert '"/audio"' not in s and '"/state"' not in s and '"/join"' not in s
assert 'peer.approved' in s and 'lanPrivateAddress' in s and 'Sec-WebSocket-Accept' in s
html=(app/'assets/nlmusic_lan_room.html').read_text()
script=html.split('<script>',1)[1].split('</script>',1)[0]
Path(sys.argv[1],'room.js').write_text(script)
assert 'AudioContext' in script and 'createBufferSource' in script and 'WebSocket' in script and 'fetch(' not in script
b=Path('app/build.gradle.kts').read_text()
# Historical LAN/localization regression: preserve release identity and security
# without pinning an old version forever. The current-release test independently
# asserts the exact 7.3.7 / 7370 values.
version = re.search(r'^\s*versionName\s*=\s*"([0-9]+(?:\.[0-9]+){2}(?:-[0-9]+)?)"\s*$', b, re.M)
code = re.search(r'^\s*versionCode\s*=\s*(\d+)\s*$', b, re.M)
assert version and code and int(code.group(1)) >= 7360
assert 'applicationId = "com.apple.android.music"' in b and 'minSdk = 33' in b and 'isMinifyEnabled = true' in b
assert 'android.enableR8.fullMode=true' in Path('gradle.properties').read_text()
update = (app/'java/com/apple/android/music/UpdateManager.kt').read_text()
assert f'https://www.nailong.link/nlmusic/{version.group(1)}banbenhao.md' in update
print(f'PASS six aligned locale resource sets, {len(base)} keys; WebSocket and release source contracts')
PY
node --check "$out/room.js"
echo 'PASS web JavaScript syntax'
