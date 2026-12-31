package com.apple.android.music

import java.util.Locale

/** Requested tiers are not proof of the actual media quality. */
internal object AudioQualityPolicy {
    val labels = linkedMapOf(
        "64k" to "64 kbps AAC", "192k" to "192 kbps AAC", "128k" to "标准", "320k" to "较高", "exhigh" to "极高",
        "flac" to "无损", "flac24bit" to "Hi-Res", "master" to "母带",
        "atmos" to "全景声", "atmos_plus" to "全景声", "hd" to "高清臻音",
        "highest" to "最高"
    )
    val expected = listOf("128k", "320k", "exhigh", "flac", "flac24bit", "master", "atmos", "atmos_plus", "highest")
    fun normalize(value: String): String = when (val raw = value.trim().lowercase(Locale.ROOT)) {
        "hires", "hi-res", "24bit" -> "flac24bit"
        "lossless" -> "flac"
        "standard" -> "128k"
        "high" -> "320k"
        else -> raw
    }
    fun label(value: String): String = labels[normalize(value)] ?: value
    fun expectedId(value: String): String = normalize(value).takeIf { it in expected } ?: "128k"
    /** Exact requested tier first, then highest remaining candidate; spatial preference is separate. */
    fun attempts(value: String, spatial: Boolean = false): List<String> {
        val exact = normalize(value)
        if (exact !in expected) return emptyList()
        val ordered = listOf("master", "flac24bit", "flac", "exhigh", "320k", "128k")
        val normal = if (exact == "highest") ordered else listOf(exact)
        return if (spatial && exact == "highest") listOf("atmos_plus", "atmos") + normal else normal
    }
}
