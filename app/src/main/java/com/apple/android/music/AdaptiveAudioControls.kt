package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.currencortex.music.data.settings.AdaptiveAudioSettings
import io.github.currencortex.music.data.settings.DynamicEqCurve
import io.github.currencortex.music.data.settings.MusicHapticMode
import io.github.currencortex.music.core.media.systemMusicVibrator
import kotlin.math.roundToInt
import java.util.Locale

@Composable
internal fun AdaptiveAudioControls() {
    val context=LocalContext.current.applicationContext
    LaunchedEffect(context) { AdaptiveAudioPreferences.init(context) }
    val s=AdaptiveAudioPreferences.state
    fun update(transform:(AdaptiveAudioSettings)->AdaptiveAudioSettings) = AdaptiveAudioPreferences.update(context,transform)
    fun preview(transform:(AdaptiveAudioSettings)->AdaptiveAudioSettings) = AdaptiveAudioPreferences.preview(transform)
    fun commit()=AdaptiveAudioPreferences.commit(context)
    val vibrator=remember(context) { runCatching { systemMusicVibrator(context) }.getOrNull() }
    val motor=remember(vibrator) { runCatching { vibrator?.hasVibrator()==true }.getOrDefault(false) }
    AppSwitchPreference(title={Text(androidx.compose.ui.res.stringResource(R.string.localized_3991af33ad34))},description="十段均衡器、动态 EQ 与虚拟低频共享 PCM 处理链",
        checked=s.enabled,onCheckedChange={value->update { it.copy(enabled=value) }},showTopSeparator=false)
    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_622297532c5a),detail="±6 dB")
    for((index,hz) in AdaptiveAudioSettings.FREQUENCIES.withIndex()) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(if(hz>=1000) "${hz/1000} kHz" else "$hz Hz")
            Text(String.format(Locale.ROOT,"%+.1f dB",s.gains[index]))
        }
        AppSlider(s.gains[index],{gain->preview { it.copy(gains=it.gains.toMutableList().also { bands->bands[index]=gain }) }},
            Modifier.fillMaxWidth(),-6f..6f,enabled=s.enabled,onValueChangeFinished=::commit,onValueChangeCancelled=::commit)
    }
    AppButton(modifier=Modifier.fillMaxWidth(),onClick={update { it.copy(gains=List(10){0f}) }}) { Text(androidx.compose.ui.res.stringResource(R.string.localized_4fb51ebaf71e)) }
    AppSwitchPreference(title={Text(androidx.compose.ui.res.stringResource(R.string.localized_76a5ee79d922))},checked=s.dynamicEq,onCheckedChange={v->update { it.copy(dynamicEq=v) }},isEnabled=s.enabled)
    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_9e96fa20c813),detail=s.curve.label)
    AdaptiveChoiceRows(DynamicEqCurve.entries.toList(),2,108) { curve,modifier->
        AppButton(modifier=modifier,enabled=s.enabled&&s.dynamicEq,onClick={update { it.copy(curve=curve) }}) {
            Text(curve.label+if(s.curve==curve)" ✓" else "")
        }
    }
    val strengths=listOf("弱","默认","中","强","超强")
    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_5b315ccf90ea),detail=strengths[s.strength])
    AppSlider(s.strength.toFloat(),{v->preview { it.copy(strength=v.roundToInt()) }},Modifier.fillMaxWidth(),0f..4f,
        enabled=s.enabled&&s.dynamicEq,onValueChangeFinished=::commit,onValueChangeCancelled=::commit)
    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_a0de029b3d98),detail=listOf("舒缓","标准","灵敏","快速","极快")[s.speed])
    AppSlider(s.speed.toFloat(),{v->preview { it.copy(speed=v.roundToInt()) }},Modifier.fillMaxWidth(),0f..4f,
        enabled=s.enabled&&s.dynamicEq,onValueChangeFinished=::commit,onValueChangeCancelled=::commit)
    AppSwitchPreference(title={Text(androidx.compose.ui.res.stringResource(R.string.localized_24fffe5fb995))},checked=s.virtualBass,onCheckedChange={v->update { it.copy(virtualBass=v) }},isEnabled=s.enabled)
    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_28252d0eac20),detail="${s.bassStrength}%")
    AppSlider(s.bassStrength.toFloat(),{v->preview { it.copy(bassStrength=v.roundToInt()) }},Modifier.fillMaxWidth(),0f..100f,
        enabled=s.enabled&&s.virtualBass,onValueChangeFinished=::commit,onValueChangeCancelled=::commit)
    AppSwitchPreference(title={Text(androidx.compose.ui.res.stringResource(R.string.localized_e86a30d64303))},description=if(motor)"根据实际播放 PCM 分析节拍与瞬态" else "当前设备不支持振动",
        checked=s.haptics&&motor,onCheckedChange={v->update { it.copy(haptics=v) }},isEnabled=s.enabled&&motor)
    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_0d6a46829042),detail=s.hapticMode.label)
    AdaptiveChoiceRows(MusicHapticMode.entries.toList(),2,108) { mode,modifier->
        AppButton(modifier=modifier,enabled=s.enabled&&s.haptics&&motor,onClick={update { it.copy(hapticMode=mode) }}) {
            Text(mode.label+if(s.hapticMode==mode)" ✓" else "")
        }
    }
    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_3fcf683ba9ee),detail="${s.hapticStrength}%")
    AppSlider(s.hapticStrength.toFloat(),{v->preview { it.copy(hapticStrength=v.roundToInt()) }},Modifier.fillMaxWidth(),0f..100f,
        enabled=s.enabled&&s.haptics&&motor,onValueChangeFinished=::commit,onValueChangeCancelled=::commit)
    InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_8a025e2077db))
}
