package com.apple.android.music

/** Tier labels are provider grant hints; actual decoded format still comes from the audio probe. */
internal object QishuiDirectQuality {
    data class Candidate(val url: String, val tier: String, val bitrate: Long)
    fun tier(label: String, format: String, bitrate: Long): String = when (label.lowercase(java.util.Locale.ROOT)) {
        "hires", "hi_res", "hi-res", "original" -> "flac24bit"
        "spatial", "immersive" -> "atmos"
        "lossless", "flac" -> "flac"
        "high", "higher", "higherer", "highest", "excellent" -> "exhigh"
        "standard", "medium", "regular", "good" -> "128k"
        else -> when {
            format in setOf("flac", "alac", "wav", "ape") -> "flac"
            bitrate >= 256000 -> "320k"
            else -> "128k"
        }
    }
    fun requested(value: String) = when (AudioQualityPolicy.normalize(value)) {
        "highest", "master" -> "flac24bit"
        "atmos_plus", "atmos" -> "atmos"
        else -> AudioQualityPolicy.expectedId(value)
    }
    private val levels = listOf("128k", "320k", "exhigh", "flac", "atmos", "flac24bit")
    fun select(candidates: List<Candidate>, quality: String): Candidate? {
        val target = levels.indexOf(requested(quality))
        return candidates.filter {
            val rank = levels.indexOf(it.tier)
            rank in 0..target && (it.tier != "atmos" || requested(quality) == "atmos")
        }.maxWithOrNull(compareBy<Candidate> { levels.indexOf(it.tier) }.thenBy { it.bitrate })
    }
}
