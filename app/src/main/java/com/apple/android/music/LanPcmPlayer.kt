package com.apple.android.music

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun lanNow(): Double = SystemClock.elapsedRealtimeNanos() / 1_000_000.0

/** Common host/Android guest playout. Only the worker owns AudioTrack. */
internal class LanPcmPlayer(private val offset: () -> Double) : AutoCloseable {
    private val frames = ArrayBlockingQueue<LanSyncProtocol.Frame>(128)
    @Volatile private var closed = false
    @Volatile private var minEpoch = -1
    @Volatile private var serial = 0L
    @Volatile var driftMs = -1L; private set
    @Volatile var dropped = 0L; private set
    private val thread = Thread(::run, "NLmusic-LAN-PCM").apply { isDaemon = true; start() }

    @Synchronized fun offer(frame: LanSyncProtocol.Frame) {
        if (closed || frame.epoch < minEpoch) return
        if (frame.epoch > minEpoch) reset(frame.epoch)
        if (!frames.offer(frame)) { dropped++; frames.clear(); serial++; frames.offer(frame) }
    }

    @Synchronized fun reset(epoch: Int = minEpoch) {
        if (epoch < minEpoch) return
        minEpoch = epoch; frames.clear(); serial++
    }

    private fun run() {
        var track: AudioTrack? = null
        var epoch = -1
        var seq = -1
        var rate = 0
        var channels = 0
        var seen = -1L
        var firstLocal = 0.0
        var written = 0L
        var previousEnd = 0.0
        fun release() {
            track?.let { runCatching { it.pause(); it.flush() }; runCatching { it.release() } }
            track = null; written = 0; seq = -1; driftMs = -1
        }
        try {
            while (!closed) {
                if (serial != seen) { release(); seen = serial }
                val f = frames.poll(20, TimeUnit.MILLISECONDS) ?: continue
                if (f.epoch < minEpoch || serial != seen) continue
                val target = f.hostTime - offset()
                if (target < lanNow() - 40) { dropped++; release(); continue }
                if (target > lanNow() + 2500) { dropped++; continue }
                if (track == null || epoch != f.epoch || rate != f.rate || channels != f.channels ||
                    f.sequence != seq + 1 || abs(target - previousEnd) > 45) {
                    release()
                    rate = f.rate; channels = f.channels; epoch = f.epoch
                    val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                    val min = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
                    if (min <= 0) { dropped++; continue }
                    try {
                        track = AudioTrack.Builder()
                            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                            .setBufferSizeInBytes(maxOf(min, rate * channels * 2 / 10))
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
                        if (track?.state != AudioTrack.STATE_INITIALIZED) { release(); dropped++; continue }
                        track?.setStartThresholdInFrames((f.pcm.size / (channels * 2)).coerceAtLeast(1))
                    } catch (_: Exception) { release(); dropped++; continue }
                    firstLocal = target
                }
                val output = track ?: continue
                // Short queue: keep about 30 ms in the hardware buffer, with
                // interruptible waits so pause/reset is not held by a blocking write.
                while (!closed && serial == seen && target - lanNow() > 25) Thread.sleep(4)
                if (closed || serial != seen) continue
                var pos = 0
                while (pos < f.pcm.size && !closed && serial == seen) {
                    val n = output.write(f.pcm, pos, f.pcm.size - pos, AudioTrack.WRITE_NON_BLOCKING)
                    if (n < 0 || lanNow() > target + 100) { release(); dropped++; break }
                    if (n == 0) Thread.sleep(2) else pos += n
                }
                if (track == null || closed || serial != seen) continue
                if (output.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    while (!closed && serial == seen && target > lanNow() + 2) Thread.sleep(1)
                    if (closed || serial != seen) continue
                    output.play()
                }
                val stamp = AudioTimestamp()
                if (output.getTimestamp(stamp)) {
                    // AudioTimestamp.nanoTime belongs to CLOCK_MONOTONIC, convert
                    // to the elapsed-realtime domain (which includes suspend).
                    val playedAt = lanNow() + (stamp.nanoTime - System.nanoTime()) / 1e6
                    val expected = firstLocal + stamp.framePosition * 1000.0 / rate
                    val error = playedAt - expected
                    driftMs = abs(error).roundToInt().toLong()
                    if (abs(error) > 120) { release(); dropped++; continue }
                    val corrected = (rate * (1 + (error / 5000).coerceIn(-.005, .005))).roundToInt()
                    if (abs(output.playbackRate - corrected) >= 4) runCatching { output.setPlaybackRate(corrected) }
                }
                written += f.pcm.size / (channels * 2)
                seq = f.sequence; previousEnd = target + f.durationMs()
            }
        } catch (_: InterruptedException) {
        } catch (_: Exception) {
            dropped++
        } finally { release(); frames.clear() }
    }

    override fun close() { closed = true; frames.clear(); thread.interrupt() }
}
