package com.apple.android.music

import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import java.time.LocalDate
import kotlin.math.roundToInt

/** Missing transport measurements remain unknown, never zero-filled. */
internal data class DailyChannelTraffic(val wifi: Traffic?, val mobile: Traffic?) {
    val observed get() = wifi != null || mobile != null
    val complete get() = wifi != null && mobile != null
    val total: Double get() = (wifi?.total?.toDouble() ?: 0.0) + (mobile?.total?.toDouble() ?: 0.0)
}

/** Rolling seven local calendar days; independent of the selected totals range. */
@Composable
internal fun DailyTrafficChart(first: LocalDate, last: LocalDate,
                              values: Map<LocalDate, DailyChannelTraffic>) {
    val context = LocalContext.current
    val colors = LocalGlassColors.current
    var line by remember { mutableStateOf(false) }
    val days = remember(first, last) { Release32FeaturePolicy.chartDays(first, last, 0) }
    if (days.isEmpty()) return
    val points = remember(days, values) { days.map { values[it]?.takeIf { v -> v.observed } } }
    var selected by remember(days) { mutableIntStateOf(days.lastIndex) }
    val maxValue = points.filterNotNull().maxOfOrNull { it.total } ?: 0.0
    val wifiColor = colors.accent
    val mobileColor = Color(0xFFDB974D)
    val scale = maxValue.coerceAtLeast(1.0)
    val detail = points.getOrNull(selected)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.ui_audit_7a6f1c89ebc9))
        AppGroupedList {
            AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_d0a8e811a7f0), detail = if (line) "折线图" else "柱状图",
                showTopSeparator = false, onClick = { line = !line })
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_cf6ee7e76e71), style = AppTypography.caption1, color = colors.secondaryContent)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("● Wi-Fi", color = wifiColor, style = AppTypography.caption1)
                    Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_6adfd59bde21), color = mobileColor, style = AppTypography.caption1)
                }
                Text("峰值 ${Formatter.formatFileSize(context, maxValue.toLong())}", style = AppTypography.caption1,
                    color = colors.secondaryContent)
                Canvas(Modifier.fillMaxWidth().height(164.dp).semantics {
                    contentDescription = "${if (line) "折线图" else "柱状图"}，${days.first()} 至 ${days.last()}，${points.count { it != null }} 天有记录"
                }.pointerInput(days) {
                    detectTapGestures { tap ->
                        selected = ((tap.x / size.width * days.size) - .5f).roundToInt().coerceIn(days.indices)
                    }
                }) {
                    val slot = size.width / days.size
                    val plotTop = 8.dp.toPx()
                    val plotBottom = size.height - 8.dp.toPx()
                    val plotHeight = (plotBottom - plotTop).coerceAtLeast(1f)
                    repeat(5) { i ->
                        val y = plotTop + plotHeight * i / 4
                        drawLine(colors.secondaryContent.copy(alpha = .16f), Offset(0f, y), Offset(size.width, y))
                    }
                    val selectionX = slot * (selected + .5f)
                    drawLine(colors.secondaryContent.copy(alpha = .35f), Offset(selectionX, plotTop), Offset(selectionX, plotBottom))
                    var previous: Offset? = null
                    points.forEachIndexed { index, point ->
                        if (point == null) { previous = null; return@forEachIndexed }
                        val x = slot * (index + .5f)
                        val amount = point.total
                        val h = (amount / scale).toFloat() * plotHeight
                        val y = plotBottom - h
                        if (line) {
                            if (!point.complete) { previous = null; return@forEachIndexed }
                            val next = Offset(x, y)
                            previous?.let { drawLine(wifiColor, it, next, 2.dp.toPx(), StrokeCap.Round) }
                            drawCircle(wifiColor, if (index == selected) 4.dp.toPx() else 2.dp.toPx(), next)
                            previous = next
                        } else {
                            val barWidth = (slot * .64f).coerceAtLeast(1f)
                            var bottom = plotBottom
                            listOf(point.wifi to wifiColor, point.mobile to mobileColor).forEach { (channel, ink) ->
                                val bytes = channel?.total ?: 0L
                                val part = (bytes / scale).toFloat() * plotHeight
                                if (part > 0f) {
                                    drawRect(ink.copy(alpha = if (index == selected) 1f else .78f),
                                        Offset(x - barWidth / 2, bottom - part), Size(barWidth, part))
                                    bottom -= part
                                }
                            }
                            if (!point.complete) drawLine(colors.secondaryContent, Offset(x - barWidth/2, bottom),
                                Offset(x + barWidth/2, bottom), 2.dp.toPx())
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth >= 280.dp && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f) {
                        Row(Modifier.fillMaxWidth()) {
                            days.forEach { day -> Text("${day.monthValue}/${day.dayOfMonth}",
                                Modifier.weight(1f), style = AppTypography.caption2, color = colors.secondaryContent,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1) }
                        }
                    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(days.first().toString(), style = AppTypography.caption2, color = colors.secondaryContent)
                        Text(days.last().toString(), style = AppTypography.caption2, color = colors.secondaryContent)
                    }
                }
                if (points.none { it != null }) Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_75457643d643), color = colors.secondaryContent, style = AppTypography.caption1)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(onClick = { selected-- }, enabled = selected > 0, size = 44.dp) { AppIcon("chevron.left", androidx.compose.ui.res.stringResource(R.string.localized_8b0f9494ec48)) }
                    Text(days[selected].toString(), style = AppTypography.subheadline)
                    AppIconButton(onClick = { selected++ }, enabled = selected < days.lastIndex, size = 44.dp) { AppIcon("chevron.right", androidx.compose.ui.res.stringResource(R.string.localized_af19ac0d4d33)) }
                }
                Text("Wi-Fi：${detail?.wifi?.let { Formatter.formatFileSize(context, it.total) } ?: "不可读取"}",
                    style = AppTypography.caption1, color = wifiColor)
                Text("移动数据：${detail?.mobile?.let { Formatter.formatFileSize(context, it.total) } ?: "不可读取"}",
                    style = AppTypography.caption1, color = mobileColor)
                if (detail != null && !detail.complete) InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_296e8a6534e7))
            }
        }
        InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_56bbf9d9ae56))
    }
}
