package com.apple.android.music

/** Actual chorus if available; otherwise a labeled sample, and no repeat of the random current index. */
internal object RecordShelfPreviewPolicy {
    data class Clip(val start: Long, val end: Long, val chorus: Boolean)

    fun clip(segments: List<Pair<Long, Long>>, durationMs: Long): Clip {
        val raw = Release32FeaturePolicy.previewClip(segments.map { longArrayOf(it.first, it.second) }.toTypedArray(), durationMs)
        return Clip(raw[0], raw[1], raw[2] == 1L)
    }

    fun next(index: Int, count: Int, random: Boolean): Int? {
        val choice = if (random && count >= 2) kotlin.random.Random.nextInt(count - 1) else 0
        return Release32FeaturePolicy.nextPreview(index, count, random, choice).takeIf { it >= 0 }
    }
}
