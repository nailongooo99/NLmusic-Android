package com.apple.android.music

import android.content.Context
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.github.mytv.music.playback.RhythmAnalyzer
import java.nio.ByteBuffer

/** Media3 PCM observation only. Keep normal device audio capabilities and output parameters. */
@UnstableApi
internal class LyricRhythmRenderers(context: Context, private val analyzer: RhythmAnalyzer,
                                    private val source: Int, private val platform: Platform, private val songId: String,
                                    private val haptics: io.github.currencortex.music.core.media.MusicHapticTimeline) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
                                enableAudioOutputPlaybackParams: Boolean): AudioSink {
        val supportsEffects = platform in setOf(Platform.NETEASE, Platform.KUGOU) && VendorAudioEffects.supported()
        val adaptive = io.github.currencortex.music.core.media.AdaptiveAudioProcessor(AdaptiveAudioPreferences::effective, haptics)
        val processors = if (supportsEffects) arrayOf<androidx.media3.common.audio.AudioProcessor>(
            io.github.currencortex.music.core.media.NeteaseOriginalAudioProcessor(
                { VendorAudioEffects.netease(platform, songId) }, { preset, message -> VendorAudioEffects.failed(preset,message) },
                { VendorAudioEffects.processing(it) }),
            io.github.currencortex.music.core.media.KugouOriginalAudioProcessor(
                { VendorAudioEffects.kugou(platform) }, { preset, message -> VendorAudioEffects.failed(preset,message) },
                { VendorAudioEffects.processing(it) }),
            adaptive, TeeAudioProcessor(analyzer.sink(source)))
        else arrayOf<androidx.media3.common.audio.AudioProcessor>(adaptive, TeeAudioProcessor(analyzer.sink(source)))
        val sink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioProcessors(processors + LanPcmTap { analyzer.isActiveSource(source) })
            .build()
        return LyricRhythmSink(sink, analyzer, source)
    }
}

@UnstableApi
private class LyricRhythmSink(sink: AudioSink, private val analyzer: RhythmAnalyzer,
                              private val source: Int) : ForwardingAudioSink(sink) {
    private val clock = analyzer.clock
    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (analyzer.isActiveSource(source)) analyzer.onSinkInput(presentationTimeUs, source)
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val value = super.getCurrentPositionUs(sourceEnded)
        if (analyzer.isActiveSource(source)) clock.onPosition(value, System.nanoTime())
        return value
    }
    override fun play() {
        super.play()
        if (analyzer.isActiveSource(source)) clock.setRunning(true, System.nanoTime())
    }
    override fun pause() {
        super.pause()
        if (analyzer.isActiveSource(source)) clock.setRunning(false, System.nanoTime())
    }
    override fun flush() {
        super.flush()
        if (analyzer.isActiveSource(source)) clock.clear()
    }
    override fun reset() {
        super.reset()
        if (analyzer.isActiveSource(source)) clock.clear()
    }
    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        super.setPlaybackParameters(playbackParameters)
        if (analyzer.isActiveSource(source)) clock.setSpeed(playbackParameters.speed, System.nanoTime())
    }
    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        if (analyzer.isActiveSource(source)) analyzer.onOutputStreamOffset(outputStreamOffsetUs, source)
    }
}
