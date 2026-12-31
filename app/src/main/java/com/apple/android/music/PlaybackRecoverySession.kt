package com.apple.android.music

/**
 * LX Mobile refreshes a failed media URL twice before giving up. Keep the same bounded
 * refresh idea while allowing other configured sources and lower quality streams.
 * This holds only one selected track's attempts; selecting a new track resets it.
 */
internal class PlaybackRecoverySession(
    trackKey: String,
    private val maxStreamFailures: Int = 5,
) {
    var trackKey: String = trackKey
        private set
    private val rejected = linkedSetOf<String>()
    val rejectedUrls: Set<String> get() = rejected.toSet()
    var failures: Int = 0
        private set
    var resumePositionMs: Int = 0
        private set
    private var indexRefreshed = false
    private var crossPlatformFallbackTried = false
    private var downloadFallbackTried = false
    private val remainingAlternatives = ArrayDeque<MusicTrack>()

    fun rememberAlternatives(tracks: List<MusicTrack>) {
        remainingAlternatives.clear()
        remainingAlternatives.addAll(tracks)
    }
    fun nextAlternative(): MusicTrack? = remainingAlternatives.removeFirstOrNull()


    fun beginDownloadFallback(): Boolean {
        if (downloadFallbackTried) return false
        downloadFallbackTried = true
        return true
    }

    fun beginCrossPlatformFallback(): Boolean {
        if (crossPlatformFallbackTried) return false
        crossPlatformFallbackTried = true
        return true
    }

    fun adoptAlternative(track: MusicTrack) {
        trackKey = "${track.platform.key}:${track.id}"
    }

    /** Never reopen a known-broken URL or keep retrying indefinitely. */
    fun rejectFailedStream(url: String, positionMs: Int): Boolean {
        if (url.isBlank() || !rejected.add(url.trim())) return false
        failures++
        resumePositionMs = maxOf(resumePositionMs, positionMs.coerceAtLeast(0))
        return failures <= maxStreamFailures
    }

    fun qualities(selected: String, highQualityFirst: Boolean = false): List<String> {
        val preferred = selected.lowercase().takeIf { it in setOf("128k", "320k", "flac", "flac24bit") } ?: "128k"
        // Requested quality is a ceiling, not a claim about the returned stream's real bitrate.
        if (highQualityFirst) {
            val descending = listOf("flac24bit", "flac", "320k", "128k")
            return descending.drop(descending.indexOf(preferred))
        }
        // Prefer faster, universally available streams after a failed CDN request.
        return (if (failures > 0) listOf("128k", "320k", preferred)
            else listOf(preferred, "320k", "128k")).distinct()
    }

    /** Retry a stale cached index once, never on every individual media URL error. */
    fun shouldRefreshIndex(indexIsEmpty: Boolean): Boolean {
        if (indexRefreshed || (!indexIsEmpty && failures == 0)) return false
        indexRefreshed = true
        return true
    }
}
