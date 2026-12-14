package com.apple.android.music

import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable

/** New portrait surface only. Audio, lyric, source and queue ownership stays with FullPlayerContent. */
@Composable
internal fun ImmersivePlayerScreen(
    player: AudioPlayer, user: UserData, song: MusicTrack, previewBitmap: Bitmap?,
    palette: ImmersiveArtworkPolicy.Palette,
    artworkTransitionActive: Boolean, onArtworkBoundsChanged: (Rect?) -> Unit,
    onDismiss: () -> Unit, onArtist: () -> Unit, onLyrics: () -> Unit,
    onSleep: () -> Unit, onSource: () -> Unit, onDesktop: () -> Unit,
    onLyricSettings: () -> Unit, onPureLyrics: () -> Unit,
    parentModal: Boolean, queueContent: @Composable () -> Unit,
    lyrics: @Composable (Modifier) -> Unit,
) {
    val context=LocalContext.current
    val settings=user.settings
    var more by remember { mutableStateOf(false) }
    var comments by remember(song.platform,song.id) { mutableStateOf(false) }
    var effects by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(false) }
    var titleInfo by remember(song.platform,song.id) { mutableStateOf(false) }
    val canComment=song.platform!=Platform.QISHUI && !song.playableUri.startsWith("content://")
    val canEffects=player.track?.platform in setOf(Platform.NETEASE,Platform.KUGOU)
    val modal=more || comments || effects || queue || titleInfo || parentModal
    val motion=LocalPageMotionAllowed.current && android.animation.ValueAnimator.areAnimatorsEnabled() && !modal
    val dismiss by rememberUpdatedState(onDismiss)
    val openLyrics by rememberUpdatedState(onLyrics)
    val secondaryText=remember(palette,settings.immersiveHighContrast) {
        Color.White.copy(alpha=ImmersiveArtworkPolicy.inkAlpha(palette,if(settings.immersiveHighContrast).88f else .72f,4.5))
    }
    val controlTint=remember(palette,settings.immersiveHighContrast) {
        Color.White.copy(alpha=ImmersiveArtworkPolicy.inkAlpha(palette,if(settings.immersiveHighContrast).90f else .68f,if(settings.immersiveHighContrast)4.5 else 3.0))
    }
    val topInk=if(palette.lightTop) Color(0xff18212b) else Color.White
    val dragOffset=remember { mutableFloatStateOf(0f) }
    val scope=rememberCoroutineScope()
    var rebound by remember { mutableStateOf<Job?>(null) }
    val reboundNow by rememberUpdatedState {
        rebound?.cancel()
        if(motion) rebound=scope.launch {
            Animatable(dragOffset.floatValue).animateTo(0f,tween(220)) { dragOffset.floatValue=value }
        } else dragOffset.floatValue=0f
    }
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { translationY=dragOffset.floatValue }) {
        val width=maxWidth; val height=maxHeight
        val density=LocalDensity.current
        val inset=if(width<360.dp) 20.dp else 34.dp
        val artHeight=minOf(width*1.55f,height*.72f)
        var boundary by remember(width,height) { mutableStateOf(height*.55f) }
        val fadeEnd=minOf(boundary,artHeight).coerceAtLeast(1.dp)
        val requestPx=with(density) { width.toPx().toInt().coerceIn(960,1600) }
        val hd=rememberArtworkBitmap(song.cover,song,thumbnailPx=if(requestPx>1200)1600 else 1200)
        ImmersiveBackdrop(palette,player.playing && MusicRuntime.isForeground && settings.immersiveMotion && !artworkTransitionActive,motion)
        ImmersiveArtwork(hd ?: previewBitmap,artHeight,fadeEnd,artworkTransitionActive,onArtworkBoundsChanged,motion=motion)
        // Local top protection only. Never veil the full-resolution picture to force one bar colour.
        Box(Modifier.fillMaxWidth().height(120.dp).background(Brush.verticalGradient(listOf(
            (if(palette.lightTop) Color.White else Color.Black).copy(alpha=.25f),Color.Transparent))))
        // Direction locks to the user's first meaningful movement. The seek and lyric controls are siblings.
        Box(Modifier.fillMaxWidth().height(fadeEnd).pointerInput(song.platform,song.id) {
            var dx=0f; var dy=0f; var direction=0
            detectDragGestures(onDragStart={ rebound?.cancel(); dx=0f;dy=0f;direction=0 },
                onDragCancel={dx=0f;dy=0f;reboundNow()},onDragEnd={
                if(direction==2 && dy>minOf(128.dp.toPx(),size.height*.28f)) dismiss()
                else { reboundNow(); if(direction==1 && abs(dx)>64.dp.toPx()) openLyrics() }
            }) { change, drag ->
                dx+=drag.x;dy+=drag.y
                if(direction==0 && maxOf(abs(dx),abs(dy))>12.dp.toPx()) direction=if(abs(dx)>abs(dy)) 1 else 2
                if(direction==2) dragOffset.floatValue=dy.coerceAtLeast(0f)*.85f
                if(direction!=0) change.consume()
            }
        })
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(horizontal=inset),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            ImmersiveAction("chevron.down","收起播放器",topInk,24.dp,onClick=onDismiss)
            ImmersiveAction("square.and.arrow.up","分享歌曲",topInk,24.dp,onClick={
                val share=Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT,"${song.title} — ${song.artist}")
                runCatching { context.startActivity(Intent.createChooser(share,"分享歌曲")) }
                    .onFailure { Toast.makeText(context,"无法打开分享面板",Toast.LENGTH_SHORT).show() }
            })
        }
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max=600.dp).fillMaxWidth().onGloballyPositioned {
            val y=with(density) { it.positionInParent().y.toDp() }.coerceAtLeast(1.dp)
            if(boundary!=y) boundary=y
        }.navigationBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal=inset),
            horizontalAlignment=Alignment.CenterHorizontally) {
            Column(Modifier.fillMaxWidth()) {
                Text(song.title.ifBlank { "未知歌曲" },Modifier.fillMaxWidth().clickable { titleInfo=true },
                    color=Color.White,fontSize=27.sp,fontWeight=FontWeight.Bold,lineHeight=32.sp,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(song.artist.ifBlank { "未知歌手" },Modifier.fillMaxWidth().heightIn(min=26.dp).clickable(onClick=onArtist),
                    color=secondaryText,fontSize=18.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(4.dp))
            lyrics(Modifier.fillMaxWidth().height(if(settings.immersiveThreeLines) 78.dp else 54.dp))
            Spacer(Modifier.height(if(height>=740.dp) 9.dp else 3.dp))
            val favoriteSong=player.queueOriginTrack ?: song
            val favorite=user.isFavorite(favoriteSong)
            val secondary=controlTint
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                ImmersiveAction(if(favorite) "heart.fill" else "heart",if(favorite) "取消收藏" else "收藏",
                    if(favorite) Color(0xffff6b83) else secondary,24.dp,Modifier.weight(1f),onClick={user.addFavorite(favoriteSong)})
                ImmersiveAction("bubble.left",if(canComment) "歌曲评论" else "当前音源不支持评论",secondary,24.dp,
                    Modifier.weight(1f),enabled=canComment,onClick={comments=true})
                ImmersiveAction("timer",if(player.sleepDeadline>0L) "睡眠定时已开启" else "睡眠定时",
                    if(player.sleepDeadline>0L) Color(0xffe9c77d) else secondary,24.dp,Modifier.weight(1f),onClick=onSleep)
                ImmersiveAction("waveform",if(canEffects) "音效" else "音源优选",secondary,24.dp,Modifier.weight(1f),
                    onClick={if(canEffects) effects=true else onSource()})
                ImmersiveAction("ellipsis","更多操作",secondary,24.dp,Modifier.weight(1f),onClick={more=true})
            }
            Spacer(Modifier.height(if(height>=740.dp) 4.dp else 0.dp))
            ImmersiveSeekControls(player,palette,settings,onSource)
            Row(Modifier.fillMaxWidth().height(64.dp),verticalAlignment=Alignment.CenterVertically) {
                ImmersiveAction(player.mode.symbol,"${player.mode.label}，点击切换",secondary,25.dp,Modifier.weight(1f),
                    onClick={val modes=PlaybackMode.entries;val next=modes[(player.mode.ordinal+1)%modes.size]
                        player.setMode(next);Toast.makeText(context,next.label,Toast.LENGTH_SHORT).show()})
                ImmersiveAction("backward.fill","上一曲",Color.White,31.dp,Modifier.weight(1f),onClick={player.skip(-1)})
                ImmersiveAction(if(player.playing) "pause.fill" else "play.fill",if(player.playing) "暂停" else "播放",
                    Color.White,39.dp,Modifier.weight(1f),slot=64.dp,onClick=player::toggle)
                ImmersiveAction("forward.fill","下一曲",Color.White,31.dp,Modifier.weight(1f),onClick={player.skip(1)})
                ImmersiveAction("music.note.list","播放队列",secondary,25.dp,Modifier.weight(1f),onClick={queue=true})
            }
            val current=player.track
            val attribution=if(current?.playableUri?.startsWith("content://")==true) "本地音乐" else (current?.platform ?: song.platform).title
            Text(if(player.buffering) "正在缓冲…" else player.message.ifBlank { attribution },
                color=secondaryText,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                modifier=Modifier.padding(vertical=3.dp))
        }
    }
    if(queue) ImmersiveQueueDialog(onClose={queue=false},palette=palette,content=queueContent)
    if(comments) ImmersiveCommentsDialog(song){comments=false}
    if(effects) VendorEffectsDialog { effects=false }
    if(titleInfo) AppAlertDialog(onDismissRequest={titleInfo=false},title=song.title,
        message=listOf(song.artist,song.albumName,song.platform.title).filter { it.isNotBlank() }.joinToString(" · ")) {
        AppButton(onClick={titleInfo=false}) { Text("完成") }
    }
    if(more) AppAlertDialog(onDismissRequest={more=false},title="更多播放选项") {
        PlayerSourceSpeedRow(player,emptyBackdrop(),user,showFavorite=false,onSource={more=false;onSource()})
        AppButton(onClick={more=false;onLyrics()},modifier=Modifier.fillMaxWidth()){Text("完整歌词")}
        AppButton(onClick={more=false;onPureLyrics()},modifier=Modifier.fillMaxWidth()){Text("纯净歌词")}
        AppButton(onClick={more=false;onDesktop()},modifier=Modifier.fillMaxWidth()){Text("桌面歌词")}
        AppButton(onClick={more=false;onLyricSettings()},modifier=Modifier.fillMaxWidth()){Text("歌词设置")}
        AppButton(onClick={more=false;user.updateSettings(user.settings.copy(immersivePlayer=false))},modifier=Modifier.fillMaxWidth()){Text("切换为经典播放器")}
    }
}

@Composable
private fun ImmersiveAction(symbol:String,label:String,tint:Color,iconSize:Dp,modifier:Modifier=Modifier,
                            slot:Dp=48.dp,enabled:Boolean=true,onClick:()->Unit) {
    val source=remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) .92f else 1f,tween(if(LocalPageMotionAllowed.current)120 else 0),label="player tap")
    val feedback=rememberTapFeedback()
    Box(modifier.height(slot).widthIn(min=48.dp).clickable(interactionSource=source,indication=null,
        enabled=enabled,role=Role.Button,onClick={feedback();onClick()}),contentAlignment=Alignment.Center) {
        SfIcon(symbol,label,modifier=Modifier.graphicsLayer { scaleX=scale;scaleY=scale },tint=if(enabled)tint else tint.copy(alpha=.38f),size=iconSize)
    }
}
