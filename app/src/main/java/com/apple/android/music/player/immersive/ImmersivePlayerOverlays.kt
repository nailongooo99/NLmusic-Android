package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
                    Text(androidx.compose.ui.res.stringResource(R.string.ui_play_queue),Modifier.weight(1f),color=Color.White,fontSize=20.sp,fontWeight=FontWeight.SemiBold)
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
