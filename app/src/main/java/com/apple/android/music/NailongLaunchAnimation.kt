package com.apple.android.music

import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

/**
 * Optional, user-enabled wordmark reveal. Always draws a simple opaque base first.
 * Prior versions passed a zero radius to Brush.radialGradient before the first size callback;
 * on Android that can throw from RadialGradientShader during the very first render.
 */
@Composable
internal fun NailongLaunchAnimation(
    enabled: Boolean,
    targetBounds: Rect?,
    onFinished: () -> Unit,
) {
    if (!enabled) return
    val colors = LocalGlassColors.current
    val currentTarget by rememberUpdatedState(targetBounds)
    val finish by rememberUpdatedState(onFinished)
    val interaction = remember { MutableInteractionSource() }
    val intro = remember { Animatable(0f) }
    val flight = remember { Animatable(0f) }
    val opacity = remember { Animatable(1f) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(rootSize) {
        if (LaunchAnimationMath.gradientRadius(rootSize.width, rootSize.height) == null) {
            return@LaunchedEffect
        }
        try {
            val reducedMotion = (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
            // Missing or invalid Home-title bounds should never prevent the overlay from ending.
            val destination = withTimeoutOrNull(1_200L) {
                snapshotFlow { currentTarget }.first { bounds ->
                    bounds != null && bounds.width > 0f && bounds.height > 0f &&
                        bounds.center.x.isFinite() && bounds.center.y.isFinite()
                }
            }
            if (reducedMotion) {
                intro.snapTo(1f)
                flight.snapTo(1f)
            } else {
                intro.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
                delay(100)
                if (destination != null) {
                    flight.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
                }
            }
            delay(if (reducedMotion) 0L else 90L)
            opacity.animateTo(0f, tween(if (reducedMotion) 1 else 220))
        } catch (cancelled: CancellationException) {
            // Resizing or removing the overlay cancels its job; that is not a crash.
            throw cancelled
        } catch (error: Exception) {
            // A Compose animation failure may be recoverable in-process. Native GPU faults
            // cannot be caught here and are instead covered by AppStartupGuard on next boot.
            Log.e("NailongLaunch", "Opening animation failed; showing the app", error)
        } finally {
            if (coroutineContext.isActive) finish()
        }
    }

    Box(
        Modifier.fillMaxSize().zIndex(200f)
            .onGloballyPositioned { coordinates ->
                if (rootSize != coordinates.size) rootSize = coordinates.size
                val position = coordinates.positionInWindow()
                if (rootOrigin != position) rootOrigin = position
            }
            .background(colors.groupedBackground)
            .clickable(interactionSource = interaction, indication = null) { finish() },
        contentAlignment = Alignment.Center,
    ) {
        // The first composition is unmeasured (0 x 0). Never instantiate a shader until
        // BOTH dimensions are positive and finite. A blank base is safe in that first frame.
        val radius = LaunchAnimationMath.gradientRadius(rootSize.width, rootSize.height)
        if (radius != null) {
            val width = rootSize.width.toFloat()
            val height = rootSize.height.toFloat()
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(
                        colors = listOf(
                            colors.accent.copy(alpha = 0.15f),
                            colors.groupedBackground.copy(alpha = 0f),
                        ),
                        center = Offset(width * 0.5f, height * 0.47f),
                        radius = radius,
                    )
                )
            )
            Text(
                "Nailong Music", style = IosTypography.title1.copy(fontSize = 31.sp),
                fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1,
                modifier = Modifier.align(Alignment.Center).graphicsLayer {
                    val start = Offset(width * .5f, height * .49f)
                    val target = currentTarget?.takeIf {
                        it.width > 0f && it.height > 0f &&
                            it.center.x.isFinite() && it.center.y.isFinite()
                    }
                    val end = target?.let { it.center - rootOrigin } ?: start
                    val p = flight.value.coerceIn(0f, 1f)
                    val control = Offset((start.x + end.x) * .5f,
                        minOf(start.y, end.y) - minOf(height * .11f, 72.dp.toPx()))
                    val q = 1f - p
                    val x = start.x * q * q + control.x * 2f * q * p + end.x * p * p
                    val y = start.y * q * q + control.y * 2f * q * p + end.y * p * p
                    val targetScale = if (target != null) LaunchAnimationMath.targetScale(
                        target.width, target.height, size.width.toFloat(), size.height.toFloat()
                    ) else 1f
                    val scale = (1f - p) + targetScale * p
                    translationX = x - width * .5f
                    translationY = y - height * .5f
                    scaleX = scale * (.94f + .06f * intro.value)
                    scaleY = scale * (.94f + .06f * intro.value)
                    alpha = opacity.value * intro.value
                }
            )
        }
    }
}
