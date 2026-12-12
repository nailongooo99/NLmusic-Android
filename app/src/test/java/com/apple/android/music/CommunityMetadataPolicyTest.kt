package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class CommunityMetadataPolicyTest {
    private fun score(title: String = "Test song", artist: String = "A & B",
                      album: String = "Album", duration: Long = 180_000L) =
        CommunityMatchPolicy.score("Test Song", "B、A", "Album", 180_000L,
            title, artist, album, duration)

    @Test fun recordingMustMatch() {
        assertEquals(0L, score())
        assertNull(score(title = "Test song (Live)"))
        assertNull(score(artist = "A"))
        assertNull(score(album = "Album (Live)"))
        assertNull(score(duration = 200_000L))
        assertNull(score(duration = 0L))
        assertTrue(score(album = "Other")!! > score(duration = 181_000L)!!)
    }

    @Test fun animationSettingsNormalize() {
        assertEquals(11, LyricAnimation.entries.size)
        assertEquals(LyricAnimation.WAVE, LyricAnimation.fromStored("unknown"))
        assertEquals(LyricAnimation.CLASSIC, LyricAnimation.fromStored("CLASSIC"))
        assertEquals(LyricAnimation.WAVE, PlayerLyricPreferences().animation)
        assertEquals(LyricAnimation.AMLL, LyricAnimation.fromStored("AMLL"))
        val prefs = PlayerLyricPreferences(animationSpeed = 1000, animationIntensity = -2).normalized()
        assertEquals(200, prefs.animationSpeed)
        assertEquals(0, prefs.animationIntensity)
        assertTrue(prefs.coverBackground)
    }

    @Test fun requestedQualityIsCeiling() {
        val session = PlaybackRecoverySession("tx:fixture")
        assertEquals(listOf("flac24bit", "flac", "320k", "128k"), session.qualities("FLAC24bit", true))
        assertEquals(listOf("flac", "320k", "128k"), session.qualities("FLAC", true))
        assertEquals(listOf("320k", "128k"), session.qualities("320K", true))
        assertEquals(listOf("128k"), session.qualities("128K", true))
        session.rejectFailedStream("https://example.invalid/old", 10)
        assertEquals(listOf("flac", "320k", "128k"), session.qualities("FLAC", true))
        assertEquals(listOf("128k", "320k", "flac"), session.qualities("FLAC", false))
    }
}
