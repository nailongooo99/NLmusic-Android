package com.apple.android.music

import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.suqi8.coui.kmp.basic.TopAppBarDefaults
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

private const val WORDMARK = "Nailong Music"
private val launchFlightEasing = CubicBezierEasing(.25f, .1f, .25f, 1f)

/** Single-run wordmark reveal and measured flight, adapted from CurrentMusicX's brand launch. */
@Composable
internal fun NailongLaunchAnimation(enabled: Boolean, targetBounds: Rect?,
                                     onFlightHandoff: (Float) -> Unit, onFinished: () -> Unit) {
    if (!enabled) return
    val colors = LocalGlassColors.current
    val currentTarget by rememberUpdatedState(targetBounds)
    val finish by rememberUpdatedState(onFinished)
    val handoff by rememberUpdatedState(onFlightHandoff)
    val interaction = remember { MutableInteractionSource() }
    val reveal = remember { Animatable(0f) }
    val flight = remember { Animatable(0f) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val colorOs = LocalColorOsFluidStyle.current
    val textStyle = if (colorOs) COUITheme.textStyles.bodyXL.copy(
        fontSize = TopAppBarDefaults.largeTitleFontSize(), fontWeight = FontWeight.SemiBold,
    ) else IosTypography.largeTitle.copy(fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val layout = remember(measurer, textStyle) { measurer.measure(WORDMARK, textStyle) }
    val density = LocalDensity.current

    LaunchedEffect(rootSize, layout.size) {
        if (rootSize.width <= 0 || rootSize.height <= 0) return@LaunchedEffect
        try {
            val reducedMotion = (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
            if (reducedMotion) {
                reveal.snapTo(1f)
            } else {
                reveal.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
                delay(100L)
            }
            val destination = withTimeoutOrNull(if (reducedMotion) 1_200L else 2_500L) {
                snapshotFlow { currentTarget }.first { bounds ->
                    bounds != null && bounds.width > 0f && bounds.height > 0f &&
                        bounds.center.x.isFinite() && bounds.center.y.isFinite()
                }
            }
            if (reducedMotion) {
                flight.snapTo(1f)
                handoff(1f)
            } else {
                val duration = if (destination != null) 1_100 else 900
                flight.animateTo(1f, tween(duration,
                    delayMillis = if (destination != null) 250 else 0, easing = launchFlightEasing)) {
                    // CurrentMusicX holds both wordmarks in the same measured endpoint;
                    // fade the underlying home text up as the flying text fades down.
                    handoff(smoothLaunch((value - .85f) / .15f))
                }
            }
            handoff(1f)
            // Let the home heading draw its final opaque frame before removal.
            withFrameNanos { }
            withFrameNanos { }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("NailongLaunch", "Opening animation failed; showing the app", error)
        } finally {
            if (coroutineContext.isActive) handoff(1f)
            if (coroutineContext.isActive) finish()
        }
    }

    val radius = LaunchAnimationMath.gradientRadius(rootSize.width, rootSize.height)
    Box(
        Modifier.fillMaxSize().appFrameRate(LocalAppFrameRate.current).zIndex(200f)
            .onGloballyPositioned { coordinates ->
                if (rootSize != coordinates.size) rootSize = coordinates.size
                val origin = coordinates.boundsInRoot().topLeft
                if (rootOrigin != origin) rootOrigin = origin
            }
            .drawWithCache {
                val gradient = if (!colorOs && radius != null) {
                    Brush.radialGradient(
                        colors = listOf(colors.accent.copy(alpha = .15f), colors.groupedBackground.copy(alpha = 0f)),
                        center = Offset(size.width * .5f, size.height * .47f), radius = radius,
                    )
                } else null
                onDrawBehind {
                    val opacity = 1f - smoothLaunch(flight.value)
                    if (opacity > 0f) {
                        drawRect(colors.groupedBackground, alpha = opacity)
                        if (gradient != null) drawRect(gradient, alpha = opacity)
                    }
                }
            }
            .clickable(interactionSource = interaction, indication = null) { handoff(1f); finish() },
        contentAlignment = Alignment.Center,
    ) {
        if (radius != null) {
            val width = rootSize.width.toFloat()
            val height = rootSize.height.toFloat()
            val letterBounds = remember(layout) { WORDMARK.indices.map(layout::getBoundingBox) }
            val glyphBounds = remember(letterBounds) {
                letterBounds.reduce { left, right ->
                    Rect(minOf(left.left, right.left), minOf(left.top, right.top),
                        maxOf(left.right, right.right), maxOf(left.bottom, right.bottom))
                }
            }
            val visualOffset = Offset(glyphBounds.center.x - layout.size.width / 2f,
                glyphBounds.center.y - layout.size.height / 2f)
            Canvas(
                Modifier.align(Alignment.Center)
                    .requiredSize(with(density) { layout.size.width.toDp() }, with(density) { layout.size.height.toDp() })
                    .graphicsLayer {
                        val start = Offset(width * .5f, height * .53f)
                        val target = currentTarget?.takeIf {
                            it.width > 0f && it.height > 0f && it.center.x.isFinite() && it.center.y.isFinite()
                        }
                        val end = target?.center?.minus(rootOrigin) ?: start
                        val p = flight.value.coerceIn(0f, 1f)
                        val control = Offset(start.x + minOf(width * .1f, 54.dp.toPx()),
                            start.y + (end.y - start.y) * .58f)
                        val q = 1f - p
                        val x = start.x * q * q + control.x * 2f * q * p + end.x * p * p
                        val y = start.y * q * q + control.y * 2f * q * p + end.y * p * p
                        val initialScale = minOf(1.72f,
                            (width - 40.dp.toPx()).coerceAtLeast(1f) / layout.size.width.coerceAtLeast(1))
                        val destinationScale = target?.let {
                            LaunchAnimationMath.targetScale(it.width, it.height,
                                glyphBounds.width, glyphBounds.height)
                        } ?: initialScale
                        val scale = initialScale + (destinationScale - initialScale) * p * p
                        scaleX = scale
                        scaleY = scale
                        translationX = x - width * .5f - visualOffset.x * scale
                        translationY = y - height * .5f - visualOffset.y * scale
                        // Crossfade in the same final window even when the title anchor
                        // never resolved (e.g. a blocked or slow network on first launch).
                        alpha = reveal.value * (1f - smoothLaunch((p - .85f) / .15f))
                    },
            ) {
                drawWordmark(layout, letterBounds, reveal.value, colors.content)
            }
        }
    }
}

private fun smoothLaunch(value: Float): Float = value.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

private fun DrawScope.drawWordmark(layout: TextLayoutResult, letters: List<Rect>, progress: Float, color: Color) {
    val lift = 12.dp.toPx()
    if (progress >= .72f) drawText(layout, color = color)
    else letters.forEachIndexed { index, bounds ->
        val amount = smoothLaunch((progress * 1.55f - index * .025f) / .35f)
        withTransform({ translate(0f, (1f - amount) * lift) }) {
            clipRect(bounds.left, 0f, bounds.right, layout.size.height.toFloat()) {
                drawText(layout, color = color, alpha = amount)
            }
        }
    }
}
