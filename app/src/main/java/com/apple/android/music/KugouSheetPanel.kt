package com.apple.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import org.json.JSONObject

internal fun sheetDifficulty(instrument: Int, level: Int): String = when (instrument) {
    1 -> when (level) { 1 -> "进阶"; 2 -> "基础"; else -> "中级" }
    2, 3 -> if (level == 1) "进阶" else "基础"
    else -> "基础"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KugouSheetPanel(title: String, instrument: Int, onInstrument: (Int) -> Unit,
    loading: Boolean, error: String, rows: List<JSONObject>, onRetry: () -> Unit,
    onClose: () -> Unit, onOpen: (JSONObject) -> Unit) {
    var fraction by remember { mutableFloatStateOf(.65f) }
    val colors = LocalGlassColors.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) {
            val heightPx = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
            CompositionLocalProvider(LocalTransparentBackgroundControls provides false) {
                Box(Modifier.fillMaxWidth().height(maxHeight * fraction).clip(
                    RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(colors.elevatedBackground)) {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().pointerInput(heightPx) {
                            detectVerticalDragGestures { change, amount ->
                                change.consume()
                                fraction = (fraction - amount / heightPx).coerceIn(.4f, .9f)
                            }
                        }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.sheet_title, title), Modifier.weight(1f), style = AppTypography.subheadline,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.content)
                            AppIconButton(onClick = onClose) { AppIcon("xmark", stringResource(R.string.ui_close)) }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.secondaryContent.copy(alpha = .15f)))
                        FlowRow(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1 to R.string.sheet_guitar, 2 to R.string.sheet_ukulele, 3 to R.string.sheet_piano, 4 to R.string.sheet_numbered).forEach { (id, label) ->
                                Text(stringResource(label), modifier = Modifier.clip(RoundedCornerShape(18.dp))
                                    .background(if (instrument == id) colors.accent.copy(alpha = .15f) else androidx.compose.ui.graphics.Color.Transparent)
                                    .clickable { onInstrument(id) }.padding(horizontal = 12.dp, vertical = 10.dp),
                                    style = AppTypography.subheadline, color = if (instrument == id) colors.accent else colors.secondaryContent)
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.secondaryContent.copy(alpha = .15f)))
                        if (loading || error.isNotBlank() || rows.isEmpty()) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (loading) LoadingNote(stringResource(R.string.sheet_loading))
                                    else if (error.isNotBlank()) {
                                        Text(error, color = colors.secondaryContent)
                                        AppButton(onClick = onRetry) { Text(stringResource(R.string.ui_retry)) }
                                    } else {
                                        AppIcon("music.note.list", null, size = 40.dp, tint = colors.secondaryContent)
                                        Text(stringResource(R.string.sheet_empty), color = colors.secondaryContent)
                                    }
                                }
                            }
                        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp), flingBehavior = appScrollFlingBehavior()) {
                            items(rows, key = { it.kgField("opern_id") }, contentType = { "sheet" }) { item ->
                                val meta = listOfNotNull(
                                    item.kgField("opern_draw_type_name").takeIf { it.isNotBlank() },
                                    item.kgField("original_tune").takeIf { it.isNotBlank() }?.let { stringResource(R.string.sheet_original_tune, it) },
                                    item.kgField("opern_author").takeIf { it.isNotBlank() }?.let { stringResource(R.string.sheet_author, it) }
                                ).joinToString(" · ")
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                    .background(colors.container).clickable { onOpen(item) }
                                    .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon("music.note.list", null, size = 24.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(item.kgField("opern_type_name", "opern_name", "name").ifBlank { title },
                                            style = AppTypography.subheadline, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (meta.isNotBlank()) Text(meta, Modifier.padding(top = 2.dp),
                                            style = AppTypography.caption1, color = colors.secondaryContent,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(when (sheetDifficulty(item.optInt("instruments", instrument), item.optInt("opern_level"))) {
                                        "进阶" -> R.string.sheet_advanced
                                        "中级" -> R.string.sheet_intermediate
                                        else -> R.string.sheet_basic
                                    }),
                                        modifier = Modifier.clip(RoundedCornerShape(12.dp))
                                            .background(colors.accent.copy(alpha = .15f)).padding(horizontal = 10.dp, vertical = 4.dp),
                                        style = AppTypography.caption1, color = colors.accent)
                                    Spacer(Modifier.width(4.dp))
                                    AppIcon("chevron.right", null, size = 18.dp, tint = colors.secondaryContent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Some versions wrap the instrument list in a song object; never treat its wrapper as a score. */
internal fun sheetRows(raw: Any?): List<JSONObject> {
    val result = LinkedHashMap<String, JSONObject>()
    fun visit(value: Any?, depth: Int) {
        if (depth > 6 || result.size >= 200) return
        when (value) {
            is org.json.JSONArray -> for (i in 0 until value.length().coerceAtMost(200)) visit(value.opt(i), depth + 1)
            is JSONObject -> {
                val id = value.kgField("opern_id")
                if (id.isNotBlank()) result.putIfAbsent(id, value)
                else listOf("list", "opern_list", "items", "data").forEach { visit(value.opt(it), depth + 1) }
            }
        }
    }
    visit(raw, 0)
    return result.values.toList()
}
