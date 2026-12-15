from pathlib import Path
root=Path(__file__).resolve().parents[1]
base=root/"app/src/main/java/com/apple/android/music"
def read(name): return (base/name).read_text(encoding="utf-8")
model,main,ui,player,full,runtime=map(read,["MusicModels.kt","MainActivity.kt","Screens.kt","AudioPlayer.kt","FullPlayer.kt","MusicRuntime.kt"])
checks={
 "per-record search deletion": "fun removeSearch(" in model and "user.removeSearch(" in ui,
 "mode-specific lyric settings persistence": all(x in model for x in ["animationColors","fun selectAnimation","playerLyric.animationColors"]),
 "contrast roles and pink favorite": "0xFFFF4D6D" in read("BrushArtworkContrast.kt") and "controlVeil" in read("BrushArtworkContrast.kt"),
 "glass dispersion preference": "glassChromaticAberration" in model and "glassChromaticAberration" in ui,
 "player comments UI removed": "PlayerPane.COMMENTS" not in full,
 "landscape mode and restore": "pureLyrics" in full and "controller?.hide(statusType)" in full and "controller?.show(statusType)" in full,
 "downloaded library and index": "MyDownloadsScreen(" in main and "fun all(" in read("DownloadedAudioIndex.kt"),
 "real UID sampling": "TrafficStats.getUidRxBytes" in read("NetworkTrafficLedger.kt") and "NetworkTrafficLedger.sample" in runtime,
 "early preload": "preloadKey == null && !MusicRuntime.resolving" in player,
 "linear queue extension and exit reports": "queue.mapTo(HashSet())" in player and "REASON_EXCESSIVE_RESOURCE_USAGE" in read("CrashReportStore.kt"),
 "startup cloud refresh and timestamp": "refreshCloudAtStartup" in main and "lastSuccessWallMs" in read("RemoteSources.kt"),
 "search pending play": "queueSearchNext" in main and "playQueuedSearchNow" in player and "立即播放" in ui,
 "matching corners": all(x in ui for x in ["clip(cardShape)", "edgeToEdge = true", "CardDefaults.CornerRadius", "regularCornerRadius", "cornerRadius = cardRadius"]),
 "IME material guard": "if (imeVisible) emptyBackdrop()" in main,
 "backup grant": 'getBoolean("enabled", false) && hasDirectoryPermission' in read("GlobalBackupSync.kt") and 'takePersistableUriPermission(uri, flags)' in read("GlobalBackupSync.kt") and 'hadChoice && !previousEnabled -> "disabled"' in read("GlobalBackupSync.kt"),
 "login modes": "QQPhoneLogin" in read("PhoneCredentialDialog.kt") and "v9/login_by_pwd" in read("KugouCredentialLogin.kt"),
 "full R8": "android.enableR8.fullMode=true" in (root/"gradle.properties").read_text(),
}
for label,ok in checks.items():
    print(("PASS " if ok else "FAIL ")+label)
assert all(checks.values())
print(f"{len(checks)} targeted wiring assertions (not Android runtime tests)")
