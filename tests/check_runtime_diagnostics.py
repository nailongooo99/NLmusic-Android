from pathlib import Path
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def text(name): return (app / name).read_text(encoding="utf-8")
engine, player, runtime = [text(n) for n in ("UserApiEngine.kt","AudioPlayer.kt","MusicRuntime.kt")]
store, buffer, ui = [text(n) for n in ("RuntimeLog.kt","RuntimeLogBuffer.kt","SettingsDetail.kt")]
checks = {
    "exact nested R8 bridge": "UserApiEngine$ScriptSlot$Bridge" in (root/"app/proguard-rules.pro").read_text(),
    "bounded continuous worker dispatch": "firstSourceResult(candidates" in engine and "workers.withPermit" in engine and "candidates.chunked(slotCount)" not in engine,
    "per-quality timeout not outer cancellation": "withTimeoutOrNull(SourceResolutionPolicy.URL_MS)" in engine and "当前音质播放地址解析超时" in engine,
    "cold script download cancellable": "continuation.invokeOnCancellation { call.cancel() }" in text("SourceTransport.kt"),
    "foreground cancels speculative lookup": "music.cancelSpeculativeSourceLookup()" in runtime and "preloadJob?.isActive" in player,
    "bounded optional log": "LIMIT = 20_000" in store and "MAX_FILE_BYTES" in store and "ArrayBlockingQueue<Entry>(4096)" in store and "rows.size >= capacity" in buffer and "enabled: Boolean = false" in store,
    "snapshot and disk write outside Compose": "writer.schedule" in store and "withContext(Dispatchers.IO) { RuntimeLog.snapshot() }" in ui,
    "independent process log files": "runtime_log_$processLabel.txt" in store and "runtime_log_$other.txt" in store,
    "privacy rules present": "authHeader" in buffer and "[链接已隐藏]" in buffer and "不包含其他应用 Logcat" in store,
    "TXT export with SAF": 'ActivityResultContracts.CreateDocument("text/plain")' in ui and "RuntimeLog.exportText()" in ui,
    "lazy log display": "items(logRows.asReversed())" in ui,
    "large scrollable banners for both UI styles": "heightIn(max = 180.dp)" in text("MainActivity.kt") and "heightIn(max = 180.dp)" in text("ColorOsUi.kt"),
    "existing release guarantees": "minSdk = 33" in (root/"app/build.gradle.kts").read_text() and "android.enableR8.fullMode=true" in (root/"gradle.properties").read_text(),
}
for label, result in checks.items():
    print(("PASS " if result else "FAIL ") + label)
assert all(checks.values())
print(f"PASS {len(checks)} source-level runtime diagnostics assertions (not an Android compile).")
