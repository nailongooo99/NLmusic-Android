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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * App-owned diagnostic events, not unrestricted system Logcat.
 * The main and passport processes write separate atomic files; exports merge their
 * newest 1000 records. All disk I/O is off the main thread. No automatic upload.
 */
internal object RuntimeLog {
    private const val LIMIT = 1000
    private val timestamp = DateTimeFormatterBuilder().appendInstant(3).toFormatter()
    private val buffer = RuntimeLogBuffer(LIMIT)
    private val sequence = AtomicLong()
    private val revision = AtomicLong()
    private val scheduled = AtomicBoolean()
    private val writer = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "NLmusic-runtime-log").apply { isDaemon = true }
    }
    @Volatile private var file: File? = null
    @Volatile private var directory: File? = null
    @Volatile private var loadComplete = false
    @Volatile private var lastWriteFailed = false
    @Volatile private var processLabel = "main"

    @Synchronized fun install(context: Context) {
        if (file != null) return
        val app = context.applicationContext
        val dir = app.filesDir
        processLabel = if (Application.getProcessName().endsWith(":passport_verification")) "passport" else "main"
        directory = dir
        val target = File(dir, "runtime_log_$processLabel.txt")
        file = target
        writer.execute {
            buffer.restore(read(target))
            loadComplete = true
            scheduleFlush()
        }
        event("application", "start version=${BuildConfig.VERSION_NAME} code=${BuildConfig.VERSION_CODE} API=${Build.VERSION.SDK_INT} device=${Build.MANUFACTURER}/${Build.MODEL} process=$processLabel")
    }

    private fun read(target: File): List<String> = try {
        target.bufferedReader(Charsets.UTF_8).use { input ->
            val history = RuntimeLogBuffer(LIMIT)
            input.lineSequence().take(2000).forEach { history.append(it.take(2200)) }
            history.snapshot()
        }
    } catch (_: java.io.FileNotFoundException) { emptyList() }
      catch (_: Exception) { emptyList() }

    fun event(area: String, detail: String) {
        try {
            val now = timestamp.format(Instant.ofEpochMilli(System.currentTimeMillis()))
            val serial = sequence.incrementAndGet().toString().padStart(12, '0')
            buffer.append("$now [$processLabel:${Process.myPid()}:$serial] ${RuntimeLogText.clean(area)} | ${RuntimeLogText.clean(detail)}")
            revision.incrementAndGet()
            scheduleFlush()
        } catch (_: Exception) { /* Diagnostics must not break the app. */ }
    }

    fun error(area: String, detail: String, error: Throwable) {
        // Exception messages may contain credentials or account data. Record type/cause
        // and bounded stack frames instead; callers provide safe structured context.
        val chain = generateSequence(error) { it.cause }.take(5).joinToString(" <- ") {
            it.javaClass.name
        }
        val frames = error.stackTrace.take(8).joinToString(" <- ") {
            "${it.className}.${it.methodName}:${it.lineNumber}"
        }
        event(area, "$detail exception=$chain stack=$frames")
    }

    /** Stable anonymous correlation ID; never persist the script URL itself. */
    fun sourceId(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .take(6).joinToString("") { "%02x".format(java.util.Locale.ROOT, it.toInt() and 255) }

    private fun scheduleFlush() {
        val target = file ?: return
        if (!loadComplete || !scheduled.compareAndSet(false, true)) return
        writer.schedule({
            val observed = revision.get()
            try {
                val store = AtomicFile(target)
                val out = store.startWrite()
                try {
                    out.write(buffer.snapshot().joinToString("\n").toByteArray(Charsets.UTF_8))
                    store.finishWrite(out)
                    lastWriteFailed = false
                } catch (error: Exception) {
                    store.failWrite(out)
                    throw error
                }
            } catch (_: Exception) {
                lastWriteFailed = true
            } finally {
                scheduled.set(false)
                if (revision.get() != observed) scheduleFlush()
            }
        }, 1200, TimeUnit.MILLISECONDS)
    }

    /** Call on IO: in-memory main history plus the other app process's last saved batch. */
    fun snapshot(): List<String> {
        val other = if (processLabel == "main") "passport" else "main"
        val saved = directory?.let { read(File(it, "runtime_log_$other.txt")) }.orEmpty()
        return (buffer.snapshot() + saved).distinct().sorted().takeLast(LIMIT)
    }

    fun recentInMemory(count: Int): List<String> = buffer.snapshot().takeLast(count)

    fun exportText(): String = buildString {
        appendLine("NLmusic 全局运行日志 · ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("导出时间：${Instant.now()} · Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        appendLine("设备：${Build.MANUFACTURER} ${Build.MODEL} · WebView：${runCatching { android.webkit.WebView.getCurrentWebViewPackage()?.versionName }.getOrNull() ?: "unknown"}")
        if (lastWriteFailed) appendLine("注意：本机日志持久化曾失败，当前内存记录仍可导出。")
        val records = snapshot()
        appendLine("共 ${records.size} 条，最多 1000 条，UTC 时间由早到晚。")
        appendLine("仅应用主动记录的诊断事件；不包含完整系统 Logcat、请求/响应原文、Cookie 或音源 URL。")
        appendLine("R8 已混淆的堆栈需要对应版本 mapping.txt 还原。")
        appendLine()
        records.forEach { appendLine(it) }
    }
}
