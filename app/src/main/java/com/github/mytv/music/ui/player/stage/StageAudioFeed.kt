package com.github.mytv.music.ui.player.stage

import com.github.mytv.music.playback.PlaybackClock
import com.github.mytv.music.playback.RhythmAnalyzer
import com.github.mytv.music.playback.RhythmTimeline
import kotlin.math.exp

internal class StageAudioFeed(private val analyzer: RhythmAnalyzer, private val audio: StageAudio) {
    private val cursor = RhythmTimeline.Cursor()
    private var lastKickCount = NO_KICK
    private var targetPower = 0f
    private var targetBass = 0f
    private var targetMid = 0f
    private var targetTreble = 0f
    private var quietS = 0f

    fun clear() {
        audio.power = 0f
        audio.bass = 0f
        audio.mid = 0f
        audio.treble = 0f
        audio.kick = 0f
        audio.bands.fill(0f)
        audio.live = false
    }

    fun advance(frameNanos: Long, dt: Float) {
        val audible = analyzer.clock.audibleUs(frameNanos)
        var latest: com.github.mytv.music.playback.RhythmFrame? = null
        if (audible != PlaybackClock.UNSET) {
            analyzer.timeline.drain(cursor, audible) { frame ->
                if (lastKickCount != NO_KICK && frame.kickCount > lastKickCount) {
                    audio.kickCount += frame.kickCount - lastKickCount
                    audio.kick = 1f
                }
                lastKickCount = frame.kickCount
                latest = frame
            }
            val grid = analyzer.beats.gridAt(audible / 1e6)
            audio.bpm = if (grid.confidence >= 0.5f && grid.periodS > 0.0) grid.bpm.toFloat() else 0f
        }
        latest?.let { frame ->
            targetPower = frame.loudness
            targetBass = frame.bass
            targetMid = frame.mid
            targetTreble = frame.treble
            if (frame.bands.size == audio.bands.size) frame.bands.copyInto(audio.bands)
            audio.peakHz = frame.peakHz
            quietS = 0f
        } ?: run { quietS += dt }
        // 半秒没有新帧（暂停、缓冲、没声音）：电平落回 0
        if (quietS > 0.5f) {
            targetPower = 0f
            targetBass = 0f
            targetMid = 0f
            targetTreble = 0f
            for (i in audio.bands.indices) audio.bands[i] *= 0.85f
        }
        audio.live = quietS <= 0.5f && audible != PlaybackClock.UNSET
        audio.power = smooth(audio.power, targetPower, dt, 0.06f, 0.25f)
        audio.bass = smooth(audio.bass, targetBass, dt, 0.05f, 0.2f)
        audio.mid = smooth(audio.mid, targetMid, dt, 0.05f, 0.2f)
        audio.treble = smooth(audio.treble, targetTreble, dt, 0.05f, 0.2f)
        audio.kick = (audio.kick * exp(-dt / KICK_DECAY_S)).let { if (it < 0.01f) 0f else it }
    }

    private fun smooth(current: Float, target: Float, dt: Float, up: Float, down: Float): Float {
        val tau = if (target > current) up else down
        return current + (target - current) * (1f - exp(-dt / tau))
    }

    private companion object {
        const val NO_KICK = -1
        const val KICK_DECAY_S = 0.12f
    }
}

