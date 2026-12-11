package com.apple.android.music

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.util.AtomicFile
import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/** Installs before Activity/Compose/Media3; retains the original Android handler. */
class NLmusicApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReportStore.install(this)
    }
}

internal object CrashReportStore {
    private val installed = AtomicBoolean(false)
    private val capturing = AtomicBoolean(false)
    private val crumbs = ConcurrentLinkedQueue<String>()
    private fun prefs(context: Context) = context.getSharedPreferences("nlmusic_crash_report", Context.MODE_PRIVATE)
    private fun file(context: Context) = AtomicFile(File(context.filesDir, "last_uncaught_crash.txt"))

    /** Call only with fixed, non-personal diagnostic phase names, never track or account data. */
    fun phase(label: String) {
        if (label.length > 100) return
        crumbs.add("${Instant.now()} $label")
        while (crumbs.size > 40) crumbs.poll()
    }

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (capturing.compareAndSet(false, true)) capture(app, thread, error)
            } catch (_: Throwable) {
                // Reporting must never swallow or replace the original fatal exception.
            } finally {
                if (previous != null) previous.uncaughtException(thread, error)
                else { Process.killProcess(Process.myPid()); kotlin.system.exitProcess(10) }
            }
        }
        phase("application.start")
    }

    private fun device(context: Context): String = buildString {
        appendLine("NLmusic 崩溃诊断 · ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Package: ${context.packageName}")
        appendLine("Android: ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}; ${Build.DEVICE}")
        appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("Process: ${Application.getProcessName()} (pid=${Process.myPid()})")
        val runtime = Runtime.getRuntime()
        appendLine("Java heap: free=${runtime.freeMemory()} total=${runtime.totalMemory()} max=${runtime.maxMemory()}")
    }

    private fun capture(context: Context, thread: Thread, error: Throwable) {
        val time = System.currentTimeMillis()
        val details = buildString {
            append(device(context))
            appendLine("Captured: ${Instant.ofEpochMilli(time)}")
            appendLine("Thread: ${thread.name} (#${thread.id})")
            appendLine("Exception chain / stack frames (redacted):")
            val visited = java.util.IdentityHashMap<Throwable, Boolean>()
            fun trace(e: Throwable, level: Int, prefix: String) {
                if (level > 12 || visited.size >= 32 || visited.put(e, true) != null || length > 110_000) return
                // Exception messages can contain account or user content. Keep type and frames only.
                appendLine("$prefix${e.javaClass.name}")
                // Diagnostic JVM-generated structural messages are useful after R8.
                if (e is IndexOutOfBoundsException || e is ClassCastException || e is NoSuchMethodError ||
                    e is NoClassDefFoundError || e is VerifyError || e is OutOfMemoryError) {
                    e.message?.take(320)?.let { appendLine("  detail: ${CrashReportRedaction.clean(it)}") }
                }
                e.stackTrace.take(160).forEach { appendLine("  at $it") }
                e.suppressed.take(4).forEach { trace(it, level + 1, "Suppressed: ") }
                e.cause?.let { trace(it, level + 1, "Caused by: ") }
            }
            trace(error, 0, "")
            appendLine("Recent non-personal phases:")
            crumbs.toList().takeLast(40).forEach { appendLine(it) }
            appendLine("User credentials, arbitrary exception messages, track names and network payloads omitted. Structural JVM error detail may be included.")
        }
        val store = file(context)
        val output = store.startWrite()
        try {
            output.write(("$time\n" + CrashReportRedaction.clean(details)).toByteArray(Charsets.UTF_8))
            store.finishWrite(output)
        } catch (failure: Throwable) { store.failWrite(output); throw failure }
    }

    data class Pending(val timestamp: Long, val text: String)
    fun pending(context: Context): Pending? {
        val ack = prefs(context).getLong("acknowledged", 0L)
        val captured = runCatching {
            file(context).openRead().bufferedReader().use { input ->
                val time = input.readLine()?.toLongOrNull() ?: 0L
                if (time <= ack) null else Pending(time, input.readText().take(160_000))
            }
        }.getOrNull()
        val exit = runCatching {
            context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(context.packageName, 0, 12).orEmpty()
                .filter { it.timestamp > ack && it.reason in setOf(ApplicationExitInfo.REASON_CRASH,
                    ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_LOW_MEMORY) }
                .maxByOrNull { it.timestamp }
        }.getOrNull()
        // Java crash and OS exit are the same incident when timestamps are close.
        if (captured != null && (exit == null || exit.timestamp <= captured.timestamp + 120_000)) {
            val extra = exit?.let { "\nAndroid exit reason=${it.reason}, status=${it.status}, PSS=${it.pss} KiB, RSS=${it.rss} KiB" }.orEmpty()
            return Pending(maxOf(captured.timestamp, exit?.timestamp ?: 0), captured.text + extra)
        }
        return exit?.let {
            val reason = when (it.reason) {
                ApplicationExitInfo.REASON_CRASH -> "Java crash"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
                ApplicationExitInfo.REASON_ANR -> "ANR"
                else -> "Low memory termination"
            }
            Pending(it.timestamp, device(context) + "Previous exit: ${Instant.ofEpochMilli(it.timestamp)}\n" +
                "Reason: $reason (${it.reason})\nStatus: ${it.status}\nProcess: ${it.processName}\n" +
                "PSS=${it.pss} KiB, RSS=${it.rss} KiB, importance=${it.importance}\n" +
                "Android did not provide an in-process Java stack for this incident. Raw OS traces are not exported automatically.")
        }
    }
    fun acknowledge(context: Context, report: Pending) {
        prefs(context).edit().putLong("acknowledged", maxOf(report.timestamp,
            prefs(context).getLong("acknowledged", 0L))).commit()
    }
}
