from pathlib import Path
import xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
res = root / "app/src/main/res"
def require(file, *needles):
    s = (app / file).read_text()
    for needle in needles:
        assert needle in s, (file, needle)
require("KugouSheetPanel.kt", "FlowRow", "mutableFloatStateOf(.65f)", "coerceIn(.4f, .9f)", "RoundedCornerShape(16.dp)")
require("KugouExtraViewer.kt", "mod_navigation_share", "open_pulu_tips", "one-page-toolbar", "navigation_bar__ft", "mv_fullscreen", "fullscreen")
require("ThemeColors.kt", "0xFFFFD447", "GlasmioColorPicker", "showOpacity = false")
require("LanListenTogether.kt", "fun approve(", "port = 6767", "player.lanLoad", "delay(300)", "beginLanGuest")
require("LanRoomHttp.kt", "ServerSocket()", "InetSocketAddress(6767)", "peer.approved", "lanByteRange", "Content-Range", "contentResolver", "SafeNet.validAudio", "peer.address != address")
require("AudioPlayer.kt", "blockLanPlayback()", "R.string.lan_guest_blocked", "fun lanLoad", "followRedirects(false)", 'track = song.copy(playableUri = "")')
assert "32位配对码" not in (app / "LanListenTogether.kt").read_text()
web = (root / "app/src/main/assets/nlmusic_lan_room.html").read_text()
for k in ["/join", "/state", "/audio", "/leave", "currentTime", "playbackRate"]:
    assert k in web, k
files = [res / "values/strings_interface.xml"] + sorted(res.glob("values-*/strings_interface.xml"))
keys = {e.attrib["name"] for e in ET.parse(files[0]).getroot()}
assert len(files) == 6 and len(keys) >= 66
for f in files:
    assert {e.attrib["name"] for e in ET.parse(f).getroot()} == keys, f
print("PASS Build69 source contracts and 6 locale key sets (not a compilation/device test)")
