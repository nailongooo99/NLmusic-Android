package com.apple.android.music

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Process
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeFormatterBuilder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Optional application diagnostics. Hot paths enqueue bounded records only.
 * A worker redacts, formats and persists them; no request bodies or credentials.
 * A shared on-disk generation synchronizes clear/enable with the passport process.
 */
internal object RuntimeLog {
    private const val LIMIT = 20_000
    private const val MAX_FILE_BYTES = 8 * 1024 * 1024
    private data class Config(val enabled: Boolean = false, val clearedAt: Long = 0)
    private data class Entry(val time: Long, val sequence: Long, val area: String, val detail: String, val error: Throwable?)
    private val timestamp = DateTimeFormatterBuilder().appendInstant(3).toFormatter()
    private val buffer = RuntimeLogBuffer(LIMIT)
    private val queue = ArrayBlockingQueue<Entry>(4096)
    private val sequence = AtomicLong()
    private val processSession = java.util.UUID.randomUUID().toString().take(12)
    private val dropped = AtomicLong()
    private val counters = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    fun count(category: String) {
        if (category in setOf("sourceAttempts", "mediaChecks", "playerFailures", "downloadRecoveries"))
            counters.computeIfAbsent(category) { AtomicLong() }.incrementAndGet()
    }
    fun counts(): String = listOf("sourceAttempts", "mediaChecks", "playerFailures", "downloadRecoveries").joinToString(" ") {
        "$it=${counters[it]?.get() ?: 0}"
    }
    private val writer = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "NLmusic-runtime-log").apply { isDaemon = true }
    }
    @Volatile private var config = Config()
    @Volatile private var directory: File? = null
    @Volatile private var lastWriteFailed = false
    @Volatile private var processLabel = "main"
    private var loaded = false
    private var dirty = false
    private var lastPersistAt = 0L

    @Synchronized fun install(context: Context) {
        if (directory != null) return
        directory = context.applicationContext.filesDir
        processLabel = if (Application.getProcessName().endsWith(":passport_verification")) "passport" else "main"
        writer.scheduleWithFixedDelay({
            try { tick() } catch (_: Exception) { lastWriteFailed = true }
        }, 0L, 1500L, TimeUnit.MILLISECONDS)
    }

    private fun configFile(dir: File) = AtomicFile(File(dir, "runtime_log_control_v2.txt"))
    private fun readConfig(dir: File): Config = try {
        val parts = configFile(dir).openRead().bufferedReader().use { it.readLine().split(' ') }
        Config(parts[0] == "1", parts.getOrNull(1)?.toLongOrNull() ?: 0L)
    } catch (_: Exception) { Config() }

    private fun writeConfig(dir: File, value: Config) {
        val store = configFile(dir)
        val out = store.startWrite()
        try {
            out.write("${if (value.enabled) 1 else 0} ${value.clearedAt}".toByteArray(Charsets.UTF_8))
            store.finishWrite(out)
        } catch (error: Exception) { store.failWrite(out); throw error }
        config = value
    }

    /** Settings calls these on IO, never on a frame callback. */
    fun isEnabled(): Boolean = directory?.let { readConfig(it).enabled } ?: false
    fun enabledFast(): Boolean = config.enabled

    @Synchronized fun setEnabled(enabled: Boolean) {
        val dir = checkNotNull(directory) { "日志尚未初始化" }
        val old = readConfig(dir)
        if (old.enabled && !enabled) tick(force = true)
        writeConfig(dir, old.copy(enabled = enabled))
        if (!enabled) queue.clear()
    }

    @Synchronized fun clearHistory() {
        val dir = checkNotNull(directory) { "日志尚未初始化" }
        val old = readConfig(dir)
        writeConfig(dir, old.copy(clearedAt = System.currentTimeMillis()))
        queue.clear()
        buffer.clear()
        dropped.set(0)
        counters.clear()
        listOf("main", "passport").forEach { AtomicFile(File(dir, "runtime_log_$it.txt")).delete() }
        dirty = false
    }

    private fun afterClear(row: String, cutoff: Long): Boolean {
        if (cutoff == 0L) return true
        return runCatching { Instant.parse(row.substringBefore(' ')).toEpochMilli() > cutoff }.getOrDefault(false)
    }

    private fun read(target: File, cutoff: Long): List<String> = try {
        AtomicFile(target).openRead().bufferedReader(Charsets.UTF_8).use { input ->
            val history = RuntimeLogBuffer(LIMIT)
            input.lineSequence().take(LIMIT).forEach {
                if (afterClear(it, cutoff)) history.append(it.take(8500))
            }
            history.snapshot()
        }
    } catch (_: Exception) { emptyList() }

    fun event(area: String, detail: String) = enqueue(area, detail, null)

    fun track(area: String, song: MusicTrack, detail: String = "") {
        if (!config.enabled) return
        // Song metadata is user-authorized diagnostics; never serialize the full
        // MusicTrack (extra/playableUri/cover may contain credentials or paths).
        enqueue(area, "platform=${song.platform.key} id=${song.id.take(160)} title=${song.title.take(320)} artist=${song.artist.take(320)} durationMs=${song.duration} $detail", null)
    }

    fun error(area: String, detail: String, error: Throwable) = enqueue(area, detail, error)

    private fun enqueue(area: String, detail: String, error: Throwable?) {
        if (!config.enabled) return
        if (!queue.offer(Entry(System.currentTimeMillis(), sequence.incrementAndGet(), area.take(160), detail.take(8192), error)))
            dropped.incrementAndGet()
    }

    /** Stable anonymous correlation ID; never persist the script URL itself. */
    private val sourceIds = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun sourceId(value: String): String {
        sourceIds[value]?.let { return it }
        if (sourceIds.size >= 128) sourceIds.clear()
        val hex = "0123456789abcdef"
        return MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .take(6).joinToString("") { byte ->
                val n = byte.toInt() and 255
                "${hex[n ushr 4]}${hex[n and 15]}"
            }.also { sourceIds.putIfAbsent(value, it) }
    }

    private fun format(entry: Entry): String {
        val prefix = "${timestamp.format(Instant.ofEpochMilli(entry.time))} [$processLabel:${Process.myPid()}:${entry.sequence.toString().padStart(12, '0')}] "
        val errorDetails = entry.error?.let { error ->
            val visited = java.util.IdentityHashMap<Throwable, Boolean>()
            generateSequence(error) { it.cause?.takeUnless { cause -> visited.containsKey(cause) } }
                .take(12).joinToString(" <- ") {
                    visited[it] = true
                    it.javaClass.name + " " + it.stackTrace.take(40).joinToString(" <- ") { frame ->
                        "${frame.className}.${frame.methodName}:${frame.lineNumber}"
                    }
                }
        }.orEmpty()
        return prefix + RuntimeLogText.clean(entry.area) + " | build=${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE}) commit=${BuildConfig.SOURCE_COMMIT} session=$processSession " +
            RuntimeLogText.clean(entry.detail + if (errorDetails.isEmpty()) "" else " exception=$errorDetails")
    }

    @Synchronized private fun tick(force: Boolean = false) {
        val dir = directory ?: return
        val current = readConfig(dir)
        val cutoff = current.clearedAt
        val cleared = cutoff != config.clearedAt
        if (cleared) {
            val retained = buffer.snapshot().filter { afterClear(it, cutoff) }
            buffer.clear()
            buffer.restore(retained)
            dirty = true
        }
        config = current
        val target = File(dir, "runtime_log_$processLabel.txt")
        if (!loaded) {
            buffer.restore(read(target, cutoff))
            loaded = true
        }
        if (!current.enabled) {
            queue.clear()
            if (cleared) {
                AtomicFile(target).delete()
                dirty = false
            }
            if (!dirty) return
        }
        val entries = ArrayList<Entry>()
        queue.drainTo(entries)
        entries.filter { it.time > cutoff }.forEach {
            buffer.append(format(it))
            dirty = true
        }
        val lost = dropped.getAndSet(0)
        if (lost > 0) {
            buffer.append(format(Entry(System.currentTimeMillis(), sequence.incrementAndGet(), "diagnostics", "queue overflow: $lost events dropped", null)))
            dirty = true
        }
        if (!dirty) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastPersistAt < 5000L) return
        // Keep a bounded byte budget as well as a row budget.
        var bytes = 0
        val rows = buffer.snapshot().asReversed().takeWhile {
            bytes += it.toByteArray(Charsets.UTF_8).size + 1
            bytes <= MAX_FILE_BYTES
        }.asReversed()
        val store = AtomicFile(target)
        val out = store.startWrite()
        try {
            out.bufferedWriter(Charsets.UTF_8).let { output ->
                rows.forEach { output.appendLine(it) }
                output.flush()
            }
            store.finishWrite(out)
            dirty = false
            lastPersistAt = now
            lastWriteFailed = false
        } catch (error: Exception) { store.failWrite(out); lastWriteFailed = true }
    }

    /** Call on IO; include current queued records before exporting. */
    @Synchronized fun snapshot(): List<String> {
        val dir = directory ?: return emptyList()
        runCatching { tick() }
        val cutoff = readConfig(dir).clearedAt
        val other = if (processLabel == "main") "passport" else "main"
        return (buffer.snapshot().filter { afterClear(it, cutoff) } +
            read(File(dir, "runtime_log_$other.txt"), cutoff)).distinct().sorted().takeLast(LIMIT)
    }

    fun recentInMemory(count: Int): List<String> = buffer.snapshot().takeLast(count)

    fun exportText(): String = buildString {
        appendLine("NLmusic 全局运行日志 · ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("导出时间：${Instant.now()} · Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        appendLine("设备：${Build.MANUFACTURER} ${Build.MODEL} · WebView：${runCatching { android.webkit.WebView.getCurrentWebViewPackage()?.versionName }.getOrNull() ?: "unknown"}")
        appendLine("全局记录：${if (isEnabled()) "启用" else "关闭"}")
        if (lastWriteFailed) appendLine("注意：本机日志持久化曾失败。")
        val records = snapshot()
        appendLine("共 ${records.size} 条，UTC 时间由早到晚。")
        appendLine("应用主动记录的诊断事件，敏感信息脱敏；不包含其他应用 Logcat。")
        appendLine("R8 已混淆的堆栈需要对应版本 mapping.txt 还原。")
        records.forEach { appendLine(it) }
    }
}
