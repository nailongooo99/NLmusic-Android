#!/usr/bin/env python3
"""Offline wiring checks for the 3.5 requests; not a substitute for Android/device validation."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/apple/android/music"
def read(name): return (src / f"{name}.kt").read_text(encoding="utf-8")

gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
main = read("MainActivity")
screens = read("Screens")
accounts = read("MusicAccounts")
brush_artist = read("ArtistBrushScreens")
full_player = read("FullPlayer")
safe_net = read("UpdateManager")
checks = {
    "release identity, Android 13, and R8 remain configured": all(value in gradle for value in (
        'applicationId = "com.apple.android.music"', "minSdk = 33", 'versionName = "3.5"',
        "versionCode = 8", "isMinifyEnabled = true", "proguard-android-optimize.txt")),
    "Nailong host bypasses system proxy in shared transport": "Proxy.NO_PROXY" in safe_net and
        'host == "www.nailong.link"' in safe_net and "SafeNet.openConnection(target)" in read("MusicCatalogAdapters") and
        "SafeNet.openConnection(ENDPOINT)" in read("ActivityAnalytics") and "SafeNet.connect(indexUrl" in read("RemoteSources"),
    "short audio checks 29-30 and 43-46 seconds with bounded fallback":
        "actualMs in 29_000L..30_999L" in read("PreviewDurationPolicy") and
        "actualMs in 43_000L..45_999L" in read("PreviewDurationPolicy") and
        "MAX_OTHER_PLATFORMS = 3" in read("PreviewDurationPolicy") and
        "tryAnotherPreviewPlatform" in read("MusicRuntime"),
    "ColorOS dialog uses COUI custom header slot and balanced body spacing":
        "customContent = headerContent ?: titleContent" in read("ColorOsWidgets") and
        "padding(horizontal = 20.dp, vertical = 10.dp)" in read("ColorOsWidgets") and
        "headerContent?.invoke()" not in read("ColorOsWidgets"),
    "Brush page is in portrait/landscape navigation and reads supported feeds":
        'GlasmioTabItem("brush", "刷歌"' in main and 'ColorOsNavigationItem("brush", "刷歌"' in read("ColorOsUi") and
        "BrushScreen(accountVault" in main and "MusicApi.dailyRecommendations" in brush_artist and
        "MusicApi.playlists(platform, sort, 1)" in brush_artist and '"我的歌单"' in brush_artist,
    "account page has encrypted local storage and explicit Qishui signature boundary":
        "AndroidKeyStore" in accounts and "AES/GCM/NoPadding" in accounts and
        "X-Helios/X-Medusa" in accounts and 'onAccounts = { secondary = "accounts"' in main and
        "sessionCookie(MusicAccountProvider.NETEASE)" in main,
    "player artist label opens an internal artist page": "onArtistClick(song)" in full_player and
        'secondary = "artist"' in main and "MusicApi.search(seed.platform, artist, page)" in brush_artist,
    "new screens import the declared Glasmio APIs and URL type":
        "import io.github.neoruaa.glasmio.core.LocalGlassColors" in brush_artist and
        "import io.github.neoruaa.glasmio.glass.GlassEmphasis" in brush_artist and
        "import io.github.neoruaa.glasmio.icons.SfSymbol" in brush_artist and
        "import io.github.neoruaa.glasmio.ui.GlasmioButtonSize" in brush_artist and
        "AppTypography.title3" not in brush_artist and
        "import io.github.neoruaa.glasmio.core.LocalGlassColors" in accounts and
        "import io.github.neoruaa.glasmio.ui.GlasmioButtonSize" in accounts and
        "import java.net.URL" in read("MusicCatalogAdapters"),
    "fixed README implementation prompt retained": "请严格按照我的要求进行生成/修复" in
        (root / "README.md").read_text(encoding="utf-8"),
}
for name, passed in checks.items(): print(("PASS " if passed else "FAIL ") + name)
assert all(checks.values()), "3.5 source wiring assertion failed"
