package com.apple.android.music

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

data class RecordedAudio(val samples: ShortArray, val sampleRate: Int)

object MicRecorder {
    const val DEFAULT_SECONDS = 12
    const val TARGET_RATE = 8000

    /**
     * 录一段麦克风音频。优先用 VOICE_RECOGNITION（关闭系统降噪 / 自动增益），
     * 设备不支持时退回普通 MIC。进度回调大约每 100ms 一次。
     */
    suspend fun record(
        context: Context,
        seconds: Int = DEFAULT_SECONDS,
        onProgress: (progress: Float, level: Float) -> Unit,
    ): RecordedAudio = withContext(Dispatchers.IO) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            throw SecurityException("麦克风权限未授予")
        val sampleRate = 44100
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, channel, encoding)
        require(seconds in 3..12)
        check(minBuffer > 0) { "当前设备不支持录音格式" }
        val bufferSize = maxOf(minBuffer, sampleRate / 10 * 2)
        val recorder = createRecorder(context, sampleRate, channel, encoding, bufferSize)
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "麦克风初始化失败" }
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                throw SecurityException("麦克风权限已撤回")
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "麦克风被占用" }
            val total = sampleRate * seconds
            val samples = ShortArray(total)
            val buffer = ShortArray(maxOf(minBuffer / 2, 1024))
            var read = 0
            while (read < total) {
                coroutineContext.ensureActive()
                val count = recorder.read(buffer, 0, minOf(buffer.size, total - read))
                if (count <= 0) throw IllegalStateException("麦克风读取失败 ($count)")
                System.arraycopy(buffer, 0, samples, read, count)
                var sum = 0.0
                for (index in 0 until count) {
                    val value = buffer[index] / 32768.0
                    sum += value * value
                }
                val rms = sqrt(sum / count)
                read += count
                onProgress(read.toFloat() / total, (rms * 7.0).toFloat().coerceIn(0f, 1f))
            }
            RecordedAudio(samples.copyOf(read), sampleRate)
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    private fun createRecorder(context: Context, sampleRate: Int, channel: Int, encoding: Int, bufferSize: Int): AudioRecord {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            throw SecurityException("麦克风权限未授予")
        val preferred = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate, channel, encoding, bufferSize)
        } catch (denied: SecurityException) { throw denied }
        catch (_: IllegalArgumentException) { null }
        catch (_: IllegalStateException) { null }
        if (preferred != null && preferred.state == AudioRecord.STATE_INITIALIZED) return preferred
        preferred?.release()
        // 权限可能在初始化尝试之间被撤回，重新检查。
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            throw SecurityException("麦克风权限已撤回")
        return AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, channel, encoding, bufferSize)
    }
}
