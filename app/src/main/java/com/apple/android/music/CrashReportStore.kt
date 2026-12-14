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

internal object CrashReportStore {
    @Volatile private var appContext: Context? = null
    private val phaseRevision = AtomicLong(0)
    private val phaseWriteScheduled = AtomicBoolean(false)
    private val phaseWriter = Executors.newSingleThreadExecutor { task ->
        Thread(task, "NLmusic-crash-phase").apply { isDaemon = true }
    }
    private val crumbs = ConcurrentLinkedQueue<String>()
    private fun prefs(context: Context) = context.getSharedPreferences("nlmusic_crash_report", Context.MODE_PRIVATE)
    private fun file(context: Context) = AtomicFile(File(context.filesDir, "last_uncaught_crash.txt"))

    /** Call only with fixed, non-personal diagnostic phase names, never track or account data. */
    fun phase(label: String) {
        if (!label.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) return
        runCatching { RuntimeLog.event("phase", label) }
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
        if (appContext != null) return
        appContext = context.applicationContext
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
                .filter { it.timestamp > ack && (it.reason in setOf(ApplicationExitInfo.REASON_CRASH,
                    ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_LOW_MEMORY,
                    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE) ||
                    (it.reason == ApplicationExitInfo.REASON_SIGNALED && it.status in setOf(4, 6, 7, 8, 11))) }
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
                ApplicationExitInfo.REASON_LOW_MEMORY -> "Low memory termination"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Excessive resource usage"
                else -> "Fatal native signal"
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
