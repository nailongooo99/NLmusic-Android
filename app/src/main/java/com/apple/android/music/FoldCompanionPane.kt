package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.delay

@Composable
internal fun FoldCompanionPane(player:AudioPlayer,user:UserData,onExpand:()->Unit){
    val song=player.track
    AppCard(Modifier.fillMaxSize()){
        BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)){
            val side=minOf(maxWidth*.70f,maxHeight*.40f,250.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text(androidx.compose.ui.res.stringResource(R.string.ui_now_playing),style=AppTypography.title2)
                if(song==null){InfoNote("选择一首歌曲开始播放")}
                else{
                    Artwork(song.cover,song.platform,song.title,Modifier.size(side.coerceAtLeast(32.dp)))
                    Text(song.title,style=AppTypography.headline,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(song.artist,style=AppTypography.subheadline,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                        AppIconButton(onClick={player.skip(-1)}){AppIcon("backward.fill","上一曲")}
                        AppIconButton(onClick=player::toggle){AppIcon(if(player.playing)"pause.fill" else "play.fill","播放/暂停")}
                        AppIconButton(onClick={player.skip(1)}){AppIcon("forward.fill","下一曲")}
                    }
                    AppButton(onClick=onExpand,modifier=Modifier.fillMaxWidth()){Text("展开播放页")}
                }
            }
        }
    }
}

@Composable
internal fun TabletopClock(ink: androidx.compose.ui.graphics.Color = LocalGlassColors.current.content){
    var time by remember { mutableStateOf(java.time.LocalTime.now()) }
    LaunchedEffect(Unit){while(true){time=java.time.LocalTime.now();delay(1000L)}}
    Column(horizontalAlignment=Alignment.CenterHorizontally){
        Text(time.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")),style=AppTypography.largeTitle,color=ink)
        Text(java.time.LocalDate.now().toString(),style=AppTypography.subheadline,color=ink.copy(alpha=.75f))
    }
}
