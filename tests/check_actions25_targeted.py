from pathlib import Path
import re
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
def read(name): return (app / name).read_text(encoding="utf-8")
model, main, ui, player, full, accounts, source, confirm, guard = map(read, [
    "MusicModels.kt", "MainActivity.kt", "Screens.kt", "AudioPlayer.kt", "FullPlayer.kt",
    "MusicAccounts.kt", "PlayerSourceSpeedRow.kt", "DownloadConfirmations.kt", "CouiBlurGuard.kt"])
screen = read("player/immersive/ImmersivePlayerScreen.kt")
more = screen.split('if (more) AppAlertDialog',1)[1].split('/** Equal-width',1)[0]
direct = [p.name for p in app.glob("*.kt")
          if re.search(r"SongDownloads\.(startBatch|start|retry)\(", p.read_text(encoding="utf-8"))]

def same_immutable_mine_snapshots(ui):
    # Accept both the historical direct copy and Release39's named copy
    # followed by two sortPlaylist calls. Keep lazy rows tied to the result.
    def direct(name, prop):
        return re.search(
            rf"(?m)^[ \t]*val[ \t]+{name}\s*=\s*sortPlaylist\s*\("
            rf"\s*(?:songs\s*=\s*)?user\s*\.\s*{prop}\s*\.\s*toList\s*\(\s*\)\s*,",
            ui,
        )

    recent = direct("recentItems", "recent")
    favorite = direct("favoriteItems", "favorites")
    snapshot = re.search(
        r"(?m)^[ \t]*val[ \t]+favoriteSnapshot\s*=\s*user\s*\.\s*favorites"
        r"\s*\.\s*toList\s*\(\s*\)[ \t]*;?[ \t]*(?://[^\r\n]*)?$",
        ui,
    )
    nested = re.search(
        r"(?m)^[ \t]*val[ \t]+favoriteItems\s*=\s*sortPlaylist\s*\("
        r"\s*sortPlaylist\s*\(\s*favoriteSnapshot\s*,\s*favoriteSecondSort"
        r"\s*,\s*playCounts\s*,\s*favoriteTimes\s*,?\s*\)"
        r"\s*,\s*favoriteSort\s*,\s*playCounts\s*,\s*favoriteTimes\s*,?\s*\)",
        ui,
    )
    if not recent or not (favorite or (snapshot and nested and snapshot.end() <= nested.start())):
        return False

    for name in ("recentItems", "favoriteItems"):
        if not re.search(rf"\bitems\s*\(\s*(?:items\s*=\s*)?{name}\s*,", ui):
            return False
    return not re.search(
        r"\bitems\s*\(\s*(?:items\s*=\s*)?user\s*\.\s*(?:recent|favorites)\s*(?=[,)])",
        ui,
    )

checks = {
    "remember progress default off (constructor and saved-preference default)": "rememberProgress: Boolean = false" in model and 'boolPreference("rememberProgress", false)' in model,
    "explicit setting honored at first play": "library.settings.rememberProgress &&" in player,
    "QR text updated": "请使用已登录的汽水音乐 App 扫码" in accounts and "请使用已登录的抖音 App 扫码" not in accounts,
    "warning red in both themes": all(x in ui for x in ["0xFFFF6961", "0xFFC62828", "iOS液态玻璃UI样式目前仍处于测试阶段"]),
    "landscape shares artwork layout and one favorite per pane": "FoldRow(" in screen and "FoldColumn(" in screen
        and screen.count("user.addFavorite(favoriteSong)") == 1 and full.count("user.addFavorite(favoriteSong)") == 1,
    "direct speed/download and retained source/sleep/desktop": all(x in screen for x in
        ['ImmersiveAction("speedometer"', "PlayerDownloadAction(", "onSource", "onSleep", "onDesktop"])
        and "PlaybackSpeedDialog(" not in more and "PlayerDownloadAction(" not in more,
    "landscape transport and return retained": all(x in full for x in
        ["ImmersiveSeekControls(", "ImmersiveTransport(", "返回沉浸式封面", "queueDialog", "foreground = lyricInk"]),
    "single download confirmation host": direct == ["DownloadConfirmations.kt"] and "DownloadConfirmations.Host(user)" in main and "DownloadConfirmations.cancel()" in main,
    "confirmation consumes request before enqueue": "pending === request" in confirm and "cancel()\n                        if (request.accountRevision" in confirm and "request.execute(context)" in confirm,
    "single batch and retry confirmation": "DownloadConfirmations.song" in ui and "DownloadConfirmations.song" in read("PlayerDownloadAction.kt") and ui.count("DownloadConfirmations.batch(") == 2 and "DownloadConfirmations.retry(" in ui,
    "durable COUI guard before enabling": "GlassStartupGuard.arm(couiGuardStore(context))" in main and "recoverCouiSession(applicationContext)" in main and ".remove(GlassStartupGuard.PENDING).commit()" in guard,
    "five-second foreground retry / circuit breaker": "while (eligible())" in main and "delay(CouiRecoveryPolicy.RETRY_DELAY_MS)" in main and "couiRetryBlocked" in main and "resetCouiRecoveryBudget" in model,
    "preference not overridden in compatibility mode": "checked = s.couiBlurEnabled," in ui and "手动重试 COUI 模糊效果" in ui,
    "same immutable recent/favorite snapshots for keys and rows": same_immutable_mine_snapshots(ui),
    "atomic recent publication": "Snapshot.withMutableSnapshot {\n            recent.clear()" in model,
    "coverflow stale index guarded": "latestItems.getOrNull(index)?.let(itemKey)" in ui and "latestItems.getOrNull(index) ?: return@HorizontalPager" in ui and "pageCount = { latestItems.size }" in ui,
    "lyrics active index guarded": "val lyricItems = remember(lines) { lines.toList() }" in full and "val activeLine = lyricItems.getOrNull(active)" in full and "val activeStart = lyricItems.getOrNull(active)" in full,
    "R8 Full kept": "android.enableR8.fullMode=true" in (root / "gradle.properties").read_text(),
}
for label, ok in checks.items():
    print(("PASS " if ok else "FAIL ") + label)
assert all(checks.values())
print(f"PASS {len(checks)} Actions25 integration checks (source assertions, not Android runtime tests)")
