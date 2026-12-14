package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout

@Composable
internal fun ImmersiveQueueDialog(onClose: () -> Unit, palette: ImmersiveArtworkPolicy.Palette,
                                  content: @Composable () -> Unit) {
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        ApplyDialogRefreshRate()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().clickable(indication=null,interactionSource=remember { MutableInteractionSource() },onClick=onClose))
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(maxHeight*.77f)
                .clip(RoundedCornerShape(topStart=28.dp,topEnd=28.dp)).background(Color(palette.bottom))
                .clickable(indication=null,interactionSource=remember { MutableInteractionSource() }) { }
                .navigationBarsPadding().padding(horizontal=20.dp,vertical=12.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("播放队列",Modifier.weight(1f),color=Color.White,fontSize=20.sp,fontWeight=FontWeight.SemiBold)
                    Box(Modifier.size(48.dp).clickable(onClick=onClose),contentAlignment=Alignment.Center) {
                        AppIcon("xmark","关闭播放队列",tint=Color.White,size=20.dp)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    CompositionLocalProvider(LocalLyricInk provides Color.White,
                        LocalBrushControlColors provides brushColorsFor(Color(palette.bottom))) { content() }
                }
            }
        }
    }
}

@Composable
internal fun ImmersiveCommentsDialog(song: MusicTrack, onClose: () -> Unit) {
    var hot by remember(song.platform,song.id) { mutableStateOf(true) }
    var page by remember(song.platform,song.id,hot) { mutableIntStateOf(1) }
    var retry by remember(song.platform,song.id,hot,page) { mutableIntStateOf(0) }
    var rows by remember(song.platform,song.id,hot) { mutableStateOf(emptyList<SongComment>()) }
    var data by remember(song.platform,song.id,hot) { mutableStateOf<CommentPage?>(null) }
    var loading by remember(song.platform,song.id,hot,page,retry) { mutableStateOf(true) }
    var failure by remember(song.platform,song.id,hot,page,retry) { mutableStateOf(false) }
    LaunchedEffect(song.platform,song.id,hot,page,retry) {
        loading=true; failure=false
        try {
            val next=withTimeout(20_000L) { MusicDetailApi.comments(song,hot,page,if(page==1)null else data?.nextCursor) }
            rows=(if(page==1) next.items else rows+next.items).distinctBy { it.id }
            data=next
        } catch(e:kotlinx.coroutines.TimeoutCancellationException) { failure=true }
        catch(c:CancellationException) { throw c }
        catch(_:Exception) { failure=true }
        finally { loading=false }
    }
    AppAlertDialog(onDismissRequest=onClose,title="歌曲评论",message=song.title) {
        AppSegmentedControl(items=listOf(true to "热门",false to "最新"),selected=hot,onSelected={hot=it},modifier=Modifier.fillMaxWidth())
        data?.total?.takeIf { it>0 }?.let { Text("${it} 条",style=AppTypography.caption1) }
        if(rows.isNotEmpty()) LazyColumn(Modifier.fillMaxWidth().heightIn(min=100.dp,max=300.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            items(rows,key={it.id}) { comment ->
                Column(Modifier.fillMaxWidth()) {
                    Text(comment.author.ifBlank { "匿名用户" },fontWeight=FontWeight.SemiBold,style=AppTypography.subheadline)
                    Text(comment.text,style=AppTypography.body)
                    Text(listOf(comment.time,"赞 ${comment.likes}").filter { it.isNotBlank() }.joinToString(" · "),style=AppTypography.caption2)
                }
            }
        }
        if(loading) Text("正在加载评论…",style=AppTypography.subheadline)
        else if(failure) AppButton(onClick={retry++},modifier=Modifier.fillMaxWidth()){Text("加载失败，点击重试")}
        else if(rows.isEmpty()) Text("暂无评论",style=AppTypography.subheadline)
        if(!loading && !failure && data?.hasMore==true) AppButton(onClick={page++},modifier=Modifier.fillMaxWidth()){Text("加载更多")}
        AppButton(onClick=onClose,modifier=Modifier.fillMaxWidth()){Text("关闭")}
    }
}
