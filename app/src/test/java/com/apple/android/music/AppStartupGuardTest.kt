package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class AppStartupGuardTest {
    private class Store : GlassStartupGuard.Store {
        val values = mutableMapOf<String, Boolean>()
        override fun getBoolean(key: String, default: Boolean) = values[key] ?: default
        override fun commit(changes: Map<String, Boolean?>): Boolean {
            changes.forEach { (key, value) ->
                if (value == null) values.remove(key) else values[key] = value
            }
            return true
        }
    }

    @Test fun interruptedFirstScreenLocksNextLaunch() {
        val store = Store()
        assertFalse(AppStartupGuard.recoverOnLaunch(store))
        assertTrue(AppStartupGuard.begin(store))
        assertTrue(AppStartupGuard.recoverOnLaunch(store))
        assertTrue(AppStartupGuard.finish(store))
        assertTrue(AppStartupGuard.recoverOnLaunch(store))
        assertTrue(AppStartupGuard.allowNextLaunch(store))
        assertFalse(AppStartupGuard.recoverOnLaunch(store))
    }

    @Test fun normalBackgroundDoesNotTriggerSafeMode() {
        val store = Store()
        AppStartupGuard.begin(store)
        AppStartupGuard.finish(store)
        assertFalse(AppStartupGuard.recoverOnLaunch(store))
    }

    @Test fun repeatedSafeModeCrashEscalatesToEmergencyUi() {
        val store = Store()
        AppStartupGuard.begin(store)
        assertTrue(AppStartupGuard.recoverOnLaunch(store))
        assertFalse(AppStartupGuard.isEmergency(store))
        AppStartupGuard.begin(store)
        assertTrue(AppStartupGuard.recoverOnLaunch(store))
        assertTrue(AppStartupGuard.isEmergency(store))
        AppStartupGuard.allowNextLaunch(store)
        assertFalse(AppStartupGuard.isEmergency(store))
    }

    @Test fun repairedDownloadInitializerAllowsOnlyOneCompatibleRetry() {
        val store = Store().apply {
            values[AppStartupGuard.EMERGENCY_LOCK] = true
            values[AppStartupGuard.SAFE_MODE_LOCK] = true
        }
        assertTrue(AppStartupGuard.prepareDownloadIcuRepair(store))
        assertFalse(AppStartupGuard.isEmergency(store))
        assertTrue(AppStartupGuard.recoverOnLaunch(store))
        AppStartupGuard.begin(store)
        assertTrue(AppStartupGuard.recoverOnLaunch(store))
        assertTrue(AppStartupGuard.isEmergency(store))
        assertFalse(AppStartupGuard.prepareDownloadIcuRepair(store))
    }

    @Test fun zeroSizedIntroNeverCreatesShader() {
        assertNull(LaunchAnimationMath.gradientRadius(0, 1080))
        assertNull(LaunchAnimationMath.gradientRadius(1080, 0))
        assertTrue(LaunchAnimationMath.gradientRadius(1080, 2340)!! > 0f)
        assertEquals(1f, LaunchAnimationMath.targetScale(Float.NaN, 20f, 80f, 20f))
    }
}
