package com.apple.android.music

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Main-thread observation of audible playback; ordered, bounded, best-effort network delivery.
 * Never retries business writes (a timed-out write may already have succeeded).
 * No report for a preloaded, failed-to-start, local or other-platform stream.
 */
internal class QishuiPlaybackReporter(private val context: Context) {
    private class Session(
        val account: QishuiReportAccount,
        val device: Pair<String, String>,
        val trackId: String,
        val clock: QishuiPlaybackClock = QishuiPlaybackClock(),
        var duration: Long = 0L,
        var sampledAt: Long = -1L,
        var sampledForeground: Boolean = true,
        var foregroundMs: Long = 0L,
        var backgroundMs: Long = 0L
    )
    private class Delivery(
        val context: Context,
        val account: QishuiReportAccount,
        val device: Pair<String, String>,
        val path: String?,
        val body: JSONObject
    )
    private companion object {
        // Process-owned worker survives player replacement; bounded queue avoids background buildup.
        val queue = Channel<Delivery>(64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (event in queue) {
                if (MusicAccountVault.reportAccount() !== event.account ||
                    !QishuiProvider.reportingEnabled(event.context) ||
                    QishuiProvider.reportingDevice(event.context) != event.device) continue
                try {
                    if (event.path == null) QishuiProvider.reportTelemetry(event.body)
                    else QishuiProvider.reportBusiness(event.path, event.body, event.account.cookie, event.device)
                } catch (_: Exception) {
                    // Do not log response bodies, cookies, device IDs, or track IDs.
                    android.util.Log.d("NLmusicReport", "汽水播放上报暂不可用")
                }
            }
        }
    }
    private var session: Session? = null
    private var classifiedSong: MusicTrack? = null
    private var classifiedId: String? = null

    private fun sampleEnvironment(s: Session, now: Long) {
        if (s.clock.isRunning() && s.sampledAt >= 0) {
            val elapsed = (now - s.sampledAt).coerceAtLeast(0L)
            if (s.sampledForeground) s.foregroundMs += elapsed else s.backgroundMs += elapsed
        }
        s.sampledAt = now
        s.sampledForeground = MusicRuntime.isForeground
    }

    private fun active(s: Session): Boolean =
        QishuiProvider.reportingEnabled(context) && MusicAccountVault.reportAccount() === s.account &&
            QishuiProvider.reportingDevice(context) == s.device

    private fun send(s: Session, path: String?, body: JSONObject) {
        if (!active(s)) return
        queue.trySend(Delivery(context.applicationContext, s.account, s.device, path, body))
    }

    private fun params(s: Session) = JSONObject()
        .put("group_type", "track").put("group_id", s.trackId).put("media_type", "track")

    private fun event(name: String, params: JSONObject) = JSONObject()
        .put("event", name).put("params", params.toString())
        .put("time", System.currentTimeMillis() / 1000L)

    private fun telemetry(s: Session, isPlaying: Boolean, vararg events: JSONObject) {
        if (events.isEmpty()) return
        val foreground = MusicRuntime.isForeground
        val custom = JSONObject().put("pc_channel", "official")
            .put("is_playing", if (isPlaying) 1 else 0)
            .put("background_type", if (foreground) "foreground" else "background")
            .put("user_login_status", 1)
        val user = JSONObject().put("user_unique_id", s.device.first)
            .put("user_type", 12).put("user_id", s.account.userId)
            .put("user_is_auth", true).put("user_is_login", true)
            .put("device_id", s.device.first)
        val header = JSONObject().put("app_id", "386088").put("app_channel", "official")
            .put("channel", "official").put("pc_channel", "official")
            .put("os_name", "android").put("os_version", android.os.Build.VERSION.RELEASE.orEmpty())
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("custom", custom.toString())
        send(s, null, JSONObject().put("caller", "luna.desktop.client")
            .put("user", user).put("header", header)
            .put("events", JSONArray().apply { events.forEach { put(it) } }))
    }

