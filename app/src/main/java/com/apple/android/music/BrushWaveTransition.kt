package com.apple.android.music

import android.graphics.RuntimeShader
import android.graphics.RenderEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.*

/**
 * MD3Music screenCenter-inspired expanding refraction. Android AGSL uses the
 * actual destination render layer (no bitmap snapshots). CPU contour reveal is
 * the fallback on incompatible drivers or an interrupted startup.
 */
private const val WAVE_SHADER = """
uniform shader content;
uniform float2 extent;
uniform float2 origin;
uniform float radius;
uniform float time;
uniform float density;
half4 main(float2 p) {
    float2 v = p - origin;
    float r = max(length(v), 0.001);
    float2 n = v / r;
    float a = atan(v.y, v.x);
    float swell = 11.0 * density * (0.62*sin(2.0*a+time*7.0)+0.38*sin(3.0*a-time*9.0+1.7));
    float d = r-radius+swell;
    float width = 58.0*density;
    float u = d / (width * (d>0.0?0.85:1.5));
    float lens = exp(-u*u);
    float energy = sin(clamp(time,0.0,1.0)*3.14159265);
    float2 shift = n*34.0*density*lens*energy;
    float2 q = clamp(p-shift,float2(0.5),max(extent-float2(0.5),float2(0.5)));
    half4 c = content.eval(q);
    half4 cr = content.eval(clamp(q+shift*0.10,float2(0.5),max(extent-float2(0.5),float2(0.5))));
    half4 cb = content.eval(clamp(q-shift*0.10,float2(0.5),max(extent-float2(0.5),float2(0.5))));
    c = half4(cr.r,c.g,cb.b,c.a);
    float edge = d/(7.0*density);
    float rim = exp(-edge*edge)*0.35*energy;
    c.rgb = mix(c.rgb, half3(0.63,0.82,1.0)*c.a, half(rim));
    return c * half(1.0-smoothstep(-18.0*density,18.0*density,d));
}
"""

@Composable
internal fun brushWaveModifier(progress: () -> Float, anchor: () -> Offset?, useShader: Boolean, tint: Color): Modifier {
    val shader = remember(useShader) {
        if (useShader) runCatching { RuntimeShader(WAVE_SHADER) }.getOrNull() else null
    }
    // Clip fallback also masks a failed RenderEffect creation. At endpoints the
    // layer is drawn normally; the shader is never applied to an invalid size.
    return Modifier.graphicsLayer {
        val p = progress().takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val point = anchor() ?: Offset(size.width * .5f, size.height * .92f)
        val x = point.x.takeIf { it.isFinite() }?.coerceIn(0f, size.width.coerceAtLeast(0f)) ?: 0f
        val y = point.y.takeIf { it.isFinite() }?.coerceIn(0f, size.height.coerceAtLeast(0f)) ?: 0f
        val far = hypot(max(x, size.width - x), max(y, size.height - y))
        renderEffect = if (shader != null && p in .001f..0.999f && size.width > 0 && size.height > 0 && far.isFinite()) {
            runCatching {
                shader.setFloatUniform("extent", size.width, size.height)
                shader.setFloatUniform("origin", x, y)
                shader.setFloatUniform("radius", (far + 85f * density) * p)
                shader.setFloatUniform("time", p)
                shader.setFloatUniform("density", density)
                RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
            }.getOrNull()
        } else null
    }.drawWithContent {
        val p = progress().takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (p <= 0f || size.width <= 0f || size.height <= 0f) return@drawWithContent
        if (p >= .999f) { drawContent(); return@drawWithContent }
        val raw = anchor() ?: Offset(size.width * .5f, size.height * .92f)
        val center = Offset(raw.x.takeIf { it.isFinite() }?.coerceIn(0f, size.width) ?: size.width/2,
            raw.y.takeIf { it.isFinite() }?.coerceIn(0f,size.height) ?: size.height/2)
        val maxRadius = hypot(max(center.x, size.width-center.x), max(center.y,size.height-center.y))
        val radius = (maxRadius + 85f * density) * p
        val swell = 11f * density * sin(PI * p).toFloat()
        val contour = Path().apply {
            for (i in 0..96) {
                val a = 2.0 * PI * i / 96
                val r = (radius - swell * (.62*sin(2*a+p*7) + .38*sin(3*a-p*9+1.7))).toFloat().coerceAtLeast(0f)
                val x = center.x + r * cos(a).toFloat()
                val y = center.y + r * sin(a).toFloat()
                if (i==0) moveTo(x,y) else lineTo(x,y)
            }
            close()
        }
        // Use a small extra transparent border for the shader's feathered rim.
        clipPath(contour) { this@drawWithContent.drawContent() }
        drawPath(contour, tint.copy(alpha = (.44f * sin(PI*p).toFloat()).coerceIn(0f,1f)),
            style = Stroke(width = 2f*density))
    }
}
