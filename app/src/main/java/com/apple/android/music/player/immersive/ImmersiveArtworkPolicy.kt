package com.apple.android.music

import kotlin.math.*

/** Pure colour/geometry policy; no Compose, bitmap or playback dependency. */
internal object ImmersiveArtworkPolicy {
    data class Palette(val middle: Int, val bottom: Int, val accent: Int, val secondary: Int,
                       val lightTop: Boolean)
    data class Range(val start: Long, val end: Long)
    private data class Hsl(val h: Float, val s: Float, val l: Float)
    val fallback = Palette(0xff343946.toInt(), 0xff20242c.toInt(), 0xffaabbd3.toInt(),
        0xff465269.toInt(), false)

    fun fade(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return 1f - x * x * (3f - 2f * x)
    }
    private fun hsl(pixel: Int): Hsl {
        val r = (pixel ushr 16 and 255) / 255f
        val g = (pixel ushr 8 and 255) / 255f
        val b = (pixel and 255) / 255f
        val hi = maxOf(r,g,b); val lo = minOf(r,g,b); val d = hi-lo; val l = (hi+lo)/2
        if (d < 0.0001f) return Hsl(0f,0f,l)
        val h = when(hi) { r -> (g-b)/d; g -> (b-r)/d+2; else -> (r-g)/d+4 }
        return Hsl(((h+6)%6)/6, d/(1-abs(2*l-1)), l)
    }
    private fun rgb(h: Float, s: Float, l: Float): Int {
        val a = s * min(l,1-l)
        fun channel(n: Float): Int {
            val k = (n + h*12) % 12
            return ((l-a*max(-1f,minOf(k-3,9-k,1f)))*255).roundToInt().coerceIn(0,255)
        }
        return (255 shl 24) or (channel(0f) shl 16) or (channel(8f) shl 8) or channel(4f)
    }
    private fun linear(v: Int): Double {
        val f = v / 255.0
        return if (f <= .04045) f / 12.92 else ((f + .055) / 1.055).pow(2.4)
    }
    fun luminance(pixel: Int): Double = .2126*linear(pixel ushr 16 and 255) +
        .7152*linear(pixel ushr 8 and 255) + .0722*linear(pixel and 255)
    /** Quantized weighted hue, not global RGB mean. Neutral pixels contribute to lightness,
     * but don't erase an otherwise coherent hue. Lower image gets extra influence. */
    fun extract(pixels: IntArray, width: Int, height: Int): Palette {
        if(width <= 0 || height <= 0 || width.toLong()*height != pixels.size.toLong()) return fallback
        val bins = DoubleArray(24); val sat = DoubleArray(24)
        var weight = 0.0; var chroma = 0.0; var lum = 0.0; var top = 0.0; var topWeight = 0.0
        for (i in pixels.indices) {
            val p = pixels[i]; val alpha = (p ushr 24) / 255.0
            if(alpha < .08) continue
            val y = (i/width+.5)/height
            val h = hsl(p)
            val w = alpha * (1 + if(y > .60) 1.2 else 0.0)
            weight += w; lum += h.l*w
            if(y < .22) { top += luminance(p)*alpha; topWeight += alpha }
            val c = h.s * (1-abs(2*h.l-1))
            if(c < .025) continue
            val bin = (h.h*24).toInt().coerceIn(0,23)
            val cw = w * c
            chroma += cw; bins[bin] += cw; sat[bin] += h.s*cw
        }
        if(weight <= 0) return fallback
        val peak = bins.indices.maxByOrNull { bins[it] + .5*(bins[(it+23)%24]+bins[(it+1)%24]) } ?: 0
        val runner = bins.indices.filter { min(abs(it-peak),24-abs(it-peak)) >= 3 }.maxByOrNull { bins[it] } ?: peak
        val colored = chroma/weight >= .018 && bins[peak] > 0
        fun hue(i:Int) = (i+.5f)/24
        val s = if(colored) (sat[peak]/bins[peak]).toFloat().coerceIn(.12f,.46f) else .035f
        val h = if(colored) hue(peak) else .62f
        val l = (.19f + (lum/weight).toFloat()*.09f).coerceIn(.19f,.28f)
        val h2 = if(colored && bins[runner] > bins[peak]*.24) hue(runner) else h
        return Palette(rgb(h,s,l),rgb(h,s*.8f,l*.57f),rgb(h,(s*.95f).coerceAtMost(.48f),.73f),
            rgb(h2,s*.8f,(l+.07f).coerceAtMost(.31f)), topWeight>0 && top/topWeight>.45)
    }
    /** Minimum white foreground alpha, checked after sRGB compositing. Estimate against
     * the brightest palette tone (more conservative than the actual .24-alpha atmosphere). */
    fun inkAlpha(palette: Palette, preferred: Float, contrast: Double): Float {
        val backgrounds = listOf(palette.middle,palette.bottom,palette.secondary)
        fun ratio(bg: Int, a: Float): Double {
            fun channel(shift: Int): Int { val c = bg ushr shift and 255; return (c+(255-c)*a).roundToInt().coerceIn(0,255) }
            val fg=(255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
            return (luminance(fg)+.05)/(luminance(bg)+.05)
        }
        fun passes(a: Float)=backgrounds.all { ratio(it,a)>=contrast }
        var lo=preferred.coerceIn(0f,1f); var hi=1f
        if(passes(lo)) return lo
        repeat(12) { val mid=(lo+hi)/2; if(passes(mid)) hi=mid else lo=mid }
        return hi
    }
    fun merge(ranges: List<Range>, duration: Long): List<Range> {
        if(duration<=0) return emptyList()
        val result = mutableListOf<Range>()
        for (r in ranges.sortedBy { it.start }) {
            val start = r.start.coerceAtLeast(0); val end = r.end.coerceAtMost(duration)
            if(start>=end || start>=duration) continue
            val last = result.lastOrNull()
            if(last != null && start<=last.end) result[result.lastIndex]=Range(last.start,maxOf(last.end,end))
            else result+=Range(start,end)
        }
        return result
    }
    fun fraction(x: Float, width: Float, inset: Float, rtl: Boolean): Float {
        if(!x.isFinite() || !width.isFinite() || width<=2*inset) return 0f
        val f = ((x-inset)/(width-2*inset)).coerceIn(0f,1f)
        return if(rtl) 1-f else f
    }
    /** Small, reusable beam mask. A narrowing tip and cubic boundary envelope avoid a rectangle. */
    fun beamAlpha(x: Float,y: Float): Int {
        val u=x.coerceIn(0f,1f); val v=abs(y).coerceIn(0f,1f)
        val behind=1-u
        val spread=.055f+.58f*behind
        val falloff=exp(-3.1f*behind*behind-.5f*(v/spread).pow(2))
        val edge=(1-fade(u/.18f))*fade(v)*fade((u-.94f)/.06f)
        return (255*falloff*edge*.75f).roundToInt().coerceIn(0,255)
    }
}
