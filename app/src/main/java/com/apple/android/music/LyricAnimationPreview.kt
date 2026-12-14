package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.data.LyricSubline
import com.github.mytv.music.data.Song
import com.github.mytv.music.ui.player.stage.*
import io.github.neoruaa.glasmio.core.LocalGlassColors

/** A frozen real-renderer sample, adapted from myMusic StagePreview. No player or network. */
@Composable
internal fun LyricAnimationPreview(prefs: PlayerLyricPreferences) {
    val context = LocalContext.current
    StageDevice.resolve(context)
    val mode = remember(prefs.animation) { LyricVisualizers.byId(prefs.animation.upstreamId) }
    val colors = stageColors(MaterialTheme.colorScheme,
        listOf(Color(0xff354465), Color(0xff915b80), Color(0xff356c76), Color(0xffd9a789)))
    val song = remember { Song("示例歌曲", "NLmusic", "") }
    val lines = remember { listOf(
        StageLine(0, 0, 4000, "晚风轻轻吹过", emptyList(), "", ""),
        StageLine(1, 4500, 8500, "沿着河流回家", emptyList(), "", ""),
        StageLine(2, 9000, 13000, "星光落在肩上", emptyList(), "", "")
    ) }
    val insets = remember { StageInsets() }
    val clock = remember(mode) { StageClock().apply { publish(6500L, 2500000000L, 0f) } }
    val index = remember { mutableIntStateOf(1) }
    val paused = remember { mutableStateOf(true) }
    val raw = prefs.stageSettings[mode.id].orEmpty()
    val settings = remember(mode, raw) { SettingValues(mode.settings, raw) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp))
        .background(Brush.linearGradient(listOf(Color(0xff28334e), Color(0xff735771), Color(0xff29545e))))) {
        if (prefs.animation == LyricAnimation.CLASSIC) {
            Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.Center) {
                Text(lines[0].text, color = Color.White.copy(alpha = .45f), fontSize = 17.sp)
                Text(lines[1].text, color = Color.White, fontSize = 24.sp)
                Text(lines[2].text, color = Color.White.copy(alpha = .45f), fontSize = 17.sp)
            }
        } else {
            val display = remember(maxWidth, maxHeight) { StageDisplay(16f, true, false, maxWidth > maxHeight, insets) }
            val ctx = remember(mode, settings, display, colors) {
                LyricStageContext(lines, song, stableHash(mode.id), clock, index, paused, colors, display,
                    settings, null, LyricSubline.Translation)
            }
            val backdrop = remember { StageBackdrop(true) {} }
            CompositionLocalProvider(LocalStageBackdrop provides backdrop) {
                if (!mode.hostBackground) mode.Background(ctx, Modifier.matchParentSize())
                mode.Stage(ctx, Modifier.fillMaxSize())
                if (mode.hostSubtitles) HostSubtitle(ctx, mode)
            }
        }
        Text("静态预览 · ${prefs.animation.label}", modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
            .background(Color.Black.copy(alpha = .45f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
            color = Color.White, fontSize = 10.sp)
    }
}
