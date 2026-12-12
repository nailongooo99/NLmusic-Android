package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.AudioFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.nio.ByteOrder

/** Decode the first 12 seconds of an explicitly selected local audio document.
 * MediaCodec stays off the UI thread; never read an entire music file into memory. */
internal object RecognitionAudioFile {
    suspend fun decode(context: Context, uri: Uri, offsetMs: Long = 0L): RecordedAudio = withContext(Dispatchers.IO) {
        require(uri.scheme == "content" && offsetMs >= 0L)
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("所选文件不包含可解码音频")
            extractor.selectTrack(index)
            val format = extractor.getTrackFormat(index)
            val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
            extractor.seekTo(offsetMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val codec = MediaCodec.createDecoderByType(mime)
            decoder = codec
            codec.configure(format, null, null, 0)
            codec.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            require(rate in 8000..192000 && channels in 1..32)
            var samples = ShortArray(rate * 12)
            var count = 0
            var inputEnded = false
            var outputEnded = false
            val info = MediaCodec.BufferInfo()
            val deadline = android.os.SystemClock.elapsedRealtime() + 30_000L
            while (!outputEnded && count < samples.size) {
                coroutineContext.ensureActive()
                check(android.os.SystemClock.elapsedRealtime() < deadline) { "音频片段解码超时" }
                if (!inputEnded) {
                    val slot = codec.dequeueInputBuffer(10_000)
                    if (slot >= 0) {
                        val buffer = requireNotNull(codec.getInputBuffer(slot))
                        buffer.clear()
                        val n = extractor.readSampleData(buffer,0)
                        val timestamp = extractor.sampleTime
                        if (n < 0 || timestamp < 0 || timestamp > (offsetMs + 14000) * 1000) {
                            codec.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(slot,0,n,timestamp,0)
                            extractor.advance()
                        }
                    }
                }
                when (val slot = codec.dequeueOutputBuffer(info,10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val output = codec.outputFormat
                        val newRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        require(newRate in 8000..192000)
                        if (newRate != rate) {
                            check(count == 0) { "识曲片段采样率中途变化" }
                            rate = newRate; samples = ShortArray(rate * 12)
                        }
                        channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        require(channels in 1..32)
                        encoding = if(output.containsKey(MediaFormat.KEY_PCM_ENCODING)) output.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            else AudioFormat.ENCODING_PCM_16BIT
                        require(encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT)
                    }
                    else -> if (slot >= 0) {
                        try {
                            val data = codec.getOutputBuffer(slot)?.duplicate()?.order(ByteOrder.nativeOrder())
                            if (data != null && info.size > 0) {
                                data.position(info.offset); data.limit(info.offset+info.size)
                                val bytesPerSample = if(encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                                var frame = 0L
                                while(data.remaining() >= bytesPerSample*channels && count < samples.size) {
                                    var sum=0.0
                                    repeat(channels) {
                                        sum += if(bytesPerSample==4) data.float.toDouble()*32768.0 else data.short.toDouble()
                                    }
                                    if(info.presentationTimeUs + frame*1_000_000L/rate >= offsetMs*1000)
                                        samples[count++] = (sum/channels).toInt().coerceIn(-32768,32767).toShort()
                                    frame++
                                }
                            }
                            outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        } finally { codec.releaseOutputBuffer(slot,false) }
                    }
                }
            }
            check(count >= rate*3) { "音频片段至少需要3秒" }
            RecordedAudio(samples.copyOf(count),rate)
        } finally {
            decoder?.let { runCatching { it.stop() }; runCatching { it.release() } }
            extractor.release()
        }
    }
}
