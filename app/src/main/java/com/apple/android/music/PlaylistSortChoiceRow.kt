package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors

/** Independent selection popup avoids using the same overlay anchor for two list sections. */
@Composable
internal fun PlaylistSortChoiceRow(title: String, value: String, choices: List<String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    AppGroupedList {
        AppListRow(title, detail = value, onClick = { open = true }, showTopSeparator = false)
    }
    if (open) AppAlertDialog(onDismissRequest = { open = false }, title = title) {
        Column(Modifier.fillMaxWidth().heightIn(max = 430.dp).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior())) {
            choices.forEach { label ->
                AppListRow(label, showTopSeparator = false, showDisclosure = false,
                    titleColor = if (label == value) LocalGlassColors.current.accent else androidx.compose.ui.graphics.Color.Unspecified,
                    trailing = { if (label == value) AppIcon("checkmark", androidx.compose.ui.res.stringResource(R.string.ui_selected), size = 18.dp) },
                    onClick = { open = false; onSelect(label) })
            }
        }
        AppButton(onClick = { open = false }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
    }
}
