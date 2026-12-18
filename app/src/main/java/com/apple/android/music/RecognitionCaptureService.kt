package com.apple.android.music

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.sqrt

/** User-initiated capture only. Projection tokens are consumed once and never persisted. */
class RecognitionCaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null
    private var projection: MediaProjection? = null
    private var overlay: LinearLayout? = null
    private var overlayText: TextView? = null
    private var overlayStart: CompletableDeferred<Unit>? = null
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (projection != null) {
                projection = null
                state.value = RecognitionUi("error", message = "系统录制授权已结束")
                task?.cancel()
                stopSelf()
            }
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { stopSelf(); return START_NOT_STICKY }
        if (intent == null) return START_NOT_STICKY
        if (task?.isActive == true) {
            if (overlay != null) {
                state.value = RecognitionUi("error", message = "桌面识曲窗口仍在使用，请先关闭悬浮窗")
            }
            return START_NOT_STICKY
        }
        val desktop = intent.getBooleanExtra("desktop", false)
        val consent = intent.getParcelableExtra("consent", Intent::class.java)
        try {
            check(checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            if (desktop) check(Settings.canDrawOverlays(this)) { "请先开启悬浮窗权限" }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("recognition_capture", "听歌识曲", NotificationManager.IMPORTANCE_LOW))
            val stop = PendingIntent.getService(this, 812, Intent(this, javaClass).setAction("stop"),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = Notification.Builder(this, "recognition_capture")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("NLmusic 听歌识曲")
                .setContentText("正在采集音频，点击停止可结束").setOngoing(true)
                .addAction(Notification.Action.Builder(null, "停止", stop).build()).build()
            startForeground(812, notification, if (consent != null) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            if (consent != null) {
                projection = requireNotNull(getSystemService(MediaProjectionManager::class.java)
                    .getMediaProjection(Activity.RESULT_OK, consent))
                projection?.registerCallback(callback, Handler(Looper.getMainLooper()))
            }
            if (desktop) {
                overlayStart = CompletableDeferred()
                createOverlay()
            }
            state.value = RecognitionUi(if (desktop) "waiting" else "listening")
            task = scope.launch {
                try {
                    if (desktop) {
                        withTimeout(60_000L) { requireNotNull(overlayStart).await() }
                        overlayText?.text = "NLmusic · 正在识曲…"
                    }
                    val update: (Float, Float) -> Unit = { progress, level ->
                        state.value = RecognitionUi("listening", progress, level)
                    }
                    val recorded = projection?.let { recordProjection(it, update) } ?: SystemMixRecognition.record(update)
                    releaseProjection()
                    state.value = RecognitionUi("matching")
                    val result = try { SongRecognition.match(applicationContext, recorded) } finally { recorded.samples.fill(0) }
                    state.value = RecognitionUi(if (result.songs.isEmpty()) "error" else "done",
                        message = if (result.songs.isEmpty()) "未找到匹配歌曲" else "识曲完成", songs = result.songs)
                    overlayText?.text = result.songs.take(3).joinToString("\n") { "${it.title} · ${it.artist}" }.ifBlank { state.value.message }
                } catch (timeout: TimeoutCancellationException) {
                    state.value = RecognitionUi("error", message = "悬浮窗等待超时，请重新开启")
                    overlayText?.text = state.value.message
                } catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) {
                    state.value = RecognitionUi("error", message = failure.message ?: "采集失败，请切换录制授权方式")
                    overlayText?.text = state.value.message
                } finally {
                    releaseProjection()
                    if (!desktop) stopSelf()
                    else {
                        // Keep only the result overlay for a bounded period; no capture remains active.
                        delay(30_000)
                        stopSelf()
                    }
                }
            }
        } catch (failure: Exception) {
            state.value = RecognitionUi("error", message = failure.message ?: "无法启动识曲服务")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun recordProjection(active: MediaProjection, progress: (Float, Float) -> Unit): RecordedAudio =
        withContext(Dispatchers.IO) {
            val rate = 44100
            val format = AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
            val config = AudioPlaybackCaptureConfiguration.Builder(active)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(min > 0)
            val recorder = AudioRecord.Builder().setAudioFormat(format).setBufferSizeInBytes(maxOf(min, rate / 5 * 2))
                .setAudioPlaybackCaptureConfig(config).build()
            try {
                check(recorder.state == AudioRecord.STATE_INITIALIZED)
                recorder.startRecording()
                val samples = ShortArray(rate * 12)
                var count = 0
                val deadline = SystemClock.elapsedRealtime() + 17_000
                var peak = 0
                while (count < samples.size && SystemClock.elapsedRealtime() < deadline) {
                    currentCoroutineContext().ensureActive()
                    val n = recorder.read(samples, count, minOf(4096, samples.size - count), AudioRecord.READ_NON_BLOCKING)
                    check(n >= 0) { "系统音频读取失败" }
                    if (n == 0) { delay(10); continue }
                    for (i in count until count + n) peak = maxOf(peak, kotlin.math.abs(samples[i].toInt()))
                    count += n
                    progress(count.toFloat() / samples.size, peak / 32768f)
                }
                check(count >= rate * 3 && peak > 0) { "未采集到可识别音频，来源应用可能禁止录制" }
                RecordedAudio(samples.copyOf(count), rate)
            } finally { runCatching { recorder.stop() }; recorder.release() }
        }

    private fun createOverlay() {
        val window = getSystemService(WindowManager::class.java)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
            background = GradientDrawable().apply { cornerRadius = 32f; setColor(0xee20242b.toInt()) }
        }
        val label = TextView(this).apply { text = "NLmusic · 桌面识曲"; setTextColor(Color.WHITE); textSize = 15f }
        overlayText = label
        panel.addView(label)
        panel.addView(Button(this).apply {
            text = "开始识曲"
            setOnClickListener { overlayStart?.complete(Unit); isEnabled = false; text = "识曲中" }
        })
        panel.addView(Button(this).apply { text = "关闭"; setOnClickListener { stopSelf() } })
        window.addView(panel, WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.END; y = 120
        })
        overlay = panel
    }

    private fun releaseProjection() {
        val active = projection ?: return
        projection = null
        runCatching { active.unregisterCallback(callback); active.stop() }
    }
    override fun onDestroy() {
        scope.cancel()
        releaseProjection()
        overlay?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        overlay = null
        if (state.value.phase in setOf("waiting", "listening", "matching")) state.value = RecognitionUi()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    companion object {
        internal val state = MutableStateFlow(RecognitionUi())
        internal fun start(context: Context, consent: Intent? = null, desktop: Boolean = false) {
            state.value = RecognitionUi("listening")
            val request = Intent(context, RecognitionCaptureService::class.java).putExtra("desktop", desktop)
            if (consent != null) request.putExtra("consent", consent)
            try { androidx.core.content.ContextCompat.startForegroundService(context, request) }
            catch (failure: Exception) { state.value = RecognitionUi("error", message = failure.message ?: "系统禁止启动录制服务") }
        }
    }
}
