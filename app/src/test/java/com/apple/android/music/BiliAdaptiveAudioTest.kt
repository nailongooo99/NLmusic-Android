package com.apple.android.music

import io.github.currencortex.music.core.media.AdaptiveAudioDsp
import io.github.currencortex.music.core.media.AdaptiveVirtualBass
import io.github.currencortex.music.data.settings.AdaptiveAudioSettings
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class BiliAdaptiveAudioTest {
    @Test fun tenBandNormalization() {
        val settings = AdaptiveAudioSettings(gains=listOf(Float.NaN,99f,-99f),
            strength=99,speed=-1,bassStrength=120,hapticStrength=-20).normalized()
        assertEquals(listOf(31,62,125,250,500,1000,2000,4000,8000,16000),AdaptiveAudioSettings.FREQUENCIES)
        assertEquals(listOf(0f,6f,-6f,0f,0f,0f,0f,0f,0f,0f),settings.gains)
        assertEquals(4,settings.strength)
        assertEquals(0,settings.speed)
        assertEquals(100,settings.bassStrength)
        assertEquals(0,settings.hapticStrength)
    }

    @Test fun referenceDspKeepsDisabledSignalAndBoundsEnabledOutput() {
        for (rate in listOf(44100,48000,96000)) {
            val dsp=AdaptiveAudioDsp(rate,2)
            val frame=doubleArrayOf(.1,-.1)
            dsp.process(frame,AdaptiveAudioSettings())
            assertEquals(.1,frame[0],1e-6)
            assertEquals(-.1,frame[1],1e-6)
            val enabled=AdaptiveAudioSettings(enabled=true,gains=List(10){6f},virtualBass=true,bassStrength=100)
            for(i in 0 until rate/4) {
                val v=.8*sin(i*2*PI*80/rate)
                frame[0]=v;frame[1]=-v
                dsp.process(frame,enabled)
                assertTrue(frame.all { it.isFinite() && it in -1.000001..1.000001 })
            }
        }
    }

    @Test fun virtualBassZeroStrengthIsDry() {
        val dsp=AdaptiveVirtualBass(48000,2)
        val frame=doubleArrayOf(.23,-.17)
        dsp.process(frame,true,0)
        assertEquals(.23,frame[0],1e-9)
        assertEquals(-.17,frame[1],1e-9)
    }

    @Test fun bilibiliRefererIsHostScoped() {
        assertEquals("https://www.bilibili.com/", MediaResponsePolicy.referer(Platform.BILIBILI,"upos-sz-mirror.bilivideo.com"))
        assertNull(MediaResponsePolicy.referer(Platform.BILIBILI,"bilivideo.com.evil.example"))
        assertNull(MediaResponsePolicy.referer(Platform.NETEASE,"upos-sz-mirror.bilivideo.com"))
    }
}
