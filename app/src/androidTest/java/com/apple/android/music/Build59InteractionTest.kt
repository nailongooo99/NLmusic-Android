package com.apple.android.music

import android.os.Build
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.itos.coui.theme.CouiTheme
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

/** Emulator and device acceptance; uses real Compose touch injection, not simulated formulas. */
@RunWith(AndroidJUnit4::class)
class Build59InteractionTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun colorOsRoundedSliderTracksFingerInsideScrollingList() = verifySlider(true)
    @Test fun glasmioRoundedSliderTracksFingerInsideScrollingList() = verifySlider(false)

    private fun verifySlider(colorOs: Boolean) {
        val value = mutableFloatStateOf(.2f)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val enabled = mutableStateOf(true)
        var finished = 0
        var cancelled = 0
        val samples = mutableListOf<Float>()
        rule.setContent {
            GlasmioTheme(appearance = GlassAppearance(reduceTransparency = true)) {
                CouiTheme(darkTheme = false) {
                    CompositionLocalProvider(LocalColorOsFluidStyle provides colorOs,
                        LocalTapHaptics provides false, LocalLayoutDirection provides direction.value) {
                        LazyColumn {
                            item {
                                AppSlider(value = value.floatValue, modifier = Modifier.fillMaxWidth().testTag("build59-slider"),
                                    onValueChange = {
                                        samples.add(it)
                                        // Reproduce a controlled setting returning a quantized value.
                                        value.floatValue = (it * 20f).roundToInt() / 20f
                                    }, enabled = enabled.value, backdrop = emptyBackdrop(),
                                    onValueChangeFinished = { finished++ },
                                    onValueChangeCancelled = { cancelled++ })
                            }
                            item { Box(Modifier.fillMaxWidth().height(1800.dp)) }
                        }
                    }
                }
            }
        }
        val slider = rule.onNodeWithTag("build59-slider")
        slider.performTouchInput {
            swipe(Offset(width * .2f, height * .5f), Offset(width * .85f, height * .5f), durationMillis = 500)
        }
        rule.runOnIdle {
            assertTrue("must track successive pointer events", samples.size > 2)
            assertTrue("must reach the right side", value.floatValue >= .75f)
            assertEquals(1, finished)
        }
        slider.performTouchInput {
            down(center)
            moveTo(Offset(width * .3f, center.y))
            cancel()
        }
        rule.runOnIdle { assertEquals(1, finished); assertEquals(1, cancelled) }
        val beforeScroll = rule.runOnIdle { samples.size }
        slider.performTouchInput {
            swipe(Offset(center.x, height * .15f), Offset(center.x, height * .9f), durationMillis = 300)
        }
        rule.runOnIdle { assertEquals(beforeScroll, samples.size); assertEquals(1, finished) }
        rule.runOnIdle { direction.value = LayoutDirection.Rtl }
        slider.performTouchInput { click(Offset(width * .15f, center.y)) }
        rule.runOnIdle { assertTrue(value.floatValue >= .75f); assertEquals(2, finished) }
        rule.runOnIdle { enabled.value = false }
        slider.assertIsNotEnabled().performTouchInput { click(center) }
        rule.runOnIdle { assertEquals(2, finished) }
    }

    @Test fun predictiveDispatcherCancelsWithoutNavigatingAndCommitsOnce() {
        val progress = mutableFloatStateOf(0f)
        val requested = mutableStateOf(true)
        var commits = 0
        rule.setContent {
            CompositionLocalProvider(LocalPredictiveBack provides requested.value) {
                NLBackHandler(onProgress = { progress.floatValue = it }) { commits++ }
            }
        }
        val dispatcher = rule.activity.onBackPressedDispatcher
        if (Build.VERSION.SDK_INT >= 34) {
            rule.runOnIdle {
                dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(48f, 0f, .6f, BackEventCompat.EDGE_LEFT))
            }
            rule.waitForIdle()
            rule.runOnIdle {
                assertEquals(0, commits)
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) assertEquals(.6f, progress.floatValue, .01f)
                dispatcher.dispatchOnBackCancelled()
            }
            rule.waitForIdle()
            rule.runOnIdle { assertEquals(0, commits); assertEquals(0f, progress.floatValue, .001f) }
            rule.runOnIdle {
                dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(48f, 0f, .8f, BackEventCompat.EDGE_RIGHT))
                dispatcher.onBackPressed()
            }
        } else rule.runOnIdle { dispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(1, commits); requested.value = false }
        rule.waitForIdle()
        rule.runOnIdle { dispatcher.onBackPressed(); assertEquals(2, commits) }
    }

    @Test fun changedBackOwnerNeverCommitsNewPage() {
        if (Build.VERSION.SDK_INT < 34) return
        val owner = mutableStateOf("detail")
        val progress = mutableFloatStateOf(0f)
        var commits = 0
        rule.setContent {
            NLBackHandler(ownerKey = owner.value, onProgress = { progress.floatValue = it }) { commits++ }
        }
        val dispatcher = rule.activity.onBackPressedDispatcher
        rule.runOnIdle {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(25f, 0f, .45f, BackEventCompat.EDGE_LEFT))
        }
        rule.waitForIdle()
        rule.runOnIdle { owner.value = "other-page" }
        rule.waitForIdle()
        rule.runOnIdle { dispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(0, commits); assertEquals(0f, progress.floatValue, .001f) }
    }
}
