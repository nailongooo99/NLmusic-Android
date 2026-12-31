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

    @Test fun requestedQualityRemainsExactDuringRecovery() {
        val session = PlaybackRecoverySession("tx:fixture")
        val fixedTiers = mapOf(
            "128K" to "128k",
            "320K" to "320k",
            "exhigh" to "exhigh",
            "FLAC" to "flac",
            "FLAC24bit" to "flac24bit",
            "Hi-Res" to "flac24bit",
            "master" to "master",
            "atmos" to "atmos",
            "atmos_plus" to "atmos_plus"
        )

        fun assertFixedTiers() {
            for ((requested, expected) in fixedTiers) {
                for (preferHighQuality in listOf(false, true)) {
                    assertEquals(
                        "Fixed tier $requested must not change during recovery (preferHighQuality=$preferHighQuality)",
                        listOf(expected),
                        session.qualities(requested, preferHighQuality)
                    )
                }
            }
        }

        assertFixedTiers()
        assertTrue(session.rejectFailedStream("https://example.invalid/old", 10))
        assertEquals(1, session.failures)
        assertFixedTiers()
    }

    @Test fun highestIsExplicitAutomaticSelection() {
        val session = PlaybackRecoverySession("tx:fixture")
        val expected = listOf("master", "flac24bit", "flac", "exhigh", "320k", "128k")
        for (preferHighQuality in listOf(false, true)) {
            assertEquals(expected, session.qualities("highest", preferHighQuality))
        }
        assertTrue(session.rejectFailedStream("https://example.invalid/old", 10))
        for (preferHighQuality in listOf(false, true)) {
            assertEquals(expected, session.qualities("highest", preferHighQuality))
        }
    }

    @Test fun unknownQualityDoesNotSilentlyFallBack() {
        val session = PlaybackRecoverySession("tx:fixture")
        for (preferHighQuality in listOf(false, true)) {
            assertTrue(session.qualities("not-a-tier", preferHighQuality).isEmpty())
        }
    }
}
