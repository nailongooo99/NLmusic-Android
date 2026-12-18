package com.apple.android.music

import android.annotation.SuppressLint
import android.media.audiofx.Visualizer
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlin.math.ceil

/** CurrentMusicX public Visualizer(0) capture, with bounded 8 kHz PCM output. */
internal object SystemMixRecognition {
    @SuppressLint("MissingPermission")
    suspend fun record(progress: (Float, Float) -> Unit): RecordedAudio = withContext(Dispatchers.IO) {
        val source = Visualizer(0)
        var enabledByUs = false
        var samples: SystemMixPcmAccumulator? = null
        try {
            val size = if (source.enabled) source.captureSize else {
                val range = Visualizer.getCaptureSizeRange()
                Integer.highestOneBit(minOf(1024, range[1])).also {
                    check(it >= range[0] && source.setCaptureSize(it) == Visualizer.SUCCESS)
                    check(source.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED) == Visualizer.SUCCESS)
                }
            }
            val rate = source.samplingRate / 1000
            check(rate in 8000..384000 && size > 0)
            val accumulator = SystemMixPcmAccumulator(rate)
            samples = accumulator
            if (!source.enabled) {
                enabledByUs = source.setEnabled(true) == Visualizer.SUCCESS
                check(enabledByUs)
            }
            val frame = ByteArray(size)
            val deadline = SystemClock.elapsedRealtime() + 17_000
            val poll = ceil(size * 1000.0 / rate / 6).toLong().coerceIn(1, 20)
            while (!accumulator.getFull() && SystemClock.elapsedRealtime() < deadline) {
                currentCoroutineContext().ensureActive()
                check(source.getWaveForm(frame) == Visualizer.SUCCESS)
                if (accumulator.appendSnapshot(frame) > 0)
                    progress(accumulator.getSize() / 96_000f, accumulator.getLastLevel())
                delay(poll)
            }
            check(accumulator.getHasSignal() && accumulator.getSize() >= 24_000) { "系统混音无有效信号，请切换录制授权模式" }
            RecordedAudio(accumulator.copyPcm(), 8000)
        } finally {
            if (enabledByUs) runCatching { source.setEnabled(false) }
            runCatching { source.release() }
            samples?.clear()
        }
    }
}
