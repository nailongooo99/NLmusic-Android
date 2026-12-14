package com.apple.android.music

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.GlassSurfaceStyle
import io.github.neoruaa.glasmio.glass.render.Backdrop
import com.kyant.shapes.Capsule

@Composable
internal fun QueuedMiniSurface(modifier: Modifier, backdrop: Backdrop, content: @Composable () -> Unit) {
    if (LocalColorOsFluidStyle.current) AppCard(modifier) { content() }
    else GlassSurface(modifier = modifier, backdrop = backdrop, shape = Capsule(),
        style = GlassSurfaceStyle.Navigation) { content() }
}
