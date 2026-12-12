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
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Executors

/** Installs before Activity/Compose/Media3; retains the original Android handler. */
class NLmusicApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installRuntimeDiagnostics()
        installCrashDiagnostics()
    }

    private fun installRuntimeDiagnostics() {
        try { RuntimeLog.install(this) }
        catch (error: LinkageError) { android.util.Log.e("NLmusic", "Runtime diagnostics linkage failure", error) }
        catch (error: Exception) { android.util.Log.e("NLmusic", "Runtime diagnostics unavailable", error) }
    }

    private fun installCrashDiagnostics() {
        try { CrashReportStore.install(this) }
        catch (error: LinkageError) { android.util.Log.e("NLmusic", "Crash diagnostics linkage failure", error) }
        catch (error: Exception) { android.util.Log.e("NLmusic", "Crash diagnostics unavailable", error) }
    }
}

internal object CrashReportStore {
    private var installedHandler: Thread.UncaughtExceptionHandler? = null
    @Volatile private var appContext: Context? = null
    private val phaseRevision = AtomicLong(0)
    private val phaseWriteScheduled = AtomicBoolean(false)
    private val phaseWriter = Executors.newSingleThreadExecutor { task ->
        Thread(task, "NLmusic-crash-phase").apply { isDaemon = true }
    }
    private val capturing = AtomicBoolean(false)
    private val crumbs = ConcurrentLinkedQueue<String>()
    private fun prefs(context: Context) = context.getSharedPreferences("nlmusic_crash_report", Context.MODE_PRIVATE)
    private fun file(context: Context) = AtomicFile(File(context.filesDir, "last_uncaught_crash.txt"))

    /** Call only with fixed, non-personal diagnostic phase names, never track or account data. */
    fun phase(label: String) {
        if (!label.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) return
        RuntimeLog.event("phase", label)
        crumbs.add("${Instant.now()} $label")
        while (crumbs.size > 40) crumbs.poll()
        phaseRevision.incrementAndGet()
        schedulePhaseWrite()
    }

    private fun phaseFile(context: Context, pid: Int) = File(context.filesDir, "crash_phases_$pid.txt")
    private fun schedulePhaseWrite() {
        val app = appContext ?: return
        if (!phaseWriteScheduled.compareAndSet(false, true)) return
        phaseWriter.execute {
            val revision = phaseRevision.get()
            try {
                val store = AtomicFile(phaseFile(app, Process.myPid()))
                val out = store.startWrite()
                try {
                    out.write(crumbs.toList().takeLast(40).joinToString("\n").toByteArray(Charsets.UTF_8))
                    store.finishWrite(out)
                } catch (error: Exception) { store.failWrite(out); throw error }
                app.filesDir.listFiles { file -> file.name.matches(Regex("crash_phases_[0-9]+\\.txt")) }
                    ?.sortedByDescending { it.lastModified() }?.drop(6)?.forEach { it.delete() }
            } catch (_: Exception) {
                // Best-effort diagnostics never interrupt playback or UI rendering.
            } finally {
                phaseWriteScheduled.set(false)
                if (phaseRevision.get() != revision) schedulePhaseWrite()
            }
        }
    }

