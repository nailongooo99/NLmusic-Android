package com.apple.android.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The server is the sole authority for activity status and claim eligibility.
 * Field names follow the uploaded myMusic SodaWelfare implementation. */
internal data class QishuiWelfareStatus(
    val activity: Boolean,
    val authorized: Boolean,
    val claimedToday: Boolean,
    val pendingDays: Int,
    val period: String,
    val vip: Boolean,
    val rules: String,
) {
    val canClaim: Boolean get() = activity && authorized && !claimedToday && pendingDays > 0

    companion object {
        fun parse(root: JSONObject, now: Long = System.currentTimeMillis() / 1000L): QishuiWelfareStatus {
            val activity = root.optJSONObject("activity_free_vip")
            val treasure = root.optJSONObject("treasure")?.optJSONObject("config")
            val start = activity?.optLong("start_time_sec") ?: 0L
            val end = activity?.optLong("end_time_sec") ?: 0L
            val calendar = activity?.optJSONArray("calendar_dates")
            val days = (0 until (calendar?.length() ?: 0)).mapNotNull { calendar?.optJSONObject(it) }
            val today = java.time.Instant.ofEpochSecond(now).atZone(java.time.ZoneId.of("Asia/Shanghai"))
                .toLocalDate().toString()
            return QishuiWelfareStatus(
                activity = start > 0 && start <= now && now < end,
                authorized = treasure?.optBoolean("entrance_authorize", false) == true,
                claimedToday = activity?.optString("latest_apply_date") == today ||
                    days.any { it.optInt("status", -1) == 8 },
                pendingDays = days.count { it.optInt("status", -1) == 5 },
                period = listOfNotNull(activity?.optString("start_date")?.takeIf { it.isNotBlank() },
                    activity?.optString("end_date")?.takeIf { it.isNotBlank() }).joinToString(" 至 "),
                vip = root.optJSONObject("membership")?.optBoolean("is_membership", false) == true,
                rules = activity?.optJSONObject("activity_rules")?.optString("content").orEmpty().take(1200)
            )
        }
    }
}

@Composable
internal fun QishuiWelfareDialog(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var info by remember { mutableStateOf<QishuiWelfareStatus?>(null) }
    var infoCookie by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("正在读取平台活动状态…") }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(revision) {
        info = null
        busy = true
        val cookie = MusicAccountVault.qishuiSession()
        try {
            if (cookie == null) {
                message = "请先在账号设置启用已验证的汽水音乐账号"
                return@LaunchedEffect
            }
            val result = withContext(Dispatchers.IO) { QishuiProvider.welfareInfo(cookie) }
            if (MusicAccountVault.qishuiSession() != cookie) {
                message = "账号已变化，请重新读取活动状态"
                return@LaunchedEffect
            }
            info = result
            infoCookie = cookie
            message = when {
                !result.authorized -> "当前账号未获活动入口授权"
                !result.activity -> "活动尚未开始、已经结束或平台未返回有效活动期"
                result.claimedToday -> "平台显示今天已经领取"
                result.canClaim -> "平台返回可领取状态"
                else -> "暂无可领取天数"
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { message = "活动状态获取失败：${SourceResolutionPolicy.safeDiagnostic(error.message)}" }
        finally { busy = false }
    }
    AppAlertDialog(onDismissRequest = onClose, title = "汽水天天送会员") {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InfoNote(message)
            info?.let {
                if (it.period.isNotBlank()) Text("活动期：${it.period}", style = AppTypography.caption1)
                Text("待领取：${it.pendingDays} 天 · ${if (it.vip) "会员生效中" else "未显示有效会员"}")
                if (it.rules.isNotBlank()) Text(it.rules, style = AppTypography.footnote)
            }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && info?.canClaim == true, onClick = {
                val cookie = MusicAccountVault.qishuiSession() ?: return@AppButton
                if (info?.canClaim != true || busy || cookie != infoCookie) {
                    message = "账号或活动状态已变化，请刷新后领取"; return@AppButton
                }
                busy = true
                // The user explicitly presses Claim; there is no background auto-claim
                // and no fabricated playback/reward task event.
                scope.launch {
                    try {
                        val result = withContext(Dispatchers.IO) { QishuiProvider.claimWelfare(cookie) }
                        message = if (MusicAccountVault.qishuiSession() == cookie) result else "账号已变化，请刷新"
                        info = null // Never offer a second claim from a stale snapshot.
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) { message = "领取未确认：${SourceResolutionPolicy.safeDiagnostic(error.message)}" }
                    finally { busy = false; info = null }
                }
            }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_claim_membership)) }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { revision++ }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_refresh_activity)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://music.douyin.com/"))) }
                    .onFailure { message = "无法打开官方页面，请使用汽水音乐 App" }
            }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_open_qishui)) }
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_9d717eb726fd), style = AppTypography.footnote)
        }
    }
}
