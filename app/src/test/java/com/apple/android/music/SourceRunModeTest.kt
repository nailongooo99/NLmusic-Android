package com.apple.android.music

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceRunModeTest {
    private val custom = listOf("user1", "user2", "shared")
    private val cloud = listOf("cloud1", "cloud2", "shared")

    @Test fun cloudFirstDoesNotPromoteUserPreferredAcrossGroups() {
        assertEquals(listOf("cloud1", "shared", "cloud2", "user2", "user1"),
            SourceRunMode.CLOUD_FIRST.ordered(custom, cloud, "user2", setOf("cloud2")))
    }

    @Test fun customFirstDoesNotPromoteCloudPreferredAcrossGroups() {
        assertEquals(listOf("user1", "user2", "shared", "cloud2", "cloud1"),
            SourceRunMode.CUSTOM_FIRST.ordered(custom, cloud, "cloud2"))
    }

    @Test fun customOnlyNeverIncludesCloud() {
        assertEquals(listOf("user2", "user1", "shared"),
            SourceRunMode.CUSTOM_ONLY.ordered(custom, cloud, "user2"))
        assertEquals(listOf(false), SourceRunMode.CUSTOM_ONLY.groups(true))
    }

    @Test fun missingCustomScriptsRetainCloudAndInvalidPreferencesDefault() {
        SourceRunMode.entries.forEach { mode ->
            assertEquals(cloud, mode.ordered(emptyList(), cloud))
            assertEquals(listOf(true), mode.groups(false))
        }
        assertEquals(SourceRunMode.CLOUD_FIRST, SourceRunMode.fromStored("invalid"))
    }
}
