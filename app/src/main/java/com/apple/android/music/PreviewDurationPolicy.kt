package com.apple.android.music

/** Only known platform preview lengths of a longer recording are retried.
 * Unknown metadata and genuine short songs are never interrupted. */
internal object PreviewDurationPolicy {
    const val MAX_OTHER_PLATFORMS = 3
    fun shouldBlock(allow: Boolean, explicit: Boolean, actualMs: Long, catalogMs: Long): Boolean =
        !allow && (explicit || isPreview(actualMs, catalogMs))
    fun isPreview(actualMs: Long, catalogMs: Long): Boolean =
        (actualMs in 29_000L..30_999L || actualMs in 43_000L..45_999L) && catalogMs > 46_000L
}
