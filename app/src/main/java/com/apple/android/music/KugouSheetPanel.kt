package com.apple.android.music

import androidx.compose.foundation.background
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
                AppCard(Modifier.fillMaxWidth().height(maxHeight * fraction).clip(
                    RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))) {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().pointerInput(heightPx) {
                            detectVerticalDragGestures { change, amount ->
                                change.consume()
                                fraction = (fraction - amount / heightPx).coerceIn(.4f, .9f)
                            }
                        }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("曲谱: $title", Modifier.weight(1f), style = AppTypography.headline,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.content)
                            AppIconButton(onClick = onClose) { AppIcon("xmark", "关闭") }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.secondaryContent.copy(alpha = .15f)))
                        AppWrappingChoices(listOf(1 to "吉他", 2 to "尤克里里", 3 to "钢琴", 4 to "简谱"),
                            instrument, onInstrument, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.secondaryContent.copy(alpha = .15f)))
                        if (loading || error.isNotBlank() || rows.isEmpty()) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (loading) LoadingNote("曲谱加载中…")
                                    else if (error.isNotBlank()) {
                                        Text(error, color = colors.secondaryContent)
                                        AppButton(onClick = onRetry) { Text("重试") }
                                    } else {
                                        AppIcon("music.note.list", null, size = 40.dp, tint = colors.secondaryContent)
                                        Text("暂无该类型的曲谱", color = colors.secondaryContent)
                                    }
                                }
                            }
                        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(rows) { item ->
                                val meta = listOfNotNull(
                                    item.kgField("opern_draw_type_name").takeIf { it.isNotBlank() },
                                    item.kgField("original_tune").takeIf { it.isNotBlank() }?.let { "原调 $it" },
                                    item.kgField("opern_author").takeIf { it.isNotBlank() }?.let { "谱：$it" }
                                ).joinToString(" · ")
                                AppCard(Modifier.fillMaxWidth()) {
                                    AppListRow(item.kgField("opern_type_name", "opern_name", "name").ifBlank { title },
                                        subtitle = meta.takeIf { it.isNotBlank() }, showTopSeparator = false,
                                        leading = { AppIcon("music.note.list", null) }, onClick = { onOpen(item) },
                                        trailing = {
                                            Text(sheetDifficulty(item.optInt("instruments", instrument), item.optInt("opern_level")),
                                                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                                                    .background(colors.accent.copy(alpha = .15f)).padding(horizontal = 10.dp, vertical = 4.dp),
                                                style = AppTypography.caption1, color = colors.accent)
                                            AppIcon("chevron.right", null, size = 14.dp)
                                        })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
