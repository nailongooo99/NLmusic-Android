from pathlib import Path
from ui_resource_source import resolve_static_ui
root = Path(__file__).resolve().parents[1]
app = root / "app/src/main/java/com/apple/android/music"
read = lambda name: resolve_static_ui((app / name).read_text(encoding="utf-8"))
sync, store, model, ui, stat, local, runtime = map(read, [
    "GlobalBackupSync.kt", "BackupTreeStore.kt", "MusicModels.kt", "SettingsDetail.kt",
    "ListeningStatistics.kt", "LocalPlaylistStore.kt", "MusicRuntime.kt"])
checks = {
    "explicit backup intent, scoped MediaStore or granted custom directory": 'getBoolean("enabled", false) && hasDirectoryPermission' in sync and
        'hadChoice && !previousEnabled -> "disabled"' in sync and
        '!granted -> "needsAuthorization"' in sync and '!hadChoice -> "unconfigured"' in sync and
        'enabled = value && hasDirectoryPermission' in sync and
        'it.isReadPermission && it.isWritePermission' in sync and
        'takePersistableUriPermission(uri, flags)' in sync and 'persistedUriPermissions' in store and
        'ACTION_OPEN_DOCUMENT_TREE' in store and '/storage/emulated/0/Download/NLmusic备份/' in store,
    "backup switch JVM setter does not clash with explicit API":
        'var enabled by mutableStateOf(' in sync and
        'fun setEnabled(' not in sync and
        'fun updateEnabled(value: Boolean)' in sync and
        'onCheckedChange = sync::updateEnabled)' in ui and
        'sync::setEnabled' not in ui,
    "no all-files access permission": "MANAGE_EXTERNAL_STORAGE" not in (root/"app/src/main/AndroidManifest.xml").read_text(),
    "library prefs and both databases tracked": all(k in sync for k in ['"favorites"', '"recent"', '"importedPlaylists"', '"searches"', '"preferredSources"']) and
        "backupRevision()" in stat and "backupRevision()" in local and "backupRevision()" in sync,
    "new file verified before pruning": sync.index('target.save(bytes, lineage)') < sync.index('target.prune(lineage, saved)') and
        'DocumentsContract.createDocument' in store and 'readBytes(uri)' in store and 'BackupVersionPolicy.matches' in store,
    "reinstall gate and pending journal protect previous versions": 'BackupSyncPolicy.needsDecision' in sync and
        'pendingRecovery' in sync and 'BackupSyncPolicy.canRestore' in sync and 'saveJournal(journal, candidate.bytes)' in sync and
        sync.index('saveJournal(journal, candidate.bytes)') < sync.index('user.restoreBackup(candidate.backup)') < sync.index('journal.delete()', sync.index('user.restoreBackup(candidate.backup)')),
    "private checkpoint and explicit rollback": 'saveJournal(checkpoint, bytes)' in sync and 'readCheckpoint()' in sync and
        '恢复到操作前' in ui and '继续上次恢复' in ui,
    "main snapshots, IO serialization, full statistics": 'libraryMutationMutex.withLock' in model and 'statistics.backupRecords()' in model and
        'withContext(Dispatchers.Main.immediate)' in model and 'withContext(Dispatchers.IO)' in model and 'rows.size <= 120000' in stat,
    "UI native components and lifecycle": 'AppSwitchPreference' in ui and '全局实时备份同步' in ui and
        'AppListRow("历史版本"' in ui and 'globalBackup?.onBackground()' in runtime,
    "brush seek and navigation retained": 'player.seekTo(' in read('player/immersive/ImmersiveSeekBar.kt') and 'displaySong = song, active = showLyrics' in read('ArtistBrushScreens.kt') and 'onOpenArtist' in read('ArtistBrushScreens.kt')
        and 'onOpenAlbum' in read('ArtistBrushScreens.kt') and 'enterBrushOrder' in read('AudioPlayer.kt'),
    "R8 full release": 'android.enableR8.fullMode=true' in (root/'gradle.properties').read_text(),
}
for key, value in checks.items():
    print(("PASS " if value else "FAIL ") + key)
assert all(checks.values())