    @Synchronized fun install(context: Context) {
        val app = context.applicationContext
        appContext = app
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (installedHandler != null && previous === installedHandler) return
        val handler = Thread.UncaughtExceptionHandler { thread, error ->
            try {
                if (capturing.compareAndSet(false, true)) {
                    try {
                        runCatching { RuntimeLog.error("crash", "uncaught exception", error) }
                        capture(app, thread, error)
                    }
                    catch (_: Throwable) {
                        // A small independent file helps when allocation or AtomicFile fails.
                        runCatching {
                            val now = System.currentTimeMillis()
                            File(app.filesDir, "last_uncaught_crash_minimal.txt").writeText(
                                "$now\nNLmusic ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                                    "Process PID=${Process.myPid()}\nCaptured: ${Instant.ofEpochMilli(now)}\n" +
                                    error.javaClass.name + "\n" + error.stackTrace.take(24).joinToString("\n") { "  at $it" },
                                Charsets.UTF_8)
                        }
                    }
                }
            } finally {
                if (previous != null) previous.uncaughtException(thread, error)
                else { Process.killProcess(Process.myPid()); kotlin.system.exitProcess(10) }
            }
        }
        val first = installedHandler == null
        Thread.setDefaultUncaughtExceptionHandler(handler)
        installedHandler = handler
        phase(if (first) "application.start" else "application.crash_handler_restored")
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
            appendLine("Recent application diagnostic events (in memory):")
            RuntimeLog.recentInMemory(40).forEach { appendLine(it) }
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
        val captured = listOf(file(context), AtomicFile(File(context.filesDir, "last_uncaught_crash_minimal.txt")))
            .mapNotNull { store -> runCatching {
                store.openRead().bufferedReader().use { input ->
                    val time = input.readLine()?.toLongOrNull() ?: 0L
                    if (time <= ack) null else Pending(time, CrashReportRedaction.clean(input.readText().take(160_000)))
                }
            }.getOrNull() }.maxByOrNull { it.timestamp }
        val exit = runCatching {
            context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(context.packageName, 0, 12).orEmpty()
                .filter { it.timestamp > ack && it.reason in setOf(ApplicationExitInfo.REASON_CRASH,
                    ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_LOW_MEMORY) }
                .maxByOrNull { it.timestamp }
        }.getOrNull()
        // Java crash and OS exit are the same incident when timestamps are close.
        if (captured != null) {
            val capturedPid = Regex("(?:pid=|PID=)([0-9]+)").find(captured.text)?.groupValues?.get(1)?.toIntOrNull()
            val sameIncident = exit != null && capturedPid == exit.pid &&
                kotlin.math.abs(exit.timestamp - captured.timestamp) <= 120_000L
            if (sameIncident && exit != null) {
                return Pending(maxOf(captured.timestamp, exit.timestamp), captured.text +
                    "\nAndroid exit reason=${exit.reason}, status=${exit.status}, PSS=${exit.pss} KiB, RSS=${exit.rss} KiB")
            }
            if (exit == null || captured.timestamp >= exit.timestamp) return captured
        }
        return exit?.let {
            val reason = when (it.reason) {
                ApplicationExitInfo.REASON_CRASH -> "Java crash"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
                ApplicationExitInfo.REASON_ANR -> "ANR"
                else -> "Low memory termination"
            }
            val priorPhases = runCatching {
                AtomicFile(phaseFile(context, it.pid)).openRead().bufferedReader().use { input ->
                    input.readText().take(8000).lineSequence().filter { line ->
                        runCatching { Instant.parse(line.substringBefore(' ')).toEpochMilli() <= it.timestamp }.getOrDefault(false)
                    }.joinToString("\n")
                }
            }.getOrDefault("")
            Pending(it.timestamp, CrashReportRedaction.clean(device(context) +
                "The device/process/Java heap above are sampled after restart, not at the crash.\n" +
                "Previous exit: ${Instant.ofEpochMilli(it.timestamp)}\n" +
                "Reason: $reason (${it.reason})\nStatus: ${it.status}\nPrevious process: ${it.processName} (pid=${it.pid})\n" +
                "PSS=${it.pss} KiB, RSS=${it.rss} KiB, importance=${it.importance}\n" +
                "Android did not provide an in-process Java stack for this incident. Raw OS traces are not exported automatically.\n" +
                "Last persisted non-personal phases (best effort):\n${priorPhases.ifBlank { "Unavailable" }}"))
        }
    }
    fun acknowledge(context: Context, report: Pending) {
        prefs(context).edit().putLong("acknowledged", maxOf(report.timestamp,
            prefs(context).getLong("acknowledged", 0L))).commit()
    }
}
