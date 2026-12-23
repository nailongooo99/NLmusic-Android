package com.apple.android.music

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

private val paletteCache = object : LinkedHashMap<String, ImmersiveArtworkPolicy.Palette>(32,.75f,true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImmersiveArtworkPolicy.Palette>?) = size > 32
}

@Composable
internal fun rememberImmersivePalette(bitmap: Bitmap?, identity: String, enabled: Boolean): ImmersiveArtworkPolicy.Palette {
    val cacheKey = remember(identity, bitmap) { "$identity:${bitmap?.let { System.identityHashCode(it) }}" }
    var palette by remember(cacheKey) { mutableStateOf(synchronized(paletteCache) { paletteCache[cacheKey] } ?: ImmersiveArtworkPolicy.fallback) }
    LaunchedEffect(cacheKey, bitmap) {
        if (bitmap == null || bitmap.isRecycled) return@LaunchedEffect
        val cached = synchronized(paletteCache) { paletteCache[cacheKey] }
        val extracted = cached ?: withContext(Dispatchers.Default) {
            runCatching {
                val small = Bitmap.createScaledBitmap(bitmap, 64, 64, true)
                val readable = if (small.config == Bitmap.Config.HARDWARE) (small.copy(Bitmap.Config.ARGB_8888,false) ?: return@runCatching ImmersiveArtworkPolicy.fallback) else small
                try {
                    val pixels = IntArray(64*64)
                    readable.getPixels(pixels,0,64,0,0,64,64)
                    ImmersiveArtworkPolicy.extract(pixels,64,64)
                } finally {
                    if (readable !== small && readable !== bitmap) readable.recycle()
                    if (small !== bitmap) small.recycle()
                }
            }.getOrDefault(ImmersiveArtworkPolicy.fallback)
        }
        synchronized(paletteCache) { paletteCache[cacheKey] = extracted }
        palette = extracted
    }
    return if(enabled) palette else ImmersiveArtworkPolicy.fallback.copy(lightTop=palette.lightTop)
}

@Composable
internal fun ImmersiveBackdrop(palette: ImmersiveArtworkPolicy.Palette, running: Boolean, motion: Boolean) {
    val middle = animateColorAsState(Color(palette.middle),tween(if(motion) 600 else 0),label="immersive middle")
    val bottom = animateColorAsState(Color(palette.bottom),tween(if(motion) 600 else 0),label="immersive bottom")
    val secondary = animateColorAsState(Color(palette.secondary),tween(if(motion) 600 else 0),label="immersive atmosphere")
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running,motion) {
        if(running && motion) while(true) {
            delay(100)
            if(!android.animation.ValueAnimator.areAnimatorsEnabled()) break
            phase.floatValue = (phase.floatValue + .025f) % (2*Math.PI.toFloat())
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(bottom.value,middle.value,middle.value,bottom.value),endY=size.height))
        val t=phase.floatValue
        val radius=maxOf(size.width,size.height)*.72f
        drawCircle(Brush.radialGradient(listOf(secondary.value.copy(alpha=.24f),Color.Transparent),
            center=Offset(size.width*(.12f+.05f*sin(t)),size.height*(.44f+.04f*cos(t))),radius=radius),radius,
            center=Offset(size.width*(.12f+.05f*sin(t)),size.height*(.44f+.04f*cos(t))))
    }
}

/** The mask belongs only to the offscreen image, never to its background or controls. */
@Composable
internal fun ImmersiveArtwork(bitmap: Bitmap?, height: Dp, fadeEnd: Dp, hidden: Boolean,
                              onBounds: (Rect?) -> Unit, modifier: Modifier = Modifier, motion: Boolean = true, conceptMotion: Boolean = false) {
    val scale = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(bitmap, motion, conceptMotion) {
        if (!motion || !conceptMotion) { scale.snapTo(1f); return@LaunchedEffect }
        while (true) {
            scale.animateTo(1.055f, tween(9000))
            scale.animateTo(1f, tween(9000))
        }
    }
    val stops = remember { Array(33) { i -> val x=i/32f; x to Color.White.copy(alpha=ImmersiveArtworkPolicy.fade(x)) } }
    Box(modifier.fillMaxWidth().height(height).onGloballyPositioned { onBounds(it.boundsInRoot()) }
        .graphicsLayer { compositingStrategy=CompositingStrategy.Offscreen; alpha=if(hidden) 0f else 1f }
        .drawWithCache {
            val end = fadeEnd.toPx().coerceIn(1f,size.height.coerceAtLeast(1f))
            val mask = Brush.verticalGradient(*stops,startY=end*.48f,endY=end)
            onDrawWithContent { drawContent(); drawRect(mask,blendMode=BlendMode.DstIn) }
        }) {
        androidx.compose.animation.Crossfade(targetState=bitmap,modifier=Modifier.fillMaxSize(),
            animationSpec=tween(if(motion) 360 else 0),label="artwork crossfade") { art ->
            val image=remember(art) { art?.asImageBitmap() }
            if(image!=null) Image(image,contentDescription=null,modifier=Modifier.fillMaxSize().graphicsLayer { scaleX=scale.value; scaleY=scale.value },contentScale=ContentScale.Crop)
            else Box(Modifier.fillMaxSize(),contentAlignment=androidx.compose.ui.Alignment.Center) {
                io.github.neoruaa.glasmio.icons.SfIcon("music.note",null,tint=Color.White.copy(alpha=.2f),size=64.dp)
            }
        }
    }
}

@Composable
internal fun ImmersiveArtworkFlight(song: MusicTrack, from: Rect, to: Rect, progress: Float, opening: Boolean) {
    val t=progress.coerceIn(0f,1f)
    val density=androidx.compose.ui.platform.LocalDensity.current
    val w=from.width+(to.width-from.width)*t
    val h=from.height+(to.height-from.height)*t
    val x=from.left+(to.left-from.left)*t
    val y=from.top+(to.top-from.top)*t
    val immersive=if(opening)t else 1-t
    val thumbnail=rememberArtworkBitmap(song.cover,song)
    val hd=rememberArtworkBitmap(song.cover,song,thumbnailPx=1200)
    val image=remember(hd,thumbnail) { (hd?:thumbnail)?.asImageBitmap() }
    if(w<=0f || h<=0f) return
    val radius=(14*(1-immersive)).dp
    Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(x.toInt(),y.toInt()) }
        .size(with(density){w.toDp()},with(density){h.toDp()})
        .graphicsLayer { compositingStrategy=CompositingStrategy.Offscreen; clip=true
            shape=androidx.compose.foundation.shape.RoundedCornerShape(radius) }
        .drawWithCache {
            val end=size.height*(1-.24f*immersive)
            val start=end*(1-.52f*immersive)
            val mask=Brush.verticalGradient(*Array(33){i->val f=i/32f;f to Color.White.copy(alpha=1-immersive*(1-ImmersiveArtworkPolicy.fade(f)))},
                startY=start.coerceAtMost(end-.1f),endY=end)
            onDrawWithContent { drawContent(); if(immersive>0f) drawRect(mask,blendMode=BlendMode.DstIn) }
        }) {
        if(image!=null) Image(image,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else Box(Modifier.fillMaxSize().background(Color(0xff343946)))
    }
}
