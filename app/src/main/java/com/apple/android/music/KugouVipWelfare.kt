package com.apple.android.music

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class KugouVipRecord(val day: String, val received: Boolean, val type: String) {
    val concept: Boolean get() = KugouVipReceiptPolicy.hasUpgradedRecord(received, type)
    val label: String get() = when {
        !received -> "未领取"
        type == "tvip" -> "畅听 VIP"
        concept -> "已领取 · $type"
        else -> "已领取（类型待核实）"
    }
}
internal data class KugouVipLine(val name: String, val active: Boolean, val expires: String)
internal data class KugouVipSnapshot(
    val owner: String = "", val history: List<KugouVipRecord> = emptyList(),
    val lines: List<KugouVipLine> = emptyList(), val membership: String = "",
    val expiry: String = "", val today: String = "", val refreshed: Long = 0,
    val status: String = "", val busy: Boolean = false
)

/** Single foreground owner; never sends credentials to third-party gateways or logs them.
 * Read history first, claim only a missing day, then upgrade. Verify receipts instead
 * of declaring success merely because the first step returned status=1.
 */
internal class KugouVipController(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nlmusic_kugou_vip_v1", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val china = ZoneId.of("Asia/Shanghai")
    private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(china)
    var state by mutableStateOf(KugouVipSnapshot())
        private set
    var autoEnabled by mutableStateOf(false)
        private set
    private var autoAttemptAt = 0L

    fun select(owner: String) {
        if (state.owner == owner) return
        state = KugouVipSnapshot(owner = owner)
        autoEnabled = owner.isNotBlank() && prefs.getBoolean("auto:$owner", false)
        autoAttemptAt = 0
    }
    fun setAuto(enabled: Boolean) {
        val owner = state.owner.takeIf { it.isNotBlank() } ?: return
        prefs.edit().putBoolean("auto:$owner", enabled).apply()
        autoEnabled = enabled
        autoAttemptAt = 0
    }
    private fun today(server: Long = 0): String {
        val now = if (server > 0) Instant.ofEpochMilli(if (server < 10_000_000_000L) server * 1000 else server)
            else Instant.now()
        return now.atZone(china).toLocalDate().toString()
    }
    private fun JSONObject.payload(): JSONObject = optJSONObject("data") ?: this
    private fun JSONObject.accepted(): Boolean =
        KugouVipReceiptPolicy.accepted(optInt("status", -1), optInt("error_code", 0))
    private fun JSONObject.code() = optInt("error_code", -1)
    private fun JSONObject.receipt(): JSONObject {
        val nested = optJSONObject("data")
        if (has("status") && !accepted()) return this
        return nested?.takeIf { it.has("status") || it.has("error_code") } ?: this
    }
    private fun failure(result: JSONObject): String =
        if (result.code() == 20028) "平台要求安全验证，请在酷狗官方客户端完成后重试"
        else "平台未确认操作成功（错误码 ${result.code()}）"
    private fun parseHistory(result: JSONObject): Pair<String, List<KugouVipRecord>> {
        val d = result.payload()
        require(result.receipt().accepted()) { "领取记录查询失败" }
        val list = d.optJSONArray("list") ?: result.optJSONArray("list") ?: error("领取记录格式不完整")
        val day = today(d.optLong("server_time", result.optLong("server_time")))
        val records = (0 until minOf(list.length(), 100)).mapNotNull { i ->
            val row = list.optJSONObject(i) ?: return@mapNotNull null
            val date = row.optString("day")
            if (runCatching { LocalDate.parse(date) }.isFailure) return@mapNotNull null
            KugouVipRecord(date, row.optInt("receive_vip") == 1,
                row.optString("vip_type").takeIf { it != "null" }.orEmpty())
        }.sortedByDescending { it.day }
        return day to records
    }
    private fun expiry(raw: String): String {
        if (raw.isBlank() || raw == "null" || raw == "0") return "未返回"
        val number = raw.toLongOrNull()
        return if (number != null && number > 0) runCatching {
            dateTime.format(Instant.ofEpochMilli(if (number < 10_000_000_000L) number * 1000 else number))
        }.getOrDefault("未返回") else raw.take(60)
    }
    private fun details(d: JSONObject): Triple<String, String, List<KugouVipLine>> {
        val rows = d.optJSONArray("busi_vip")
        val entries = (0 until minOf(rows?.length() ?: 0, 100)).mapNotNull { i ->
            rows?.optJSONObject(i)
        }
        val lines = entries.map {
            val type = it.optString("busi_type")
            val product = it.optString("product_type")
            val name = when {
                product == "svip" -> "豪华 VIP"
                type == "concept" -> "概念版 VIP"
                product == "tvip" -> "畅听 VIP"
                else -> listOf(type, product).filter { v -> v.isNotBlank() }.joinToString(" / ").ifBlank { "业务线 VIP" }
            }
            KugouVipLine(name, it.optInt("is_vip") == 1, expiry(it.optString("vip_end_time")))
        }
        val active = lines.filter { it.active }
        val primary = active.firstOrNull { it.name == "豪华 VIP" } ?:
            active.firstOrNull { it.name == "概念版 VIP" } ?: active.firstOrNull()
        val label = primary?.name ?: if (d.optInt("is_vip") == 1 || d.optInt("m_is_vip") == 1) "酷狗 VIP" else "暂未开通 VIP"
        return Triple(label, primary?.expires ?: expiry(d.optString("vip_end_time", d.optString("m_end_time"))), lines)
    }

    suspend fun refresh(owner: String, cookie: String, claim: Boolean = false, automatic: Boolean = false) {
        if (owner.isBlank() || state.owner != owner) return
        lock.lock()
        fun current() = state.owner == owner &&
            MusicAccountVault.verifiedSession(MusicAccountProvider.KUGOU) == cookie
        try {
            if (!current()) return
            state = state.copy(busy = true, status = if (claim) "正在查询今日权益…" else "正在刷新…")
            val (day, initial) = withContext(Dispatchers.IO) { parseHistory(KugouAccountAdapter.vipHistory(cookie)) }
            if (!current()) return
            state = state.copy(history = initial, today = day)
            var message = if (initial.any { it.day == day && it.concept })
                "今日已有升级领取记录，正在核验会员权益" else "领取记录已更新"
            val now = android.os.SystemClock.elapsedRealtime()
            val shouldClaim = claim || (automatic && autoEnabled &&
                (autoAttemptAt == 0L || now - autoAttemptAt >= 300_000L) &&
                prefs.getString("completed:$owner", "") != day)
            if (shouldClaim) {
                autoAttemptAt = now
                val row = initial.firstOrNull { it.day == day && it.received }
                if (row?.concept == true) {
                    prefs.edit().putString("completed:$owner", day).apply()
                    message = "今日已有升级领取记录，正在核验会员权益"
                } else {
                    val action = KugouVipReceiptPolicy.action(row?.received == true, row?.type.orEmpty())
                    var canUpgrade = action == KugouVipReceiptPolicy.Action.UPGRADE
                    if (action == KugouVipReceiptPolicy.Action.CLAIM) {
                        val result = withContext(Dispatchers.IO) { KugouAccountAdapter.claimDailyVip(cookie, day) }.receipt()
                        if (!current()) return
                        canUpgrade = KugouVipReceiptPolicy.claimAllowsUpgrade(result.optInt("status", -1), result.optInt("error_code", 0))
                        message = if (canUpgrade) "畅听 VIP 已领取，正在核验升级…" else failure(result)
                    }
                    if (canUpgrade && current()) {
                        delay(1_000)
                        if (!current() || (automatic && !claim && !autoEnabled)) return
                        val upgrade = withContext(Dispatchers.IO) { KugouAccountAdapter.upgradeDailyVip(cookie) }.receipt()
                        if (!current()) return
                        message = if (KugouVipReceiptPolicy.upgradeAccepted(upgrade.optInt("status", -1), upgrade.optInt("error_code", 0)))
                            "升级请求已受理，等待平台记录确认" else "畅听 VIP 已领取；升级未确认：${failure(upgrade)}"
                    }
                    val (_, verified) = withContext(Dispatchers.IO) { parseHistory(KugouAccountAdapter.vipHistory(cookie)) }
                    if (!current()) return
                    state = state.copy(history = verified)
                    if (verified.any { it.day == day && it.concept }) {
                        prefs.edit().putString("completed:$owner", day).apply()
                        message = "今日已有升级领取记录，正在核验会员权益"
                    }
                }
            }
            val (label, expires, lines) = withContext(Dispatchers.IO) { details(KugouAccountAdapter.vipDetail(cookie)) }
            if (message == "今日已有升级领取记录，正在核验会员权益") {
                message = if (lines.any { it.active && it.name == "概念版 VIP" }) "今日概念版 VIP 已领取（会员权益已核验）"
                    else "今日升级领取记录已返回，概念版权益尚待平台核验"
            }
            if (current()) state = state.copy(membership = label, expiry = expires, lines = lines,
                refreshed = System.currentTimeMillis(), status = message)
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) {
            if (current()) state = state.copy(status = "暂无法核实会员或领取记录，请检查网络、登录态后重试")
        } finally {
            if (current()) state = state.copy(busy = false)
            lock.unlock()
        }
    }
}

