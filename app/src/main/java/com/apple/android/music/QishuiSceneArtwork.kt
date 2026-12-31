package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun QishuiSceneArtwork(mode: QishuiListeningMode) {
    val size = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
    if (mode.cover.isNotBlank()) {
        val hue = Math.floorMod(mode.modeName.hashCode(), 360).toFloat()
        Box(size.background(Brush.linearGradient(listOf(Color.hsv(hue, .57f, .72f),
            Color.hsv((hue + 48f) % 360f, .80f, .40f)))), contentAlignment = Alignment.Center) {
            Artwork(mode.cover, Platform.QISHUI, mode.title, Modifier.fillMaxSize(.70f), edgeToEdge = true)
        }
    } else {
        val colors = listOf(Color(0xFF456C77), Color(0xFF725D8A), Color(0xFF456F5B),
            Color(0xFF9B664D), Color(0xFF5D698F), Color(0xFF9A526B))
        val base = colors[(mode.modeName.hashCode() and Int.MAX_VALUE) % colors.size]
        Box(size.background(Brush.linearGradient(listOf(base, Color(0xFF202C3D)))), contentAlignment = Alignment.Center) {
            Text(mode.title.take(2), color = Color.White, fontSize = 24.sp)
        }
    }
}
