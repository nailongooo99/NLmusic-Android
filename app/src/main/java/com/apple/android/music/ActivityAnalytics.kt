package com.apple.android.music

import android.content.Context
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID

/**
 * Process-lifetime page usage analytics, enabled by default and user-disableable. Does not read Android ID, IMEI, serial,
 * MAC, accounts, location, search terms, track titles or device fingerprints.
 * An installation token survives a reboot/update, not a reinstall or reset.
 */
internal object ActivityAnalytics {
    // Set to the deployed HTTPS endpoint before building. Empty = no network.
    private val ENDPOINT = BuildConfig.ANALYTICS_ENDPOINT
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Report>(capacity = 32)
    @Volatile private var generation = 0L
    private var session = UUID.randomUUID().toString()
    private var active: Visit? = null
    private var heartbeatJob: Job? = null

    private data class Visit(val context: Context, val installation: String, val session: String,
        val id: String, val page: String, val started: Long)
    private data class Report(val visit: Visit, val elapsed: Long, val closed: Boolean, val generation: Long)

    init {
        scope.launch {
            for (report in queue) {
                if (report.generation == generation) send(report)
            }
        }
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences("nailong_analytics_v1", Context.MODE_PRIVATE)

    @Synchronized fun visit(context: Context, page: String): String? {
        if (ENDPOINT.isBlank()) return null
        active?.takeIf { it.page == page }?.let { publish(false); return it.id }
        leave()
        val app = context.applicationContext
        val prefs = preferences(app)
        val id = prefs.getString("installation", null) ?: UUID.randomUUID().toString().also {
            if (!prefs.edit().putString("installation", it).commit()) return null
        }
        active = Visit(app, id, session, UUID.randomUUID().toString(), page, SystemClock.elapsedRealtime())
        publish(false)
        val visitId = active?.id ?: return null
        heartbeatJob = scope.launch {
            while (true) {
                delay(30_000L)
                heartbeat(visitId)
            }
        }
        return visitId
    }

    @Synchronized fun heartbeat(visitId: String) {
        if (active?.id == visitId) publish(false)
    }

    @Synchronized fun leave(visitId: String? = null) {
        if (visitId != null && active?.id != visitId) return
        publish(true)
        active = null
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    @Synchronized fun endSession() {
        leave()
        session = UUID.randomUUID().toString()
    }

    @Synchronized fun disable(context: Context) {
        generation++
        heartbeatJob?.cancel()
        heartbeatJob = null
        active = null
        session = UUID.randomUUID().toString()
        preferences(context.applicationContext).edit().remove("installation").apply()
    }

    private fun publish(closed: Boolean) {
        val visit = active ?: return
        val elapsed = ((SystemClock.elapsedRealtime() - visit.started) / 1000).coerceIn(0L, Int.MAX_VALUE.toLong())
        queue.trySend(Report(visit, elapsed, closed, generation))
    }

    private fun send(report: Report) {
        if (report.generation != generation) return
        val endpoint = runCatching { URI(ENDPOINT) }.getOrNull() ?: return
        if (!endpoint.scheme.equals("https", true) || endpoint.host.isNullOrBlank() ||
            endpoint.userInfo != null || endpoint.fragment != null) return
        val visit = report.visit
        val prefs = visit.context.getSharedPreferences("nailong_music_v1", Context.MODE_PRIVATE)
        if (!runCatching { prefs.getBoolean("analyticsEnabled", true) }.getOrDefault(false)) return
        val payload = JSONObject().put("installation", visit.installation)
            .put("session", visit.session).put("visit", visit.id).put("page", visit.page)
            .put("elapsed", report.elapsed).put("closed", report.closed)
            .put("model", Build.MODEL.take(80)).put("brand", Build.MANUFACTURER.take(60))
            .put("soc", Build.SOC_MODEL.take(80)).put("soc_vendor", Build.SOC_MANUFACTURER.take(60))
            .put("os", Build.VERSION.RELEASE.take(30)).put("sdk", Build.VERSION.SDK_INT)
            .put("app", runCatching { visit.context.packageManager.getPackageInfo(visit.context.packageName, 0).versionName }.getOrNull() ?: BuildConfig.VERSION_NAME)
        var connection: HttpURLConnection? = null
        try {
            InteractionNetworkGate.awaitIdleOnWorker()
            if (report.generation != generation) return
            val c = SafeNet.openConnection(ENDPOINT).also { connection = it }
            c.requestMethod = "POST"
            c.instanceFollowRedirects = false
            c.connectTimeout = 5000
            c.readTimeout = 5000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json")
            if (report.generation != generation) return
            c.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            // Best effort; the next heartbeat updates the same row. Never block UI or playback.
            c.responseCode
        } catch (_: Exception) {
            // No persistent offline telemetry or repeated retry storm.
        } finally { connection?.disconnect() }
    }
}
