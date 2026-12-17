"""Offline source-contract checks for the dual-UI repair; not a device rendering test."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(name):
    return (app / name).read_text(encoding="utf-8")
ui, widgets, screens, main = map(read, ("ColorOsUi.kt", "ColorOsWidgets.kt", "Screens.kt", "MainActivity.kt"))
icons, desktop, services, catalog = map(read, ("AppVisualRoles.kt", "DesktopLyricsSettings.kt", "CurrentMusicServices.kt", "MusicCatalogAdapters.kt"))
search = (root / "glasmio-scaffold/src/main/java/io/github/neoruaa/glasmio/scaffold/GlasmioFloatingSearch.kt").read_text(encoding="utf-8")
segment = widgets.split("internal fun <T> AppSegmentedControl", 1)[1].split("internal fun AppSlider", 1)[0]
mini = screens.split("internal fun ColorOsMiniPlayer(", 1)[1] if "internal fun ColorOsMiniPlayer(" in screens else screens.split("fun ColorOsMiniPlayer(", 1)[1]
reset = desktop.split("val preset = DesktopLyricPreferences()", 1)[1].split('Text("重置预设")', 1)[0]
checks = {
    "COUI card border drawn after native motion and uses COUI shape": "Box(Modifier.fillMaxWidth().border(1.dp, outlineColor, outlineShape)" in widgets and "COUIRoundCorner.Normal.Weight" in widgets,
    "outer button and segment borders removed": "modifier.border(1.dp, borderColor" not in widgets and ".border(1.dp, COUITheme.colorScheme.divider, RoundedCornerShape(24.dp))" not in segment,
    "COUI compatibility fallback disables squircle shaders": "LocalSquircleEnabled provides !MusicRuntime.startupCompatibilityFallback" in ui,
    "captured page and search results cannot sample their own layer": ui.count("LocalMaterialBackdrop provides null") >= 2 and ui.count("if (viewBackdrop != null && backdrop != null) Modifier.couiRecordedContent(backdrop)") == 2
        and "layerBackdrop(backdrop)" in ui and "layerBackdrop(backdrop).graphicsLayer()" not in ui,
    "segment controls use safe indices, stable option sets and native nonshader springs": all(x in segment for x in ("if (items.isEmpty()) return", ".coerceAtLeast(0)", "key(items.map { it.first })", "materialEffect = false", "responsiveWidthEnabled = false")),
    "mini player samples the navigation source with the same blur and 28dp radius": all(x in mini for x in ("FloatingNavigationBarDefaults.Height / 2", "FloatingNavigationBarDefaults.backdropSpec", "FloatingNavigationBarDefaults.color()", "rememberColorOsViewBackdrop(colorOsBackdrop)", ".clip(navShape)")),
    "COUI playback glyphs do not use message forward or back": all(x in icons for x in ('"forward.fill" -> ColorOsPlaybackIcons.next', '"backward.fill" -> ColorOsPlaybackIcons.previous', '"repeat.1" -> ColorOsPlaybackIcons.repeatOne', '"list.number"')),
    "iOS empty search is rendered and nav hit target stays above mini player": "showEmptyResults = true" in ui and "if (showEmptyResults || query.text.isNotEmpty()) results(resultsPadding)" in search and ".zIndex(1f)" in main,
    "lyrics reset changes exactly the requested four settings": all(f"{field} = preset.{field}" in reset for field in ("fontSize", "widthPercent", "maxLines", "opacityPercent")) and all(f"{field} =" not in reset for field in ("enabled", "locked", "color", "horizontal", "vertical", "offsetX", "offsetY")),
    "song artwork resolves for visible rows and supports Migu resource fallback": all(x in screens for x in ("Artwork(song.cover, song.platform, song.title", "ArtworkCache.coverFor", 'optString("img")')) and "content/resourceinfo.do?resourceType=2" in catalog,
    "service measurement returns real elapsed ms, not a placeholder": "val latencyMs: Long?" in services and "System.nanoTime() - started" in services and "probe(MAIN)" in services and "route.latencyMs" in screens,
    "manual refresh and settings change are scoped to current measurement": "LaunchedEffect(settings.autoSelectCurrentService, refreshGeneration)" in screens and "refreshGeneration++" in screens,
}
for name, passed in checks.items():
    print(("PASS " if passed else "FAIL ") + name)
assert all(checks.values()), "Dual UI/search/service source checks failed"
print(f"{len(checks)} source contracts passed; Android runtime remains to be verified.")
