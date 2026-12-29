package com.apple.android.music

/** Informational entitlement; never used to grant/construct a stream. */
internal object QishuiBenefitQuality {
    fun label(maxLevel: Int): String = when {
        maxLevel >= 5 -> "flac24bit"
        maxLevel == 4 -> "flac"
        maxLevel == 3 -> "exhigh"
        maxLevel == 2 -> "320k"
        maxLevel == 1 -> "128k"
        else -> ""
    }
    fun retain(fresh: String, previous: String, sameOwner: Boolean, sameMembership: Boolean): String =
        fresh.ifBlank { if (sameOwner && sameMembership) previous else "" }
}
