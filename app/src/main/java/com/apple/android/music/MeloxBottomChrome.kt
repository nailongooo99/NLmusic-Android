package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.*
import io.github.neoruaa.glasmio.scaffold.GlasmioFloatingSearchButton

/** Melox floating geometry, with the app's existing Glasmio optical renderer.
 * Search is an independent surface, not a member of the liquid contact union. */
@Composable
internal fun MeloxBottomNavigation(
    items: List<GlasmioTabItem<String>>, trailingItem: GlasmioTabItem<String>,
    selectedKey: String, onSelected: (String) -> Unit, onExpand: () -> Unit,
    compactProgress: State<Float>, modifier: Modifier = Modifier,
    detachTrailingItem: Boolean = true, backdrop: Backdrop,
    onItemBoundsChanged: ((String, Rect) -> Unit)? = null,
) {
    val expanded = remember { mutableFloatStateOf(0f) }
    Row(modifier.height(62.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        GlasmioNavigationBar(items, selectedKey, onSelected, onExpand,
            compactProgress, 48.dp, modifier = Modifier.weight(1f), backdrop = backdrop, onItemBoundsChanged = onItemBoundsChanged)
        GlasmioFloatingSearchButton(expanded, { onSelected(trailingItem.key) }, trailingItem.label,
            modifier = Modifier.size(62.dp).onGloballyPositioned {
                onItemBoundsChanged?.invoke(trailingItem.key, it.boundsInWindow())
            }, backdrop = backdrop)
    }
}
