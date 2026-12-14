package com.apple.android.music

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

private val seekBeamMask by lazy {
    val w=128; val h=64
    val pixels=IntArray(w*h) { i ->
        val a=ImmersiveArtworkPolicy.beamAlpha((i%w)/(w-1f),(i/w)/(h-1f)*2-1)
        (a shl 24) or 0x00ffffff
    }
    Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888).asImageBitmap()
}
private fun seekTime(ms: Int): String {
    val sec=ms.coerceAtLeast(0)/1000
    return if(sec>=3600) "%d:%02d:%02d".format(sec/3600,sec/60%60,sec%60) else "%d:%02d".format(sec/60,sec%60)
}

@Composable
internal fun ImmersiveSeekControls(player: AudioPlayer, palette: ImmersiveArtworkPolicy.Palette,
                                   settings: Preferences, onSource: () -> Unit,
                                    compact: Boolean = false, foreground: Color = Color.White,
                                    displaySong: MusicTrack? = null, active: Boolean = true, showQuality: Boolean = true) {
    val originKey=player.queueOriginTrack?.libraryKey
    val current=active && (displaySong==null || player.queueOriginTrack?.sameSong(displaySong)==true)
    val song=player.track.takeIf { current }
    val identity=remember(song?.id,song?.platform,song?.playableUri) { Triple(song?.platform,song?.id,song?.playableUri) }
    val context=LocalContext.current.applicationContext
    var segments by remember(identity) { mutableStateOf(emptyList<ChorusSegment>()) }
    LaunchedEffect(identity,settings.immersiveChorus,current) {
        segments=emptyList()
        if(song!=null && settings.immersiveChorus) segments=withTimeoutOrNull(5000L) {
            try { CurrentMusicServices.chorus(context,song) }
            catch(c: CancellationException) { throw c }
            catch(_: Exception) { emptyList() }
        }.orEmpty()
    }
    val duration=if(current) player.duration.coerceAtLeast(0) else 0
    val enabled=current && song!=null && duration>0 && player.canSeekCurrent() && !MusicRuntime.resolving
    val merged=remember(segments,duration,settings.immersiveChorus) {
        if(!settings.immersiveChorus) emptyList() else ImmersiveArtworkPolicy.merge(segments.map {
            ImmersiveArtworkPolicy.Range(it.startMs,it.endMs)
        },duration.toLong())
    }
    var pending by remember(identity,originKey,duration,enabled) { mutableStateOf<Float?>(null) }
    val position=pending?.let { (it*duration).roundToInt() } ?: player.position.coerceIn(0,duration.coerceAtLeast(0))
    val fraction=if(enabled) (position.toFloat()/duration).coerceIn(0f,1f) else 0f
    val inChorus=merged.any { position.toLong() in it.start until it.end }
    val motion=LocalPageMotionAllowed.current
    val darkInk=foreground.luminance()<.45f
    val gold=if(darkInk) Color(0xff805609) else Color(0xffe9c77d)
    val ink=animateColorAsState(if(inChorus) gold else if(darkInk) foreground else Color(palette.accent),tween(if(motion) 280 else 0),label="seek tint")
    val strokeDp=animateDpAsState(if(pending!=null) 6.dp else 4.dp,tween(if(motion) 100 else 0),label="seek thickness")
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    val feedback=rememberTapFeedback()
    // Capture the actual source and origin of this gesture. Never commit a late
    // pointer release to a newly promoted media item or a replacement source.
    val seek: (Float) -> Boolean = { f ->
        val actual=player.track
        if(ImmersiveInteractionPolicy.canCommitSeek(enabled,player.canSeekCurrent(),MusicRuntime.resolving,
                originKey,player.queueOriginTrack?.libraryKey,identity,
                Triple(actual?.platform,actual?.id,actual?.playableUri),duration,player.duration)) {
            player.seekTo((f.coerceIn(0f,1f)*duration).roundToInt())
            true
        } else false
    }
    val quality=remember(song?.extra) { runCatching {
        val raw=org.json.JSONObject(song?.extra.orEmpty()).optString("nlmusicActualQuality")
        AudioQualityPolicy.normalize(raw).takeUnless { it == "highest" }?.let { AudioQualityPolicy.labels[it] }
    }.getOrNull() ?: "音质" }
    val timeStyle=TextStyle(fontSize=12.sp,fontFeatureSettings="tnum")
    val timeInk=remember(palette,settings.immersiveHighContrast,foreground) { foreground.copy(alpha=
        if(darkInk || settings.immersiveHighContrast) 1f else ImmersiveArtworkPolicy.inkAlpha(palette,.76f,4.5)) }
    val glow=settings.immersiveSeekGlow
    val playing=player.playing
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(48.dp)
            .semantics {
                contentDescription="播放进度"
                stateDescription="${seekTime(position)} / ${seekTime(duration)}"
                progressBarRangeInfo=ProgressBarRangeInfo(fraction,0f..1f)
                if(enabled) setProgress { seek(it) } else disabled()
            }
            .pointerInput(identity,originKey,duration,enabled,rtl) {
                if(!enabled) return@pointerInput
                awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false)
                    if(down.isConsumed) return@awaitEachGesture
                    fun ratio(x:Float)=ImmersiveArtworkPolicy.fraction(x,size.width.toFloat(),3.dp.toPx(),rtl)
                    var horizontal=false
                    try {
                        while(true) {
                            val event=awaitPointerEvent()
                            val change=event.changes.firstOrNull { it.id==down.id } ?: break
                            if(change.isConsumed) break
                            val dx=kotlin.math.abs(change.position.x-down.position.x)
                            val dy=kotlin.math.abs(change.position.y-down.position.y)
                            if(!horizontal) {
                                val direction=ImmersiveInteractionPolicy.dragDirection(dx,dy,viewConfiguration.touchSlop)
                                if(direction==ImmersiveInteractionPolicy.Drag.VERTICAL) break
                                horizontal=direction==ImmersiveInteractionPolicy.Drag.HORIZONTAL
                            }
                            if(!change.pressed) {
                                if(change.previousPressed) { seek(ratio(change.position.x)); change.consume() }
                                break
                            }
                            if(horizontal) {
                                pending=ratio(change.position.x)
                                change.consume()
                            }
                        }
                    } finally { pending=null }
                }
            }) {
            val inset=3.dp.toPx(); val w=(size.width-2*inset).coerceAtLeast(0f)
            if(w<=0) return@Canvas
            val y=size.height/2; val stroke=strokeDp.value.toPx(); val end=inset+w*fraction
            withTransform({ if(rtl) scale(-1f,1f,pivot=Offset(size.width/2,y)) }) {
                clipRect(0f,0f,size.width,size.height) {
                    drawLine(foreground.copy(alpha=.28f),Offset(inset,y),Offset(inset+w,y),stroke,StrokeCap.Round)
                    if(enabled) merged.forEach { r ->
                        drawLine(gold.copy(alpha=.74f),Offset(inset+w*(r.start.toDouble()/duration).toFloat(),y),
                            Offset(inset+w*(r.end.toDouble()/duration).toFloat(),y),stroke,StrokeCap.Round)
                    }
                    if(enabled && fraction>0) {
                        if(glow) {
                            val len=minOf(68.dp.toPx(),w)*minOf(1f,(end-inset)/20.dp.toPx())
                            if(len>1f) drawImage(seekBeamMask,dstOffset=IntOffset((end-len).roundToInt(),(y-19.dp.toPx()).roundToInt()),
                                dstSize=IntSize(len.roundToInt().coerceAtLeast(1),(38.dp.toPx()).roundToInt().coerceAtLeast(1)),
                                alpha=if(playing || pending!=null) .9f else .42f,colorFilter=ColorFilter.tint(ink.value))
                        }
                        drawLine(Brush.horizontalGradient(listOf(ink.value,foreground),startX=inset,endX=end.coerceAtLeast(inset+1f)),
                            Offset(inset,y),Offset(end,y),stroke,StrokeCap.Round)
                        if(glow) drawLine(foreground,Offset(maxOf(inset,end-5.dp.toPx()),y),Offset(end,y),stroke,StrokeCap.Round)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(seekTime(position),Modifier.weight(1f),color=timeInk,style=timeStyle,maxLines=1)
            if(showQuality) Box(Modifier.heightIn(min=48.dp).widthIn(min=if(compact) 48.dp else 64.dp)
                .clickable(enabled=current) { feedback(); onSource() },contentAlignment=Alignment.Center) {
                Text(if(player.buffering) "音质" else quality,color=timeInk,style=timeStyle,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            Text(if(settings.immersiveRemaining) "−${seekTime((duration-position).coerceAtLeast(0))}" else seekTime(duration),
                Modifier.weight(1f),color=timeInk,style=timeStyle,textAlign=androidx.compose.ui.text.style.TextAlign.End,maxLines=1)
        }
    }
}
