package com.apple.android.music

/** Only known platform preview lengths of a longer recording are retried.
 * Unknown metadata and genuine short songs are never interrupted. */
internal object PreviewDurationPolicy {
    const val MAX_OTHER_PLATFORMS = 3
    fun shouldBlock(allow: Boolean, explicit: Boolean, actualMs: Long, catalogMs: Long): Boolean =
        !allow && (explicit || isPreview(actualMs, catalogMs))

    // Actual media duration, never the CDN byte count or the advertised catalogue duration.
    // A genuine six-second recording is not an incorrectly truncated long song.
    fun isSixSecond(actualMs: Long, catalogMs: Long): Boolean =
        actualMs in 5_500L..6_500L && catalogMs > 10_000L

    fun isTwentyFourSecond(actualMs: Long, catalogMs: Long): Boolean =
        actualMs in 23_000L..25_000L && catalogMs > 30_000L

    fun isPreview(actualMs: Long, catalogMs: Long): Boolean =
        isSixSecond(actualMs, catalogMs) || isTwentyFourSecond(actualMs, catalogMs) ||
        (actualMs in 29_000L..30_999L || actualMs in 43_000L..45_999L) && catalogMs > 46_000L
}
