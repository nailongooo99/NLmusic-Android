package com.apple.android.music

import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.Lifecycle
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Smoke test only: does not certify audio, GPU, network or migration regressions. */
@RunWith(AndroidJUnit4::class)
class PlatformCompatibilityTest {
    @Test fun manifestAndLaunch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("com.apple.android.music", context.packageName)
        assertEquals(33, context.applicationInfo.minSdkVersion)
        assertEquals(37, context.applicationInfo.targetSdkVersion)
        assertTrue(Build.VERSION.SDK_INT >= 33)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.moveToState(Lifecycle.State.RESUMED)
            scenario.onActivity { assertTrue(!it.isFinishing) }
            scenario.recreate()
            scenario.onActivity { assertTrue(!it.isFinishing) }
        }
    }
}
