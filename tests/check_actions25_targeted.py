from pathlib import Path
import re
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(name): return (app / name).read_text(encoding="utf-8")
model, main, ui, player, full, accounts, source, confirm, guard = map(read, [
    "MusicModels.kt", "MainActivity.kt", "Screens.kt", "AudioPlayer.kt", "FullPlayer.kt",
    "MusicAccounts.kt", "PlayerSourceSpeedRow.kt", "DownloadConfirmations.kt", "CouiBlurGuard.kt"])
landscape = full.split("} else if (landscapePlayer || horizontal) {", 1)[1].split("PlayerHandle(onDismiss)", 1)[0]
toolbar = landscape.split("val toolbar:", 1)[1].split("val metadata:", 1)[0].split("PlayerPaneBody(if (pane", 1)[0]
bottom = landscape.split("PlayerPaneBody(if (pane", 1)[1]
direct = [p.name for p in app.glob("*.kt")
          if re.search(r"SongDownloads\.(startBatch|start|retry)\(", p.read_text(encoding="utf-8"))]
checks = {
    "remember progress default off (constructor and saved-preference default)": "rememberProgress: Boolean = false" in model and 'boolPreference("rememberProgress", false)' in model,
    "explicit setting honored at first play": "library.settings.rememberProgress &&" in player,
    "QR text updated": "请使用已登录的汽水音乐 App 扫码" in accounts and "请使用已登录的抖音 App 扫码" not in accounts,
    "warning red in both themes": all(x in ui for x in ["0xFFFF6961", "0xFFC62828", "iOS液态玻璃UI样式目前仍处于测试阶段"]),
    "landscape top toolbar and single favorite": "showFavorite = false, compactToolbar = true" in toolbar and toolbar.count('PlayerPlainAction(if (user.isFavorite(song))') == 1 and "if (showFavorite)" in source,
    "landscape toolbar order": toolbar.index("PlayerSourceSpeedRow") < toolbar.index("睡眠定时") < toolbar.index("桌面歌词") < toolbar.index("取消收藏"),
    "landscape lower controls retained": "PlayerSourceSpeedRow" not in bottom and "睡眠定时" not in bottom and "桌面歌词" not in bottom and "播放列表" in bottom and "PlayerSeekControls" in bottom,
    "single download confirmation host": direct == ["DownloadConfirmations.kt"] and "DownloadConfirmations.Host(user)" in main and "DownloadConfirmations.cancel()" in main,
    "confirmation consumes request before enqueue": "pending === request" in confirm and "cancel()\n                        if (request.accountRevision" in confirm and "request.execute(context)" in confirm,
    "single batch and retry confirmation": "DownloadConfirmations.song" in ui and "DownloadConfirmations.song" in read("PlayerDownloadAction.kt") and ui.count("DownloadConfirmations.batch(") == 2 and "DownloadConfirmations.retry(" in ui,
    "durable COUI guard before enabling": "GlassStartupGuard.arm(couiGuardStore(context))" in main and "recoverCouiSession(applicationContext)" in main and ".remove(GlassStartupGuard.PENDING).commit()" in guard,
    "five-second foreground retry / circuit breaker": "while (eligible())" in main and "delay(CouiRecoveryPolicy.RETRY_DELAY_MS)" in main and "couiRetryBlocked" in main and "resetCouiRecoveryBudget" in model,
    "preference not overridden in compatibility mode": "checked = s.couiBlurEnabled," in ui and "手动重试 COUI 模糊效果" in ui,
    "same immutable recent/favorite snapshots for keys and rows": all(x in ui for x in ["val recentItems = user.recent.toList()", "val favoriteItems = user.favorites.toList()", "items(recentItems,", "items(favoriteItems,"]) and "items(user.recent," not in ui and "items(user.favorites," not in ui,
    "atomic recent publication": "Snapshot.withMutableSnapshot {\n            recent.clear()" in model,
    "coverflow stale index guarded": "latestItems.getOrNull(index)?.let(itemKey)" in ui and "latestItems.getOrNull(index) ?: return@HorizontalPager" in ui and "pageCount = { latestItems.size }" in ui,
    "lyrics active index guarded": "val lyricItems = remember(lines) { lines.toList() }" in full and "val activeLine = lyricItems.getOrNull(active)" in full and "val activeStart = lyricItems.getOrNull(active)" in full,
    "R8 Full kept": "android.enableR8.fullMode=true" in (root / "gradle.properties").read_text(),
}
for label, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + label)
assert all(checks.values())
print(f"PASS {len(checks)} Actions25 integration checks (source assertions, not Android runtime tests)")