@Composable
internal fun KugouVipWelfareDialog(controller: KugouVipController, owner: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val data = controller.state.takeIf { it.owner == owner } ?: KugouVipSnapshot()
    fun request(claim: Boolean) {
        val cookie = MusicAccountVault.verifiedSession(MusicAccountProvider.KUGOU) ?: return
        scope.launch { controller.refresh(owner, cookie, claim = claim) }
    }
    var showHistory by remember(owner) { mutableStateOf(false) }
    LaunchedEffect(owner) {
        while (true) {
            request(false)
            delay(60_000)
        }
    }
    AppAlertDialog(onDismissRequest = onClose, title = "每日 VIP 福利签到", fixedHeader = true) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppGroupedList {
                AppListRow("当前会员", subtitle = data.membership.ifBlank { "等待平台核验" }, showTopSeparator = false, showDisclosure = false)
                AppListRow("会员到期时间", subtitle = data.expiry.ifBlank { "暂未返回" }, showDisclosure = false)
                if (data.refreshed > 0) AppListRow("最近核验", subtitle =
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
                        .format(Instant.ofEpochMilli(data.refreshed)), showDisclosure = false)
                AppSwitchPreference(title = { Text("自动签到领取概念版 VIP") }, checked = controller.autoEnabled,
                    description = "开启后，在应用运行且账号启用时每天检查；平台要求验证时不会绕过",
                    onCheckedChange = { controller.setAuto(it); if (it) request(true) })
                AppListRow("每日 VIP 福利签到", subtitle = data.status.ifBlank { "向酷狗查询本日签到状态" },
                    enabled = !data.busy, onClick = { request(true) })
                AppListRow("刷新会员权益", enabled = !data.busy, onClick = { request(false) })
            }
            if (data.lines.isNotEmpty()) {
                AppPreferenceGroupTitle("业务线 VIP")
                AppGroupedList { data.lines.forEachIndexed { i, line ->
                    AppListRow(line.name, subtitle = "到期：${line.expires}", detail = if (line.active) "有效" else "未开通",
                        showTopSeparator = i != 0, showDisclosure = false)
                } }
            }
            AppGroupedList {
                AppListRow("历史领取记录", detail = if (showHistory) "收起" else "${data.history.size} 条",
                    showTopSeparator = false, onClick = { showHistory = !showHistory })
                if (showHistory) {
                    if (data.history.isEmpty()) InfoNote("暂无已核验记录")
                    data.history.forEach { AppListRow(it.day, detail = it.label, showDisclosure = false) }
                }
            }
            InfoNote("签到由酷狗服务端核验。概念版会员资格、有效期及领取结果以官方记录为准。")
        }
    }
}
