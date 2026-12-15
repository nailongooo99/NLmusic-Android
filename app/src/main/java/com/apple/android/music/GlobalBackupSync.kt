package com.apple.android.music

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Application-owned synchronization, independent of which Compose page is visible.
 * Only selected app library keys and database revisions trigger writes. */
internal class GlobalBackupSync(private val context: Context, private val user: UserData) {
    private val config = context.getSharedPreferences("nlmusic_global_backup_v1", Context.MODE_PRIVATE)
    private val libraryPrefs = context.getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()
    private val changes = AtomicLong(0L)
    private val journal = AtomicFile(File(context.filesDir, "nlmusic-restore-pending.json"))
    private val checkpoint = AtomicFile(File(context.filesDir, "nlmusic-restore-before.json"))
    private var initialized = false
    private val lineage = config.getString("lineage", null)
        ?: UUID.randomUUID().toString().replace("-", "").take(12).also {
            // Failure to persist an ID must not crash the music app at startup.
            // A later new lineage is treated as a new installation, never as permission to delete.
            config.edit().putString("lineage", it).apply()
        }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in setOf("favorites", "recent", "importedPlaylists", "searches", "preferredSources") ||
            BackupPersonalization.includesPreference(key)) markDirty()
    }
    private fun migrateDefaultDirectory(): Uri? {
        val old = config.getString("tree", null)?.let(Uri::parse)
        val migrated = config.getBoolean("backupIntentMigratedV5", false)
        val granted = old == null || runCatching { resolver.persistedUriPermissions.any {
            it.uri == old && it.isReadPermission && it.isWritePermission
        } }.getOrDefault(false)
        if (migrated) {
            if (!granted && config.getString("userIntent", null) == "enabled") {
                config.edit().putString("userIntent", "needsAuthorization")
                    .putBoolean("enabled", false).remove("approvedTree").commit()
            }
            return old
        }
        val hadChoice = config.contains("enabled")
        val previousEnabled = config.getBoolean("enabled", false)
        val intent = when {
            hadChoice && !previousEnabled -> "disabled"
            !granted -> "needsAuthorization"
            !hadChoice -> "unconfigured"
            else -> "enabled"
        }
        val editor = config.edit().putString("userIntent", intent)
            .putBoolean("enabled", intent == "enabled")
            .putBoolean("defaultMediaStoreMigrated", true).putBoolean("backupIntentMigratedV5", true)
        if (!granted || !hadChoice) editor.remove("approvedTree")
        editor.commit()
        // Retain the inaccessible tree so the user knows which old directory needs authorization.
        return old
    }
    var tree by mutableStateOf(migrateDefaultDirectory())
        private set
    val hasDirectoryPermission: Boolean get() {
        val uri = tree ?: return true
        return runCatching { resolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        } }.getOrDefault(false)
    }
    var intent by mutableStateOf(config.getString("userIntent", "unconfigured") ?: "unconfigured")
        private set
    var enabled by mutableStateOf(config.getBoolean("enabled", false) && hasDirectoryPermission)
        private set
    var status by mutableStateOf(if (tree == null) "正在检查默认备份目录" else "正在检查备份目录")
        private set
    var versions by mutableStateOf<List<BackupVersion>>(emptyList())
        private set
    var needsDecision by mutableStateOf(false)
        private set
    var pendingRecovery by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var restoring by mutableStateOf(false)
        private set
    var lastSuccess by mutableStateOf(0L)
        private set
    val folderLabel: String get() = tree?.let { runCatching { BackupTreeStore.label(it) }.getOrNull() }
        ?: BackupTreeStore.DEFAULT_PATH

    private var started = false
    private var checkedFolder = false
    private var lastLists = Long.MIN_VALUE
    private var lastLocal = Long.MIN_VALUE
    private var lastStats = Long.MIN_VALUE
    private var lastAttempt = 0L
    private var lastStatsWrite = 0L
    private var contentFingerprint: String? = null
    private var lastCommitted: BackupVersion? = null

    fun markDirty() { changes.incrementAndGet() }
    fun start() {
        if (started) return
        started = true
        libraryPrefs.registerOnSharedPreferenceChangeListener(listener)
        scope.launch {
            pendingRecovery = withContext(Dispatchers.IO) { journal.baseFile.exists() || File(journal.baseFile.path + ".bak").exists() }
            initialized = true
            if (pendingRecovery) status = "上次恢复未完成，自动同步已暂停，请继续恢复"
            while (true) {
                try {
                    if (enabled && !hasDirectoryPermission) {
                        enabled = false
                        intent = "needsAuthorization"
                        config.edit().putBoolean("enabled", false).putString("userIntent", intent).apply()
                        status = "旧目录授权已失效，请使用恢复向导重新授权"
                    }
                    if (enabled && !pendingRecovery && !user.backupRestoring && !restoring) {
                        mutex.withLock {
                            if (!checkedFolder) inspectLocked()
                            val now = SystemClock.elapsedRealtime()
                            val listChanged = changes.get() != lastLists || user.backupRevision() != lastLocal
                            val statsChanged = user.statistics.backupRevision() != lastStats
                            if (BackupSyncPolicy.due(needsDecision, listChanged, statsChanged,
                                    now, lastAttempt, lastStatsWrite)) {
                                lastAttempt = now
                                busy = true
                                try { syncLocked(false) } finally { busy = false }
                            }
                        }
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (e: Exception) {
                    status = "同步暂停：${e.message.orEmpty().take(110)}"
                    checkedFolder = false
                    // Retry a temporarily unavailable provider without a tight IO loop.
                    delay(15_000L)
                }
                delay(1_000L)
            }
        }
    }

    fun onBackground() {
        if (!initialized || !enabled || pendingRecovery || restoring) return
        scope.launch {
            try {
                mutex.withLock {
                    if (!enabled || pendingRecovery || restoring) return@withLock
                    if (!checkedFolder) inspectLocked()
                    if (needsDecision) return@withLock
                    if (changes.get() == lastLists && user.backupRevision() == lastLocal &&
                        user.statistics.backupRevision() == lastStats) return@withLock
                    busy = true
                    try { syncLocked(false) } finally { busy = false }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { status = "后台同步暂未完成：${e.message.orEmpty().take(90)}"; checkedFolder = false }
        }
    }

    // A delegated var enabled already owns the JVM setEnabled(Boolean) signature.
    fun updateEnabled(value: Boolean) {
        enabled = value && hasDirectoryPermission
        intent = if (!value) "disabled" else if (enabled) "enabled" else "needsAuthorization"
        config.edit().putBoolean("enabled", enabled).putString("userIntent", intent).apply()
        if (!hasDirectoryPermission) status = "请先授权备份目录完整读写权限"
        else if (!enabled) status = "全局实时备份已关闭（保留历史文件）"
        else { checkedFolder = false; markDirty(); status = "等待同步" }
    }

    suspend fun authorize(uri: Uri, resultFlags: Int) = mutex.withLock {
        require(DocumentsContract.isTreeUri(uri)) { "请选择文件夹而不是单个文件" }
        val flags = resultFlags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        require(flags == (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)) {
            "系统未提供完整读写权限，请重新选择文件夹"
        }
        busy = true
        try {
            val previous = tree
            val listed = withContext(Dispatchers.IO) {
                resolver.takePersistableUriPermission(uri, flags)
                BackupTreeStore(context, uri).versions()
            }
            tree = uri
            // Approval is scoped to the selected directory, not the device.
            if (previous != uri) {
                check(config.edit().putString("tree", uri.toString()).remove("approvedTree").commit()) { "无法保存目录授权设置" }
                contentFingerprint = null
                lastCommitted = null
                lastSuccess = 0L
            } else check(config.edit().putString("tree", uri.toString()).commit()) { "无法保存目录授权设置" }
            if (previous != null && previous != uri) withContext(Dispatchers.IO) {
                runCatching { resolver.releasePersistableUriPermission(previous, flags) }
            }
            checkedFolder = true
            acceptListing(listed)
            markDirty()
        } finally { busy = false }
    }

    suspend fun useDefaultDirectory() = mutex.withLock {
        val previous = tree
        check(config.edit().remove("tree").remove("approvedTree").commit()) { "无法保存默认目录" }
        tree = null
        if (previous != null) withContext(Dispatchers.IO) {
            runCatching { resolver.releasePersistableUriPermission(previous,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        }
        checkedFolder = false
        contentFingerprint = null
        lastCommitted = null
        lastSuccess = 0L
        markDirty()
        inspectLocked()
    }

    private fun store(): BackupTreeStore = BackupTreeStore(context, tree)
    private fun directoryIdentity(): String = tree?.toString() ?: "mediastore:Download/NLmusic备份/"
    private fun acceptListing(listed: List<BackupVersion>) {
        versions = listed
        // A new installation has no approval. Never write an empty replacement
        // or prune prior installations before the user makes an explicit choice.
        needsDecision = BackupSyncPolicy.needsDecision(config.getString("approvedTree", null) == directoryIdentity(), listed.size)
        if (!needsDecision) config.edit().putString("approvedTree", directoryIdentity()).apply()
        status = when {
            pendingRecovery -> "上次恢复未完成，请继续恢复"
            needsDecision -> "发现历史备份：请选择恢复版本，或明确保留当前数据"
            !enabled -> "全局实时备份已关闭"
            else -> "等待同步"
        }
    }
    private suspend fun inspectLocked() {
        val listed = withContext(Dispatchers.IO) { store().versions() }
        checkedFolder = true
        acceptListing(listed)
    }
    suspend fun refreshVersions() = mutex.withLock {
        busy = true
        try { inspectLocked() } finally { busy = false }
    }
    suspend fun keepCurrent() = mutex.withLock {
        check(initialized && !pendingRecovery) { "请先处理未完成的恢复或等待初始化" }
        config.edit().putString("approvedTree", directoryIdentity()).commit()
        needsDecision = false
        checkedFolder = true
        markDirty()
        status = if (enabled) "已保留当前数据，等待同步" else "已保留当前数据，同步已关闭"
    }

    suspend fun syncNow() = mutex.withLock {
        check(initialized && !pendingRecovery) { "请先处理未完成的恢复或等待初始化" }
        check(!restoring && !user.backupRestoring) { "正在恢复数据" }
        busy = true
        try {
            inspectLocked()
            check(!needsDecision) { "请先选择恢复历史版本或保留当前数据" }
            syncLocked(true)
        } finally { busy = false }
    }

    private suspend fun snapshot(): Pair<ByteArray, String> {
        val raw = user.exportGlobalBackup()
        return withContext(Dispatchers.IO) {
            val bytes = raw.toByteArray(Charsets.UTF_8)
            require(bytes.size in 1..BackupCodec.MAX_BYTES) { "备份超过 32 MiB，旧版本保留" }
            // Refuse a file which this version of the app cannot restore.
            BackupCodec.decode(raw)
            val canonical = JSONObject(raw).apply { remove("exportedAt") }.toString()
            bytes to BackupVersionPolicy.sha256(canonical.toByteArray(Charsets.UTF_8))
        }
    }

    private suspend fun syncLocked(force: Boolean) {
        val listRevision = changes.get()
        val localRevision = user.backupRevision()
        val statsRevision = user.statistics.backupRevision()
        status = "正在生成并验证备份…"
        val (bytes, fingerprint) = snapshot()
        if (listRevision != changes.get() || localRevision != user.backupRevision() || user.backupRestoring) {
            status = "音乐库正在变化，将自动重试"
            check(!force) { "音乐库正在变化，请稍后再次手动备份" }
            return
        }
        if (!force && !enabled) return
        val target = store()
        val previous = lastCommitted
        val same = !force && fingerprint == contentFingerprint && previous != null &&
            withContext(Dispatchers.IO) { target.versions().any { it == previous } }
        if (!same) {
            val saved = withContext(Dispatchers.IO) { target.save(bytes, lineage) }
            lastCommitted = saved
            contentFingerprint = fingerprint
            lastSuccess = saved.timestamp
            // Pruning failure must not turn a committed snapshot into a failed one.
            withContext(Dispatchers.IO) { runCatching { target.prune(lineage, saved) } }
            versions = withContext(Dispatchers.IO) { target.versions() }
        }
        lastLists = listRevision
        lastLocal = localRevision
        lastStats = statsRevision
        lastStatsWrite = SystemClock.elapsedRealtime()
        status = if (enabled) "已同步" else "手动备份已保存（自动同步关闭）"
    }

    suspend fun readVersion(version: BackupVersion): BackupRestoreCandidate = mutex.withLock {
        withContext(Dispatchers.IO) {
            val target = store()
            val listed = target.versions().firstOrNull { it == version } ?: error("此版本已不存在")
            target.read(listed)
        }
    }
    private fun readJournal(file: AtomicFile, name: String): BackupRestoreCandidate {
        val bytes = file.openRead().use { it.readNBytes(BackupCodec.MAX_BYTES + 1) }
        require(bytes.size in 1..BackupCodec.MAX_BYTES) { "恢复日志无效" }
        return BackupRestoreCandidate(name, bytes, BackupCodec.decode(bytes.toString(Charsets.UTF_8)))
    }
    private fun saveJournal(file: AtomicFile, bytes: ByteArray) {
        val output = file.startWrite()
        try { output.write(bytes); file.finishWrite(output) }
        catch (e: Exception) { file.failWrite(output); throw e }
        // Verify the journal before changing any live store.
        check(readJournal(file, "恢复日志").bytes.contentEquals(bytes)) { "恢复日志写入校验失败" }
    }
    suspend fun readPending(): BackupRestoreCandidate = mutex.withLock {
        withContext(Dispatchers.IO) { readJournal(journal, "未完成的恢复") }
    }
    suspend fun readCheckpoint(): BackupRestoreCandidate = mutex.withLock {
        withContext(Dispatchers.IO) { readJournal(checkpoint, "恢复前检查点") }
    }
    suspend fun discardPending() = mutex.withLock {
        check(pendingRecovery && !restoring)
        withContext(Dispatchers.IO) { journal.delete() }
        pendingRecovery = false
        // Require a fresh decision, so a potentially partial library cannot immediately
        // become the newest automatic backup after a failed restore.
        config.edit().remove("approvedTree").commit()
        checkedFolder = false
        needsDecision = true
        enabled = false
        intent = "disabled"
        config.edit().putBoolean("enabled", false).putString("userIntent", intent).apply()
        status = "恢复日志已放弃，自动同步关闭；请检查音乐库或恢复其他历史版本"
    }
    /** Journal protects process death across the existing multi-store restore.
     * Replaying the same snapshot is idempotent. External version files are immutable. */
    suspend fun restore(candidate: BackupRestoreCandidate, resumePending: Boolean = false) =
        withContext(NonCancellable + Dispatchers.Main.immediate) {
            mutex.withLock {
                check(BackupSyncPolicy.canRestore(initialized, pendingRecovery, resumePending)) { "请先继续上次未完成的恢复或等待初始化" }
                restoring = true
                busy = true
                try {
                    MusicRuntime.pauseForLibraryRestore()
                    var sharedCheckpointSaved = resumePending
                    if (!resumePending) {
                        // Always create a verified private checkpoint, even if a user
                        // imports manually without a writable shared directory.
                        val (bytes, _) = snapshot()
                        sharedCheckpointSaved = withContext(Dispatchers.IO) {
                            saveJournal(checkpoint, bytes)
                            runCatching { store().save(bytes, lineage); true }.getOrDefault(false)
                        }
                    }
                    // Rollback to the checkpoint replaces the recovery target too.
                    if (!resumePending || candidate.name == "恢复前检查点") {
                        try {
                            withContext(Dispatchers.IO) { saveJournal(journal, candidate.bytes) }
                        } finally {
                            pendingRecovery = withContext(Dispatchers.IO) {
                                journal.baseFile.exists() || File(journal.baseFile.path + ".bak").exists()
                            }
                        }
                    }
                    user.restoreBackup(candidate.backup)
                    withContext(Dispatchers.IO) {
                        journal.delete()
                        check(!journal.baseFile.exists() && !File(journal.baseFile.path + ".bak").exists()) {
                            "恢复已写入，但恢复日志未清除，请重试"
                        }
                    }
                    pendingRecovery = false
                    config.edit().putString("approvedTree", directoryIdentity()).commit()
                    needsDecision = false
                    contentFingerprint = null
                    markDirty()
                    status = if (sharedCheckpointSaved) "恢复成功，等待同步"
                        else "恢复成功；操作前检查点仅保存在应用内部"
                } catch (e: Exception) {
                    status = if (pendingRecovery) "恢复未完成，自动同步已暂停；可继续恢复" else "恢复失败，原数据未被覆盖"
                    throw e
                } finally {
                    busy = false
                    restoring = false
                }
            }
        }
}
