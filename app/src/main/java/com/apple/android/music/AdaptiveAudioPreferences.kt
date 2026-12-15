package com.apple.android.music

import android.content.Context
import io.github.currencortex.music.data.settings.AdaptiveAudioSettings
import io.github.currencortex.music.data.settings.DynamicEqCurve
import io.github.currencortex.music.data.settings.MusicHapticMode
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

internal object AdaptiveAudioPreferences {
    private var initialized = false
    @Volatile private var current = AdaptiveAudioSettings()
    var state by mutableStateOf(AdaptiveAudioSettings())
        private set
    private fun prefs(context: Context) = context.getSharedPreferences("nlmusic_adaptive_audio", Context.MODE_PRIVATE)
    @Synchronized fun init(context: Context) {
        if (initialized) return
        val p = prefs(context)
        current = runCatching { AdaptiveAudioSettings(
            enabled=p.getBoolean("enabled",false), gains=AdaptiveAudioSettings.FREQUENCIES.map { p.getFloat("band.$it",0f) },
            dynamicEq=p.getBoolean("dynamic",true),
            curve=DynamicEqCurve.entries.firstOrNull { it.name==p.getString("curve","") } ?: DynamicEqCurve.V_SHAPE,
            strength=p.getInt("strength",1),speed=p.getInt("speed",1),
            virtualBass=p.getBoolean("bass",false),bassStrength=p.getInt("bassStrength",50),
            haptics=p.getBoolean("haptics",false),hapticStrength=p.getInt("hapticStrength",50),
            hapticMode=MusicHapticMode.entries.firstOrNull { it.name==p.getString("hapticMode","") } ?: MusicHapticMode.BEAT
        ).normalized() }.getOrDefault(AdaptiveAudioSettings())
        state=current;initialized=true
    }
    fun effective(): AdaptiveAudioSettings = current
    fun preview(transform:(AdaptiveAudioSettings)->AdaptiveAudioSettings) {
        current=transform(current).normalized();state=current
    }
    fun commit(context:Context) {
        val s=current
        val edit=prefs(context).edit().putBoolean("enabled",s.enabled).putBoolean("dynamic",s.dynamicEq)
            .putString("curve",s.curve.name).putInt("strength",s.strength).putInt("speed",s.speed)
            .putBoolean("bass",s.virtualBass).putInt("bassStrength",s.bassStrength)
            .putBoolean("haptics",s.haptics).putInt("hapticStrength",s.hapticStrength).putString("hapticMode",s.hapticMode.name)
        AdaptiveAudioSettings.FREQUENCIES.forEachIndexed { i,hz->edit.putFloat("band.$hz",s.gains[i]) }
        edit.apply()
    }
    fun update(context:Context,transform:(AdaptiveAudioSettings)->AdaptiveAudioSettings) { preview(transform);commit(context) }
}
