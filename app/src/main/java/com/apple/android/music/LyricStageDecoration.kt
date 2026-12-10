package com.apple.android.music

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Stage ornaments are intentionally native Canvas layers, with no SDK, audio capture or new UI theme.
 * They read the same playback clock as timed lyrics and stop when it stops. These are independent
 * NLmusic adaptations, not copies of myMusic's AGPL visualizer implementations. */
@Composable
internal fun LyricStageDecoration(prefs: PlayerLyricPreferences, position: State<Int>, tone: Color,
                                  motion: Boolean, modifier: Modifier = Modifier) {
    val mode = prefs.animation
    if (!prefs.stageDecoration || prefs.animationIntensity <= 0 ||
        mode !in setOf(LyricAnimation.RUSH, LyricAnimation.AURORA, LyricAnimation.RINGS, LyricAnimation.WAVE)) return
    val intensity = prefs.animationIntensity.coerceIn(0, 100) / 100f
    val speed = prefs.animationSpeed.coerceIn(25, 200) / 100f
    Canvas(modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val t = if (motion) position.value / 1000f * speed else 0f
        val center = Offset(size.width * .5f, size.height * .5f)
        val radius = maxOf(size.width, size.height)
        val ink = lerp(tone, Color.White, .38f)
        when (mode) {
            LyricAnimation.RUSH, LyricAnimation.AURORA -> {
                // Soft translucent colour fields leave the lyrics legible and the sampled cover visible.
                val count = if (mode == LyricAnimation.AURORA) 4 else 2
                repeat(count) { index ->
                    val angle = t * .45f + index * (2f * PI.toFloat() / count)
                    val p = Offset(center.x + center.x * .78f * cos(angle),
                        center.y + center.y * .72f * sin(angle * .73f + index))
                    val color = if (mode == LyricAnimation.AURORA) lerp(ink,
                        listOf(Color(0xFF8AB6FF), Color(0xFFC3A3FF), Color(0xFF69CFBF), Color(0xFFFF9AC0))[index], .45f)
                        else ink
                    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .24f * intensity),
                        color.copy(alpha = 0f)), center = p, radius = radius * .60f),
                        radius = radius * .60f, center = p)
                }
            }
            LyricAnimation.RINGS -> repeat(6) { index ->
                val phase = ((t * .34f + index / 6f) % 1f + 1f) % 1f
                drawCircle(ink.copy(alpha = (1f - phase) * .28f * intensity),
                    radius = radius * (.08f + phase * .66f), center = center,
                    style = Stroke((1.5.dp.toPx() + (1f - phase) * 5.dp.toPx())))
            }
            LyricAnimation.WAVE -> repeat(5) { index ->
                val path = Path()
                for (step in 0..48) {
                    val fraction = step / 48f
                    val x = fraction * size.width
                    val y = size.height * (.58f + index * .035f) +
                        sin(fraction * 7f + t * 1.45f + index * .42f) * size.height * .065f * intensity
                    if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, ink.copy(alpha = (.15f - index * .018f) * intensity),
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
            else -> Unit
        }
    }
}

@Composable
internal fun LyricVinyl(artwork: Bitmap?, position: State<Int>, prefs: PlayerLyricPreferences,
                        motion: Boolean, playing: Boolean, modifier: Modifier = Modifier) {
    val album = remember(artwork) { artwork?.asImageBitmap() }
    val speed = prefs.animationSpeed.coerceIn(25, 200) / 100f
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            rotationZ = if (motion) (position.value / 20_000f * 360f * speed) % 360f else 0f
        }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                val c = center
                drawCircle(Color(0xFF202025), r * .98f)
                drawCircle(Brush.sweepGradient(listOf(Color(0xFF18181C), Color(0xFF55545A),
                    Color(0xFF19191D), Color(0xFF37363A), Color(0xFF18181C)), center = c), r * .93f)
                for (i in 0..15) drawCircle(Color.White.copy(alpha = if (i % 4 == 0) .19f else .07f),
                    r * (.46f + i * .029f), style = Stroke(.7.dp.toPx()))
                drawCircle(Color(0xFF63636D), r * .39f)
            }
            if (album != null) Image(album, contentDescription = null,
                modifier = Modifier.fillMaxWidth(.39f).aspectRatio(1f).clip(CircleShape),
                contentScale = ContentScale.Crop)
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Color(0xFF17171B), radius = size.minDimension * .018f)
            }
        }
        if (prefs.stageDecoration) Canvas(Modifier.fillMaxSize()) {
            val pivot = Offset(size.width * .88f, size.height * .10f)
            val elbow = Offset(size.width * .77f, size.height * .45f)
            val tip = if (playing) Offset(size.width * .67f, size.height * .59f)
                else Offset(size.width * .85f, size.height * .64f)
            val metal = Color(0xFFE2DFE3)
            drawCircle(Color(0xFF55545D), size.minDimension * .055f, pivot)
            drawLine(metal, pivot, elbow, 3.dp.toPx(), StrokeCap.Round)
            drawLine(metal, elbow, tip, 3.dp.toPx(), StrokeCap.Round)
            drawCircle(Color(0xFF303037), size.minDimension * .021f, tip)
        }
    }
}
