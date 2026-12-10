package com.github.mytv.music.ui.player.stage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

internal class StageBackdrop(val hostVisible: Boolean, val draw: @Composable (Modifier) -> Unit)
internal val LocalStageBackdrop = compositionLocalOf<StageBackdrop?> { null }
