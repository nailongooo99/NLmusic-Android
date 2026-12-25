from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
res = root / "app/src/main/res"

def require(name, *needles):
    text = (app / name).read_text()
    for needle in needles:
        assert needle in text, f"{name}: missing {needle}"

require("KugouMvMetadata.kt", '"ld" to "流畅"', '"fhd" to "蓝光"', '"${prefix}_hash"', '"h264"')
require("KugouAccountAdapter.kt", 'fun mvPlaybackUrls', 'filter(::isOfficialMvUrl)')
require("KugouExtraViewer.kt", 'SHEET_PRESENTATION_CSS', 'mvPlaybackUrls', 'urls.getOrNull')
require("KugouSheetPanel.kt", 'mutableFloatStateOf(.65f)', 'coerceIn(.4f, .9f)', 'sheetDifficulty', 'opern_author')
require("MainActivity.kt", 'onExpand = openMiniByGesture, onTapExpand = openMiniByTap', 'tapWave = playerTapWave', 'LanListenDialog')
require("FullPlayer.kt", 'brushWaveModifier', 'tween(2400', 'spring(dampingRatio = 1f, stiffness = 500f)')
require("Screens.kt", 'expandNow()', 'onTapExpand()', 'InterfaceLanguagePreference()')
require("MusicAccounts.kt", 'joinToString("\\n")', 'AccountSyncNote', 'AccountSyncLines')
require("AccountSyncNotice.kt", '0xFFE5484D', 'lineSequence()')
require("InterfaceLanguage.kt", 'LocaleManager', 'getEmptyLocaleList()')
require("LanListenTogether.kt", 'NsdManager', 'HmacSHA256', 'sameSignature', 'lanExpectedPosition', 'stopDiscovery()', 'server?.close()')
manifest = (root / "app/src/main/AndroidManifest.xml").read_text()
assert 'android:localeConfig="@xml/locales_config"' in manifest
assert 'android.permission.ACCESS_LOCAL_NETWORK' in manifest
ET.fromstring(manifest)
files = [res / "values/strings_interface.xml"] + sorted(res.glob("values-*/strings_interface.xml"))
assert len(files) == 6
keys = {e.attrib["name"] for e in ET.parse(files[0]).getroot()}
assert len(keys) == 15
for f in files:
    assert {e.attrib["name"] for e in ET.parse(f).getroot()} == keys, f
assert "minSdk = 33" in (root / "app/build.gradle.kts").read_text()
assert 'applicationId = "com.apple.android.music"' in (root / "app/build.gradle.kts").read_text()
assert "android.enableR8.fullMode=true" in (root / "gradle.properties").read_text()
assert "isMinifyEnabled = true" in (root / "app/build.gradle.kts").read_text()
assert "isShrinkResources = true" in (root / "app/build.gradle.kts").read_text()
print("PASS Build68 source contracts, six locale resource sets, Android 13 identity and R8 settings")
print("NOTE: source-contract checks are not Android compilation or device tests")
