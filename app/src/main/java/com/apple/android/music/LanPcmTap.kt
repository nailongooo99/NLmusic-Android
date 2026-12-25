package com.apple.android.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/** The last custom PCM stage, after the app's existing DSP. Never opens another media URL. */
@UnstableApi
internal class LanPcmTap(private val active: () -> Boolean) : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat = inputAudioFormat
    override fun onFlush(streamMetadata: StreamMetadata) {
        if (active()) LanPcmBridge.room?.resetAudio()
    }
    override fun queueInput(inputBuffer: ByteBuffer) {
        val format = inputAudioFormat
        val size = inputBuffer.remaining()
        if (size == 0) return
        val room = LanPcmBridge.room
        val output = replaceOutputBuffer(size)
        if (room != null && active() && format.encoding == C.ENCODING_PCM_16BIT &&
            room.capture(inputBuffer.duplicate(), format.sampleRate, format.channelCount)) {
            // Local output uses exactly the same timestamped frames as guests.
            repeat(size) { output.put(0.toByte()) }
            inputBuffer.position(inputBuffer.limit())
        } else output.put(inputBuffer)
        output.flip()
    }
}

internal object LanPcmBridge {
    @Volatile var room: LanRoomSocket? = null
}
