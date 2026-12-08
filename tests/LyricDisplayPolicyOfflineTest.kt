package com.apple.android.music

fun main() {
    var checks = 0
    fun verify(description: String, condition: Boolean) {
        check(condition) { description }; checks++; println("PASS $description")
    }
    val policy = LyricDisplayPolicy
    val m60 = LyricDisplayPolicy.Mode(1, 1080, 2400, 60f)
    val m90 = m60.copy(id = 2, hz = 90f)
    val m120 = m60.copy(id = 3, hz = 120f)
    val m144 = m60.copy(id = 4, hz = 144f)
    val wrongResolution = m60.copy(id = 5, width = 1440, hz = 165f)
    val modes = listOf(m60, m90, m120, m144, wrongResolution, m60.copy(id = 6, hz = Float.NaN))
    verify("default leaves mode selection to system", policy.preferredMode(m60, modes, 0) == null)
    verify("manual 90Hz selects advertised mode", policy.preferredMode(m60, modes, 90) == m90)
    verify("manual 60Hz selects advertised mode", policy.preferredMode(m120, modes, 60) == m60)
    verify("manual mode on an unsupported display selects nearest", policy.preferredMode(m60, modes, 100) == m90)
    verify("invalid saved rate follows system", policy.preferredMode(m60, modes, -10) == null)
    verify("same resolution menu excludes invalid and other-resolution modes", policy.supportedRates(m60, modes) == listOf(60, 90, 120, 144))
    verify("60Hz-only screen has 60Hz choice without explicit vote", policy.preferredMode(m60, emptyList(), 0) == null && policy.supportedRates(m60, emptyList()) == listOf(60))
    verify("matching rates prefer current display mode", policy.preferredMode(m90, listOf(m90.copy(id = 10), m90), 90) == m90)
    verify("invalid display modes produce no vote", policy.preferredMode(m60.copy(hz = Float.NaN), emptyList(), 0) == null)
    verify("advertised fractional rates are rounded only in labels", policy.preferredMode(m60, listOf(m60.copy(id = 8, hz = 119.88f)), 120)?.hz == 119.88f)
    verify("stable following keeps word motion", !policy.pauseLyricMotion(false, false, false))
    verify("drag pauses word motion immediately", policy.pauseLyricMotion(true, false, false))
    verify("playback-driven scroll keeps word motion", !policy.pauseLyricMotion(false, true, false))
    verify("user fling pauses word motion", policy.pauseLyricMotion(false, true, true))
    verify("stopped manual browsing restores word motion", !policy.pauseLyricMotion(false, false, true))
    verify("return to current lyric keeps word motion during the animation", !policy.pauseLyricMotion(false, true, false))
    val black = policy.BLACK; val white = policy.WHITE
    verify("white background chooses black", policy.contrastColor(IntArray(192) { white }) == black)
    verify("black background chooses white", policy.contrastColor(IntArray(192) { black }) == white)
    verify("light gray background chooses black", policy.contrastColor(IntArray(192) { 0xffdddddd.toInt() }) == black)
    verify("dark gray background chooses white", policy.contrastColor(IntArray(192) { 0xff333333.toInt() }) == white)
    verify("majority background ignores minority dark text", policy.contrastColor(IntArray(192) { if (it < 25) black else white }) == black)
    verify("mostly transparent background falls back", policy.contrastColor(IntArray(192) { if (it < 10) white else 0 }) == null)
    verify("empty sample falls back", policy.contrastColor(intArrayOf()) == null)
    verify("near crossover keeps previous black", policy.contrastColor(intArrayOf(0xff747474.toInt()), black) == black)
    verify("near crossover keeps previous white", policy.contrastColor(intArrayOf(0xff777777.toInt()), white) == white)
    verify("large background changes override hysteresis", policy.contrastColor(intArrayOf(white), white) == black && policy.contrastColor(intArrayOf(black), black) == white)
    verify("external apps fallback by system appearance", policy.fallbackColor(false) == black && policy.fallbackColor(true) == white)
    verify("explicit black/white survive settings reload", policy.normalizeColor("#000000") == "#000000" && policy.normalizeColor("#FFFFFF") == "#FFFFFF")
    verify("arbitrary RGB colors survive settings reload", policy.normalizeColor("#1a9BcF") == "#1A9BCF")
    verify("malformed and alpha-containing colors do not override auto", policy.normalizeColor("#12AB") == "auto" && policy.normalizeColor("#FF112233") == "auto")
    verify("legacy and malformed color settings fall back to auto", policy.normalizeColor("") == "auto" && policy.normalizeColor("invalid") == "auto")
    println("$checks lyric display policy assertions passed")
}
