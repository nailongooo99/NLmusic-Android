package com.apple.android.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises both actual theme hosts and a shared control; not a frame-time benchmark. */
@RunWith(AndroidJUnit4::class)
class DualThemeSmokeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun glasmioControls() {
        compose.setContent {
            GlasmioTheme(appearance = GlassAppearance(liquidGlassEnabled = true)) {
                GlasmioBackdropHost(sampledColor = Color(0xffe8e8ed)) { Controls() }
            }
        }
        verifyControls()
    }

    @Test fun couiControlsWithoutBlur() {
        compose.setContent {
            ColorOsFluidTheme(Preferences(tapHaptics = false), blurEnabled = false) {
                ColorOsRootScaffold { Controls() }
            }
        }
        verifyControls()
    }

    @Test fun couiControlsWithGuardedBlur() {
        compose.setContent {
            ColorOsFluidTheme(Preferences(tapHaptics = false), blurEnabled = true) {
                ColorOsPinnedPage(title = "主题测试") { padding ->
                    Controls(Modifier.padding(padding))
                }
            }
        }
        verifyControls()
    }

    private fun verifyControls() {
        compose.onNodeWithText("tap: 0").performClick()
        compose.onNodeWithText("tap: 1").assertExists()
        compose.onNodeWithTag("invalid-range").assertExists()
        compose.waitForIdle()
    }

    @Composable private fun Controls(modifier: Modifier = Modifier) {
        var taps by remember { mutableIntStateOf(0) }
        Column(modifier.padding(24.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            AppButton(onClick = { taps++ }) { Text("tap: $taps") }
            AppSlider(value = Float.NaN, onValueChange = { error("Invalid range must not change") },
                modifier = Modifier.testTag("invalid-range").fillMaxWidth(), valueRange = 0f..0f)
        }
    }
}
