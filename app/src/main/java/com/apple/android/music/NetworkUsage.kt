package com.apple.android.music

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import io.github.neoruaa.glasmio.core.LocalGlassColors
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

internal object NetworkUsageRange {
    fun dates(start: LocalDate, end: LocalDate, zone: ZoneId, now: Long): Pair<Long, Long>? {
        if (end.isBefore(start)) return null
        return runCatching {
            val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
            val until = minOf(now, end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            (from to until).takeIf { until > from }
        }.getOrNull()
    }
}

internal data class Traffic(val rx: Long, val tx: Long) {
    val total get() = rx + tx
}

/** Own UID only. The OS owns historical accounting, including background/service traffic. */
@Suppress("DEPRECATION")
private suspend fun usage(context: Context, type: Int, range: Pair<Long, Long>): Traffic? =
    withContext(Dispatchers.IO) {
        try {
            val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return@withContext null
            val stats = manager.queryDetailsForUid(type, null, range.first, range.second, Process.myUid())
            var rx = 0L
            var tx = 0L
            try {
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket() && stats.getNextBucket(bucket)) {
                    rx += bucket.rxBytes.coerceAtLeast(0)
                    tx += bucket.txBytes.coerceAtLeast(0)
                }
            } finally { stats.close() }
            Traffic(rx, tx)
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
    }

@Composable
internal fun NetworkUsageScreen(state: LazyListState, padding: PaddingValues, collapse: () -> Float, refreshRequest: Int = 0) {
    val context = LocalContext.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            today = LocalDate.now()
        }
    }
    val zone = ZoneId.systemDefault()
    var mode by remember { mutableStateOf("day") }
    var start by remember { mutableStateOf(today.toString()) }
    var end by remember { mutableStateOf(today.toString()) }
    var applied by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var wifi by remember { mutableStateOf<Traffic?>(null) }
    var mobile by remember { mutableStateOf<Traffic?>(null) }
    var loading by remember { mutableStateOf(false) }
    var liveTotal by remember { mutableStateOf<NetworkTrafficLedger.Total?>(null) }
    var daily by remember { mutableStateOf<Map<LocalDate, DailyChannelTraffic>>(emptyMap()) }
    fun apply() {
        val now = System.currentTimeMillis()
        val currentDay = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }
            .getOrDefault(now)
        val range = when (mode) {
            "all" -> (installed to now).takeIf { now > installed }
            "week" -> NetworkUsageRange.dates(Release33Policy.weekStart(currentDay), currentDay, zone, now)
            "month" -> NetworkUsageRange.dates(currentDay.withDayOfMonth(1), currentDay, zone, now)
            "custom" -> runCatching { NetworkUsageRange.dates(LocalDate.parse(start), LocalDate.parse(end), zone, now) }.getOrNull()
            else -> NetworkUsageRange.dates(currentDay, currentDay, zone, now)
        }
        today = currentDay
        applied = range
        refresh++
    }
    LaunchedEffect(mode, today, zone) { if (mode != "custom") apply() }
    LaunchedEffect(refreshRequest) { if (refreshRequest != 0) apply() }
    LaunchedEffect(applied, refresh, today) {
        wifi = null
        mobile = null
        liveTotal = null
        val range = applied
        loading = true
        try {
            val snapshot = withContext(Dispatchers.IO) {
                NetworkTrafficLedger.sample(context)
                val total = range?.let {
                    val first = java.time.Instant.ofEpochMilli(it.first).atZone(zone).toLocalDate()
                    val last = java.time.Instant.ofEpochMilli(it.second - 1).atZone(zone).toLocalDate()
                    NetworkTrafficLedger.total(context, first, last)
                }
                total
            }
            liveTotal = snapshot
            val now = System.currentTimeMillis()
            val trend = mutableMapOf<LocalDate, DailyChannelTraffic>()
            for (day in Release32FeaturePolicy.chartDays(Release33Policy.trendStart(today), today, 0)) {
                val dayRange = NetworkUsageRange.dates(day, day, zone, now) ?: continue
                val w = usage(context, ConnectivityManager.TYPE_WIFI, dayRange)
                val m = usage(context, ConnectivityManager.TYPE_MOBILE, dayRange)
                trend[day] = DailyChannelTraffic(w, m)
            }
            daily = trend
            if (range != null) {
                wifi = usage(context, ConnectivityManager.TYPE_WIFI, range)
                mobile = usage(context, ConnectivityManager.TYPE_MOBILE, range)
            }
        } finally { loading = false }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_148554e08380), collapse) }
        item {
            AppGroupedList {
                listOf("day" to "今天", "week" to "本周", "month" to "本月", "all" to "安装以来", "custom" to "指定区间").forEachIndexed { index, (id, label) ->
                    AppListRow(label, detail = if (mode == id) "已选择" else "", showTopSeparator = index > 0,
                        onClick = { if (id != mode) { applied = null; mode = id } })
                }
            }
        }
        if (mode == "custom") item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_372898adc113))
                AppTextField(start, { start = it.take(10) }, Modifier.fillMaxWidth(), placeholder = "YYYY-MM-DD")
                Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_e102f6ddfbb2))
                AppTextField(end, { end = it.take(10) }, Modifier.fillMaxWidth(), placeholder = "YYYY-MM-DD")
                AppButton(onClick = { apply() }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_05f55e754750)) }
            }
        }
        if (loading) item { LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_957c1aa3312c)) }
        else if (applied != null) {
            item(key = "traffic-all") {
                TrafficGroup("本机实时累计（全部网络）", "应用 UID · 本地增量",
                    liveTotal?.takeIf { it.observed }?.let { Traffic(it.rx, it.tx) }, "等待采样")
            }
            item(key = "traffic-wifi") {
                TrafficGroup("Wi-Fi", "系统历史统计", wifi, "不可读取")
            }
            item(key = "traffic-mobile") {
                TrafficGroup("移动数据", "系统历史统计", mobile, "不可读取")
            }
        } else item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_8b1cccfa6928)) }
        item(key = "traffic-daily") { DailyTrafficChart(Release33Policy.trendStart(today), today, daily) }
        item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_8bd229b080a8)) }
    }
}

@Composable
private fun TrafficGroup(title: String, subtitle: String, value: Traffic?, unavailable: String) {
    val context = LocalContext.current
    val colors = LocalGlassColors.current
    val rxColor = colors.accent
    val txColor = Color(0xFFDB974D)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AppPreferenceGroupTitle(title)
        AppGroupedList {
            AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_dbc503758f6c), subtitle = subtitle,
                detail = value?.let { Formatter.formatFileSize(context, it.total) } ?: unavailable,
                showTopSeparator = false)
            if (value != null) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val rxFraction = if (value.total > 0) value.rx.toDouble() / value.total else 0.0
                    Row(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp))
                        .background(colors.secondaryContent.copy(alpha = .12f))) {
                        if (rxFraction > 0) Box(Modifier.weight(rxFraction.toFloat()).fillMaxHeight().background(rxColor))
                        if (value.total > 0 && rxFraction < 1) Box(Modifier.weight((1 - rxFraction).toFloat()).fillMaxHeight().background(txColor))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(androidx.compose.ui.res.stringResource(R.string.localized_c459bec54c27), color = rxColor, style = AppTypography.caption1)
                        Text(androidx.compose.ui.res.stringResource(R.string.localized_291ac45957c0), color = txColor, style = AppTypography.caption1)
                    }
                }
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_6e684586884e), detail = Formatter.formatFileSize(context, value.rx))
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_send), detail = Formatter.formatFileSize(context, value.tx))
            }
        }
    }
}
