package com.apple.android.music

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.runtime.Composable
import com.apple.android.music.coui23.rememberCOUIFlingBehavior

/** Only list/scroll containers opt in. Pager retains snap physics. */
@Composable
internal fun appScrollFlingBehavior(): FlingBehavior =
    if (LocalColorOsFluidStyle.current) rememberCOUIFlingBehavior()
    else ScrollableDefaults.flingBehavior()
