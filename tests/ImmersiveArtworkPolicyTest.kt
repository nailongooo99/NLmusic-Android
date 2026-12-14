package com.apple.android.music

import kotlin.math.abs

/** CPU-only tests: never claim these verify Android rendering or gesture dispatch. */
fun main() {
    val p=ImmersiveArtworkPolicy
    fun checkColor(argb: Int): ImmersiveArtworkPolicy.Palette {
        val palette=p.extract(IntArray(4096){argb},64,64)
        check(p.luminance(palette.middle)<.13)
        check(p.luminance(palette.bottom)<p.luminance(palette.middle))
        check(1.05/(p.luminance(palette.middle)+.05)>4.5)
        val alpha=p.inkAlpha(palette,.48f,4.5)
        check(alpha in .48f..1f)
        for(bg in listOf(palette.middle,palette.bottom,palette.secondary)) {
            fun ch(shift:Int):Int { val c=bg ushr shift and 255; return kotlin.math.round(c+(255-c)*alpha).toInt() }
            val fg=(255 shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            check((p.luminance(fg)+.05)/(p.luminance(bg)+.05)>=4.49)
        }
        return palette
    }
    fun red(c:Int)=c ushr 16 and 255
    fun blue(c:Int)=c and 255
    val cold=checkColor(0xff587693.toInt());check(blue(cold.middle)>red(cold.middle))
    val copper=checkColor(0xffaa6951.toInt());check(red(copper.middle)>blue(copper.middle))
    val white=checkColor(0xffffffff.toInt());check(white.lightTop)
    val black=checkColor(0xff000000.toInt());check(!black.lightTop)
    checkColor(0xffff0000.toInt());checkColor(0xff00ff00.toInt());checkColor(0xff0000ff.toInt())
    val snow=p.extract(IntArray(4096){if(it/64<42)0xfff4f7fa.toInt() else 0xff6d94b0.toInt()},64,64)
    check(snow.lightTop && blue(snow.middle)>red(snow.middle))
    check(p.extract(IntArray(4){0},2,2)==p.fallback)
    check(p.extract(IntArray(4),0,2)==p.fallback)
    check(p.extract(IntArray(4),3,2)==p.fallback)
    check(p.fade(-1f)==1f && p.fade(0f)==1f && p.fade(1f)==0f && p.fade(2f)==0f)
    check(abs(p.fade(.5f)-.5f)<1e-5)
    val fades=(0..1000).map { p.fade(it/1000f) }
    check(fades.zipWithNext().all { (a,b)->a>=b && b in 0f..1f })
    check(fades[0]-fades[1]<.00001 && fades[999]-fades[1000]<.00001)
    val ranges=listOf(ImmersiveArtworkPolicy.Range(-20,10),ImmersiveArtworkPolicy.Range(9,20),
        ImmersiveArtworkPolicy.Range(21,30),ImmersiveArtworkPolicy.Range(29,130),
        ImmersiveArtworkPolicy.Range(44,40),ImmersiveArtworkPolicy.Range(180,200))
    check(p.merge(ranges,100)==listOf(ImmersiveArtworkPolicy.Range(0,20),ImmersiveArtworkPolicy.Range(21,100)))
    check(p.merge(ranges,0).isEmpty())
    check(p.fraction(3f,100f,3f,false)==0f && p.fraction(97f,100f,3f,false)==1f)
    check(p.fraction(3f,100f,3f,true)==1f && p.fraction(97f,100f,3f,true)==0f)
    check(p.fraction(50f,100f,3f,false)==.5f && p.fraction(50f,0f,3f,false)==0f)
    check(p.fraction(Float.NaN,100f,3f,false)==0f)
    check(p.beamAlpha(0f,0f)==0 && p.beamAlpha(1f,0f)==0 && p.beamAlpha(.8f,1f)==0)
    check(p.beamAlpha(.8f,0f)>p.beamAlpha(.8f,.4f))
    for(i in 0..64)for(j in 0..64)check(p.beamAlpha(i/64f,j/32f-1) in 0..255)
    println("PASS immersive palette, extreme artwork, fade endpoints/monotonicity, chorus normalization, RTL seek geometry, beam boundaries")
}