    private fun start(s: Session) {
        // Only invoked once per actual active playback session.
        val media = JSONObject().put("id", s.trackId).put("type", "track")
        send(s, "/luna/pc/me/recently-played-media",
            JSONObject().put("media", JSONArray().put(media)))
        telemetry(s, true, event("audio_play", params(s)))
        val action = JSONObject().put("action_type", "play").put("item_type", "track")
            .put("item_id", s.trackId).put("scene_name", "").put("queue_type", "")
            .put("sub_queue_type", "").put("is_collected", false)
            .put("need_report_feed", false).put("feed_request_id", "")
            .put("is_listen_video", false)
        send(s, "/luna/pc/action", JSONObject().put("actions", JSONArray().put(action)))
    }

    /** Called from the real Media3 isPlaying callback and the process-owned progress tick. */
    fun observe(song: MusicTrack?, isPlaying: Boolean, position: Long, duration: Long) {
        val now = SystemClock.elapsedRealtime()
        if (classifiedSong !== song) {
            classifiedSong = song
            classifiedId = song?.takeIf { item ->
                item.platform == Platform.QISHUI && item.id.matches(Regex("[0-9]{1,25}")) &&
                    item.playableUri.startsWith("https://") &&
                    runCatching { JSONObject(item.extra).optString("qishuiStreamKind") }
                        .getOrDefault("") in setOf("entitled-clear", "public-preview")
            }?.id
        }
        val id = classifiedId
        // The stream must have been returned by the existing provider-owned authorization path.
        if (id == null) {
            finish("change_queue")
            return
        }
        val current = session
        if (current != null && (current.trackId != id || !active(current))) {
            finish("change_queue")
        }
        if (!isPlaying && session == null) return
        val s = session ?: run {
            if (!QishuiProvider.reportingEnabled(context)) return
            val account = MusicAccountVault.reportAccount() ?: return
            if (account.userId.isBlank()) return
            val device = QishuiProvider.reportingDevice(context) ?: return
            Session(account, device, id).also { session = it }
        }
        if (duration > 0L) s.duration = duration
        sampleEnvironment(s, now)
        if (!isPlaying) {
            val played = s.clock.pause(now)
            if (played > 0) telemetry(s, false, event("audio_over", durationParams(s, played, "pause")))
            return
        }
        if (s.clock.start(now)) start(s)
        if (s.clock.progressDue(now)) {
            val seconds = position.coerceAtLeast(0L) / 1000.0
            val value = java.math.BigDecimal.valueOf(seconds).stripTrailingZeros().toPlainString()
            telemetry(s, true, event("player_metrics", params(s).put("type", "progressed")
                .put("extra_data", value).put("duration", s.duration.coerceAtLeast(0L) / 1000.0)))
        }
    }

    private fun durationParams(s: Session, played: Long, reason: String): JSONObject =
        params(s).put("duration", played.coerceAtLeast(0L))
            .put("duration_pct", (played.toDouble() / s.duration.coerceAtLeast(1L)).coerceIn(0.0, 1.0))
            .put("audio_over_status", reason)

    fun finish(reason: String) {
        val s = session ?: return
        session = null
        val now = SystemClock.elapsedRealtime()
        sampleEnvironment(s, now)
        val segment = s.clock.pause(now)
        val total = s.clock.total(now)
        if (!s.clock.hasStarted() || total <= 0 || !active(s)) return
        val events = mutableListOf<JSONObject>()
        if (segment > 0) events += event("audio_over", durationParams(s, segment, reason))
        val final = params(s).put("duration", total)
            .put("duration_pct", (total.toDouble() / s.duration.coerceAtLeast(1L)).coerceIn(0.0, 1.0))
            .put("audio_finish_status", reason)
            .put("foreground_dur", s.foregroundMs).put("background_dur", s.backgroundMs)
            .put("is_lyrics_move", 0).put("is_progress_bar_move", 0)
        events += event("audio_finish", final)
        events += event("player_metrics", params(s).put("type", "finish")
            .put("cost", total).put("duration", s.duration.coerceAtLeast(0L) / 1000.0)
            .put("extra_data", ""))
        telemetry(s, false, *events.toTypedArray())
    }
}
