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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import java.time.LocalDate
import kotlin.math.roundToInt

/** Rolling seven local calendar days; independent of the selected totals range. */
@Composable
internal fun DailyTrafficChart(first: LocalDate, last: LocalDate,
                              values: Map<LocalDate, NetworkTrafficLedger.Total>) {
    val context = LocalContext.current
    val colors = LocalGlassColors.current
    var line by remember { mutableStateOf(false) }
    val days = remember(first, last) { Release32FeaturePolicy.chartDays(first, last, 0) }
    if (days.isEmpty()) return
    val points = remember(days, values) { days.map { values[it]?.takeIf { v -> v.observed } } }
    var selected by remember(days) { mutableIntStateOf(days.lastIndex) }
    val maxValue = points.filterNotNull().maxOfOrNull { it.rx.toDouble() + it.tx.toDouble() } ?: 0.0
    val scale = maxValue.coerceAtLeast(1.0)
    val detail = points.getOrNull(selected)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AppPreferenceGroupTitle("最近7日用量趋势")
        AppGroupedList {
            AppListRow("统计图样式", detail = if (line) "折线图" else "柱状图",
                showTopSeparator = false, onClick = { line = !line })
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("最近7日（含今天） · 全部网络 · 本机 UID 日增量", style = AppTypography.caption1, color = colors.secondaryContent)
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
                        val amount = point.rx.toDouble() + point.tx.toDouble()
                        val h = (amount / scale).toFloat() * plotHeight
                        val y = plotBottom - h
                        if (line) {
                            val next = Offset(x, y)
                            previous?.let { drawLine(colors.accent, it, next, 2.dp.toPx(), StrokeCap.Round) }
                            drawCircle(colors.accent, if (index == selected) 4.dp.toPx() else 2.dp.toPx(), next)
                            previous = next
                        } else {
                            val barWidth = (slot * .64f).coerceAtLeast(1f)
                            drawRect(colors.accent.copy(alpha = if (index == selected) 1f else .68f),
                                Offset(x - barWidth / 2, plotBottom - h.coerceAtLeast(1.dp.toPx())),
                                Size(barWidth, h.coerceAtLeast(1.dp.toPx())))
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
                if (points.none { it != null }) Text("此区间暂无本机每日采样记录", color = colors.secondaryContent, style = AppTypography.caption1)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(onClick = { selected-- }, enabled = selected > 0, size = 44.dp) { AppIcon("chevron.left", "前一天") }
                    Text(days[selected].toString(), style = AppTypography.subheadline)
                    AppIconButton(onClick = { selected++ }, enabled = selected < days.lastIndex, size = 44.dp) { AppIcon("chevron.right", "后一天") }
                }
                Text(detail?.let { "接收 ${Formatter.formatFileSize(context, it.rx)} · 发送 ${Formatter.formatFileSize(context, it.tx)}" }
                    ?: "未采样（不计为零）", style = AppTypography.caption1, color = colors.secondaryContent)
            }
        }
        InfoNote("点击图表或日期箭头查看当天数据；折线断点表示未采样。每日数据与系统历史统计不相加。")
    }
}
