package com.apple.android.music

/** CurrentMusicX level names, translated at the boundary; unknown server values stay unknown. */
internal object CurrentQqQuality {
    fun requested(quality: String): String? = when (AudioQualityPolicy.normalize(quality)) {
        "128k" -> "standard"
        "320k" -> "higher"
        "exhigh" -> "exhigh"
        "flac" -> "lossless"
        "flac24bit" -> "hires"
        "master" -> "qq_master"
        "hd" -> "qq_studio"
        "atmos" -> "dolby"
        "atmos_plus" -> "qq_surround"
        "highest" -> "auto"
        else -> null
    }
    fun actual(level: String): String? = when (level.lowercase(java.util.Locale.ROOT)) {
        "standard" -> "128k"
        "higher" -> "320k"
        "exhigh" -> "exhigh"
        "lossless" -> "flac"
        "hires" -> "flac24bit"
        "qq_master" -> "master"
        "qq_studio" -> "hd"
        "dolby" -> "atmos"
        "qq_surround", "qq_dts_x" -> "atmos_plus"
        else -> null
    }
}
