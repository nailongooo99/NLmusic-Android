package io.github.currencortex.music.data.settings


enum class DynamicEqCurve(val label: String, val tilt: List<Float>) {
    WARM("温暖", listOf(2f, 2f, 1.5f, 1f, .5f, 0f, -.5f, -1f, -1.5f, -2f)),
    V_SHAPE("低高增强", listOf(2f, 2f, 1f, 0f, -1f, -1f, 0f, 1f, 2f, 2f)),
    VOCAL("人声", listOf(-1f, -1f, 0f, .5f, 1f, 2f, 2f, 1f, 0f, -1f)),
    BRIGHT("明亮", listOf(-2f, -1.5f, -1f, -.5f, 0f, .5f, 1f, 1.5f, 2f, 2f))
}
enum class MusicHapticMode(val label: String, val summary: String) {
    BEAT("节拍律动", "自动分析 BPM，鼓点重拍清晰"),
    BASS("低频重击", "强化鼓点与重低音冲击感"),
    FULL("全频共振", "动态响应全频能量与瞬态"),
}

data class AdaptiveAudioSettings(
    val enabled: Boolean = false,
    val gains: List<Float> = List(10) { 0f },
    val dynamicEq: Boolean = true,
    val curve: DynamicEqCurve = DynamicEqCurve.V_SHAPE,
    val strength: Int = 1,
    val speed: Int = 1,
    val virtualBass: Boolean = false,
    val bassStrength: Int = 50,
    val haptics: Boolean = false,
    val hapticStrength: Int = 50,
    val hapticMode: MusicHapticMode = MusicHapticMode.BEAT,
) {
    fun normalized() = copy(gains = FREQUENCIES.indices.map { gains.getOrElse(it) { 0f }.let { v ->
        if (v.isFinite()) v.coerceIn(-6f, 6f) else 0f
    } }, strength = strength.coerceIn(0, 4), speed = speed.coerceIn(0, 4),
        bassStrength = bassStrength.coerceIn(0, 100), hapticStrength = hapticStrength.coerceIn(0, 100))
    companion object {
        val FREQUENCIES = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
        val SPEEDS = listOf(.5f, 1f, 1.5f, 2f, 3f)
    }
}

