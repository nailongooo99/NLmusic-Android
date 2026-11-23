package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class GlassStartupGuardTest {
    private class TestStore(
        val data: MutableMap<String, Boolean> = mutableMapOf(),
        var failCommit: Boolean = false,
    ) : GlassStartupGuard.Store {
        override fun getBoolean(key: String, default: Boolean) = data[key] ?: default
        override fun commit(changes: Map<String, Boolean?>): Boolean {
            if (failCommit) return false
            changes.forEach { (key, value) ->
                if (value == null) data.remove(key) else data[key] = value
            }
            return true
        }
    }

    @Test fun abnormalGlassSessionLocksRecoveryWithoutLoop() {
        val store = TestStore()
        assertFalse(GlassStartupGuard.recoverOnLaunch(store))
        assertTrue(GlassStartupGuard.arm(store))
        assertTrue(GlassStartupGuard.recoverOnLaunch(store))
        assertTrue(GlassStartupGuard.recoverOnLaunch(store))
        assertEquals(true, store.data[GlassStartupGuard.COMPATIBILITY_LOCK])
        assertFalse(store.data.containsKey(GlassStartupGuard.PENDING))
    }

    @Test fun cleanBackgroundAllowsLaterGlassSession() {
        val store = TestStore()
        assertTrue(GlassStartupGuard.arm(store))
        assertTrue(GlassStartupGuard.finishNormalSession(store))
        assertFalse(GlassStartupGuard.recoverOnLaunch(store))
    }

    @Test fun manualRetryCanBeLockedAgain() {
        val store = TestStore(mutableMapOf(GlassStartupGuard.COMPATIBILITY_LOCK to true))
        assertTrue(GlassStartupGuard.recoverOnLaunch(store))
        assertTrue(GlassStartupGuard.arm(store))
        assertFalse(store.data.containsKey(GlassStartupGuard.COMPATIBILITY_LOCK))
        assertTrue(GlassStartupGuard.recoverOnLaunch(store))
    }

    @Test fun failedCommitMustNotArmUnsafeRendering() {
        val store = TestStore(failCommit = true)
        assertFalse(GlassStartupGuard.arm(store))
    }
}
