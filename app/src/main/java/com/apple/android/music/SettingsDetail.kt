package com.apple.android.music

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.View
import android.widget.TextView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tasklist.TaskListPlugin
import io.noties.markwon.html.HtmlPlugin
import io.noties.markwon.image.ImageItem
import io.noties.markwon.image.ImagesPlugin
import io.noties.markwon.image.SchemeHandler
import io.noties.markwon.image.destination.ImageDestinationProcessor
import io.noties.markwon.linkify.LinkifyPlugin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URL

private const val DISCLAIMER_URL = "https://www.nailong.link/nlmusic/mzsm.md"
private const val LICENSE_URL = "https://www.nailong.link/nlmusic/kyxy.md"
private const val PRIVACY_URL = "https://www.nailong.link/nlmusic/yszc.md"

@Composable
fun BackupScreen(user: UserData, state: LazyListState, padding: PaddingValues, collapse: () -> Float) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val sync = user.globalBackup
    var candidate by remember { mutableStateOf<BackupRestoreCandidate?>(null) }
    var resumePending by remember { mutableStateOf(false) }
    var confirmKeep by remember { mutableStateOf(false) }
    var confirmDiscardRecovery by remember { mutableStateOf(false) }
    var showVersions by remember { mutableStateOf(false) }
    var showRecoveryWizard by remember { mutableStateOf(false) }
    var statisticsRowCount by remember(user) { mutableIntStateOf(-1) }
    LaunchedEffect(user, busy, status) {
        statisticsRowCount = withContext(Dispatchers.IO) { user.statistics.rowCount() }
    }
    val directoryPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && uri != null) {
            scope.launch {
                busy = true
                try {
                    sync.authorize(uri, result.data?.flags ?: 0)
                    status = ""
                    showVersions = true
                } catch (cancel: CancellationException) { throw cancel }
                catch (e: Exception) { status = "目录授权失败：${e.message.orEmpty().take(100)}" }
                finally { busy = false }
            }
        }
    }
    fun pickDirectory() {
        try { directoryPicker.launch(BackupTreeStore.pickerIntent()) }
        catch (e: Exception) { status = "系统文件选择器不可用，请检查系统文件管理应用" }
    }
    fun backupAction(action: suspend () -> Unit) {
        if (busy || sync.busy) return
        scope.launch {
            busy = true
            try { action(); status = "" }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { status = "操作失败：${e.message.orEmpty().take(120)}" }
            finally { busy = false }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                try {
                    val snapshot = user.exportGlobalBackup()
                    withContext(Dispatchers.IO) {
                        val bytes = snapshot.toByteArray(Charsets.UTF_8)
                        require(bytes.size <= BackupCodec.MAX_BYTES) { "备份文件超过 32 MiB" }
                        val output = context.contentResolver.openOutputStream(uri, "wt")
                            ?: error("无法打开目标文件")
                        output.use { it.write(bytes) }
                    }
                    status = "备份导出成功"
                } catch (cancel: CancellationException) { throw cancel }
                catch (e: Exception) { status = "导出失败：${e.message.orEmpty().take(100)}" }
                finally { busy = false }
            }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                try {
                    candidate = withContext(Dispatchers.IO) {
                        BackupTreeStore.importDocument(context, uri)
                    }
                    resumePending = false
                    status = ""
                } catch (cancel: CancellationException) { throw cancel }
                catch (e: Exception) { status = "导入失败：${e.message.orEmpty().take(100)}；原有数据未被覆盖" }
                finally { busy = false }
            }
        }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_3244c8e6eee2), collapse) }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_cb6c4f771fa9)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_9385bfefca58), detail = "${user.favorites.size} 首", showTopSeparator = false)
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_426744e26e7e), detail = "${user.recent.size} 首")
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_6b122f95be7b), detail = "${user.importedPlaylists.size} 个")
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_f244a2842f42), detail = "${user.searches.size} 条")
                AppListRow(androidx.compose.ui.res.stringResource(R.string.listening_stats), detail = if (statisticsRowCount < 0) "读取中…" else "${statisticsRowCount} 条分时记录")
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_cross_platform_source), detail = "${user.preferredSources.size} 条")
            }
        }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_418946984f16), subtitle = when (sync.intent) {
                    "disabled" -> "自动同步已关闭；仍可恢复历史备份"
                    "needsAuthorization" -> "旧目录授权失效，需重新授权"
                    "unconfigured" -> "新安装：先检查旧备份，再决定是否同步"
                    else -> "重装、换机或更改目录时使用"
                }, showTopSeparator = false, leading = { AppIcon("externaldrive", null) },
                    onClick = { showRecoveryWizard = true })
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_89cd0529e354)) }
        item {
            AppGroupedList {
                AppSwitchPreference(searchTitle = "全局实时备份同步", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_89cd0529e354)) }, checked = sync.enabled,
                    description = "变更后自动保存独立版本，关闭不会删除已有备份。",
                    isEnabled = !busy && !sync.busy && sync.hasDirectoryPermission, showTopSeparator = false,
                    onCheckedChange = sync::updateEnabled)
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_eee8cdd42c28), subtitle = sync.folderLabel,
                    detail = if (!sync.hasDirectoryPermission) "待授权" else "更改",
                    onClick = { if (!busy && !sync.busy) pickDirectory() })
                if (sync.tree != null) AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_fb8e9612483c), subtitle = "无需目录授权",
                    onClick = { backupAction { sync.useDefaultDirectory() } })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_2f377a471581), subtitle = sync.status,
                    detail = if (sync.lastSuccess > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(sync.lastSuccess)) else "")
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_e5c63ce7ffb9), subtitle = "创建并校验一个新版本",
                    onClick = { backupAction { sync.syncNow() } })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_6fd29579ab66), subtitle = "查看并选择恢复版本 · ${sync.versions.size} 个",
                    onClick = { backupAction { sync.refreshVersions(); showVersions = true } })
                if (sync.needsDecision && !sync.pendingRecovery) {
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_audit_9f4a44b484aa), subtitle = "不会删除其他安装留下的历史备份",
                        onClick = { if (!busy && !sync.busy) confirmKeep = true })
                }
                if (sync.pendingRecovery) {
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_resume_recovery), subtitle = "恢复日志尚未完成，自动同步已暂停",
                        onClick = { backupAction { candidate = sync.readPending(); resumePending = true } })
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_revert_recovery), subtitle = "使用内部检查点回退未完成的恢复",
                        onClick = { backupAction { candidate = sync.readCheckpoint(); resumePending = true } })
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_cancel_recovery), subtitle = "只在无法继续或回退时使用",
                        onClick = { if (!busy && !sync.busy) confirmDiscardRecovery = true })
                }
            }
        }
        item {
            Text("默认通过 MediaStore 写入 ${BackupTreeStore.DEFAULT_PATH}，无需目录授权。自定义目录仍需授权。重装后如不能读取旧版本，请通过历史目录授权或导入备份文件恢复。收藏、历史、歌单及搜索变更通常数秒内同步；听歌统计约每30秒同步。保留最近12个版本及7个日期的代表版本；不删除其他安装留下的版本。共享目录中的备份是明文个人数据，请妥善保管。强制结束进程前尚未写入的数据无法保证恢复。",
                style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_81cc56ea756d)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_ef279a36a535), subtitle = "保存为NLmusic JSON 备份", showTopSeparator = false,
                    onClick = { if (!busy) exporter.launch("NLmusic备份-${System.currentTimeMillis()}.json") },
                    leading = { AppIcon("square.and.arrow.up", null) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_41cddefef86f), subtitle = "验证文件后确认恢复",
                    onClick = { if (!busy && !sync.busy && !sync.pendingRecovery) importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    leading = { AppIcon("square.and.arrow.down", null) })
            }
        }
        item {
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_c195a2349dc0),
                style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
        }
        if (busy || status.isNotBlank()) item {
            Text(if (busy) "正在处理备份…" else status, style = AppTypography.subheadline,
                color = LocalGlassColors.current.content)
        }
    }
    if (showRecoveryWizard) AppAlertDialog(onDismissRequest = { showRecoveryWizard = false },
        title = "恢复向导", message = "卸载重装后 Android 可能不允许直接读取旧的 Download/NLmusic备份 文件。请选择以前的 NLmusic备份 文件夹授予完整读写权限，或选择单个 JSON 文件。恢复前会验证数据并保留检查点，不会自动开启已关闭的同步。") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                showRecoveryWizard = false; pickDirectory()
            }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_5912604125e5)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                showRecoveryWizard = false
                if (!sync.pendingRecovery) importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_2fba9df4a000)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = {
                showRecoveryWizard = false; backupAction { sync.refreshVersions(); showVersions = true }
            }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_8486359fd45b)) }
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = { showRecoveryWizard = false }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_bf639a51feec)) }
        }
    }
    if (confirmDiscardRecovery) AppAlertDialog(onDismissRequest = { confirmDiscardRecovery = false },
        title = "放弃恢复日志？", message = "音乐库可能处于部分恢复状态。历史文件和操作前检查点将保留，自动同步会关闭。建议优先尝试继续恢复或回退。") {
        AppButton(onClick = { confirmDiscardRecovery = false; backupAction { sync.discardPending() } },
            modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_3889fc002653)) }
        AppButton(onClick = { confirmDiscardRecovery = false }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
    }
    if (confirmKeep) AppAlertDialog(onDismissRequest = { confirmKeep = false }, title = "保留当前数据？",
        message = "将以当前音乐库创建新版本，不覆盖旧文件。若刚卸载重装，建议先检查并恢复以前的版本。") {
        AppButton(onClick = { confirmKeep = false; backupAction { sync.keepCurrent() } },
            modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_c97e824df555)) }
        AppButton(onClick = { confirmKeep = false }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
    }
    if (showVersions) AppAlertDialog(onDismissRequest = { showVersions = false }, title = "历史备份版本",
        fixedHeader = true, headerContent = { AppDoneDialogHeader("历史备份版本") { showVersions = false } }) {
        if (sync.versions.isEmpty()) Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_0695ee421ff7))
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 350.dp), flingBehavior = appScrollFlingBehavior()) {
            items(sync.versions, key = { it.uri.toString() }) { version ->
                AppListRow(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(version.timestamp)),
                    subtitle = "版本 ${BackupVersionPolicy.digest(version.name).take(12)} · 点击校验后恢复",
                    onClick = {
                        backupAction {
                            candidate = sync.readVersion(version)
                            resumePending = false
                            showVersions = false
                        }
                    }, showTopSeparator = true)
            }
        }
        if (status.isNotBlank()) Text(status, color = LocalGlassColors.current.secondaryContent, style = AppTypography.footnote)
    }
    candidate?.let { selected ->
        val pending = selected.backup
        AppAlertDialog(onDismissRequest = { if (!busy) candidate = null }, title = "确认恢复备份",
            message = "收藏 ${pending.favorites.size} 首，播放历史 ${pending.recent.size} 首，歌单 ${pending.playlists.size} 个，搜索历史 ${pending.searches.size} 条，听歌统计 ${pending.statistics.size} 条，跨平台优选 ${pending.preferredSources.size} 条，本地歌单 ${pending.localPlaylists.size} 个，${if (pending.personalization != null) "包含个性化设置" else "不包含个性化设置"}。恢复会暂停播放并覆盖备份中包含的本地数据。") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppButton(onClick = {
                    if (!busy) {
                        candidate = null
                        scope.launch {
                            busy = true
                            try {
                                sync.restore(selected, resumePending = resumePending)
                                status = "备份恢复成功"
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (e: Exception) { status = "恢复失败：${e.message.orEmpty().take(100)}" }
                            finally { busy = false }
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_51e44d56ec90)) }
                AppButton(onClick = { candidate = null }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_cancel)) }
            }
        }
    }
}

private fun openSafeLink(context: Context, value: String) {
    if (value.startsWith("mailto:") || SafeNet.validHttps(value)) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

@Composable
fun AboutScreen(state: LazyListState, padding: PaddingValues, collapse: () -> Float,
                onDisclaimer: () -> Unit, onLicense: () -> Unit, onPrivacy: () -> Unit) {
    val context = LocalContext.current
    val refreshRate = LocalAppFrameRate.current
    val debugActivity = androidx.activity.compose.LocalActivity.current
    val scope = rememberCoroutineScope()
    var versionTapCount by remember { mutableIntStateOf(0) }
    var lastVersionTap by remember { mutableLongStateOf(0L) }
    var logsExpanded by remember { mutableStateOf(false) }
    var logsEnabled by remember { mutableStateOf(false) }
    var logBusy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { logsEnabled = withContext(Dispatchers.IO) { RuntimeLog.isEnabled() } }
    var logRows by remember { mutableStateOf(emptyList<String>()) }
    var exportStatus by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }
    LaunchedEffect(logsExpanded) {
        if (logsExpanded) while (true) {
            logRows = withContext(Dispatchers.IO) { RuntimeLog.snapshot() }
            delay(3000L)
        }
    }
    val logExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            exporting = true
            try {
                withContext(Dispatchers.IO) {
                    val text = RuntimeLog.exportText()
                    val out = context.contentResolver.openOutputStream(uri, "wt")
                        ?: error("无法打开目标文件")
                    out.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
                }
                exportStatus = "运行日志已导出"
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                RuntimeLog.error("diagnostics.export", "export failed", error)
                exportStatus = "运行日志导出失败，请重试"
            } finally { exporting = false }
        }
    }
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: BuildConfig.VERSION_NAME
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_8745995bee00), collapse) }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AndroidView(factory = { c ->
                    android.widget.ImageView(c).apply { setImageResource(R.drawable.ic_launcher); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
                }, update = { applyNativeFrameRate(it, refreshRate) }, modifier = Modifier.size(80.dp))
                Text("NLmusic", style = AppTypography.title1, fontWeight = FontWeight.SemiBold)
                Text("版本 $version", style = AppTypography.subheadline, color = LocalGlassColors.current.secondaryContent)
                Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_8cfa4a3ddc3f), style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_0fe8acdee57b)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_e3b6ede11afc), detail = "NLmusic", showTopSeparator = false)
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_5a24344c1448), detail = version, showDisclosure = false, onClick = {
                    val now = android.os.SystemClock.elapsedRealtime()
                    versionTapCount = if (now-lastVersionTap > 1800L) 1 else versionTapCount + 1
                    lastVersionTap = now
                    if(versionTapCount>=7){
                        versionTapCount=0
                        debugActivity?.let(DeveloperOverlay::request)
                    }
                })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_21adc2232f75), detail = "Android 13 及以上")
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_38084d301e3f), detail = "酷安@nailongooo")
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_323a881ebd47), subtitle = "nailong1229@icloud.com",
                    onClick = { openSafeLink(context, "mailto:nailong1229@icloud.com") },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_538e74207183)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_d5c9776ea0ba), detail = "始终启用", showTopSeparator = false, onClick = {
                    context.startActivity(android.content.Intent(context, RecoveryActivity::class.java).putExtra("history", true))
                })
                AppSwitchPreference(searchTitle = "全局运行日志", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_21b6266e093c)) }, checked = logsEnabled,
                    isEnabled = !logBusy, onCheckedChange = { next ->
                        logBusy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { RuntimeLog.setEnabled(next) }
                                logsEnabled = next
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { exportStatus = "日志设置保存失败" }
                            finally { logBusy = false }
                        }
                    })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_f89c1ac122d2), detail = if (logsExpanded) "收起" else "展开",
                    onClick = { logsExpanded = !logsExpanded })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_c756fe2c3033), onClick = {
                    if (!logBusy) {
                        logBusy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { RuntimeLog.clearHistory() }
                                logRows = emptyList()
                                exportStatus = "历史运行日志已清空"
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { exportStatus = "日志清空失败" }
                            finally { logBusy = false }
                        }
                    }
                })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_461c4a73a7cc), subtitle = "导出时读取最新记录",
                    onClick = { if (!exporting) logExporter.launch("NLmusic-runtime-${System.currentTimeMillis()}.txt") },
                    leading = { AppIcon("square.and.arrow.up", null) })
            }
        }
        if (exportStatus.isNotBlank()) item {
            Text(exportStatus, style = AppTypography.subheadline, color = LocalGlassColors.current.content)
        }
        if (logsExpanded) {
            item {
                Text("${logRows.size} 条 · 最新在前",
                    style = AppTypography.subheadline, color = LocalGlassColors.current.content)
            }
            items(logRows.asReversed()) { line ->
                SelectionContainer {
                    Text(line, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        style = AppTypography.footnote, color = LocalGlassColors.current.content)
                }
            }
        }
        item { AppPreferenceGroupTitle(androidx.compose.ui.res.stringResource(R.string.localized_b66cea98fd55)) }
        item {
            AppGroupedList {
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_ef9454bff0b4), showTopSeparator = false,
                    onClick = onLicense, trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_280af617c87f), onClick = onDisclaimer,
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_e464b41fd5c4), onClick = onPrivacy,
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item {
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_2edbc1394794),
                style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
        }
    }
}

/** Native TextView rendering inside the SAME LazyColumn: headings, tables, task lists,
 * strikethrough, links, code, images and supported HTML; no WebView script execution.
 * All links and remote image URLs are checked; file/content/data image access is disabled.
 */
@Composable
internal fun MarkdownContent(markdown: String, baseUrl: String = DISCLAIMER_URL,
                             onDocumentReady: ((Boolean) -> Unit)? = null, selectable: Boolean = true) {
    val context = LocalContext.current
    val colors = LocalGlassColors.current
    val density = LocalDensity.current
    val foreground = colors.content.toArgb()
    val accent = colors.accent.toArgb()
    val textPx = with(density) { 16.dp.toPx() * fontScale }
    val renderer = remember(context, foreground, accent, baseUrl) {
        fun resolve(raw: String): String = runCatching { URL(URL(baseUrl), raw).toString() }.getOrDefault(raw)
        val images = ImagesPlugin.create { plugin ->
            plugin.removeSchemeHandler("file").removeSchemeHandler("data").removeSchemeHandler("http")
                .addSchemeHandler(object : SchemeHandler() {
                    override fun supportedSchemes(): Collection<String> = listOf("https")
                    override fun handle(raw: String, uri: Uri): ImageItem {
                        require(SafeNet.validHttps(raw)) { "图片地址无效" }
                        val data = SafeNet.read(raw, 2 * 1024 * 1024)
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(data, 0, data.size, options)
                        require(options.outWidth > 0 && options.outHeight > 0) { "不支持的图片" }
                        var sample = 1
                        while (options.outWidth / sample > 1280 || options.outHeight / sample > 1280) sample *= 2
                        options.inJustDecodeBounds = false
                        options.inSampleSize = sample
                        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: error("图片解码失败")
                        return ImageItem.withResult(BitmapDrawable(context.resources, bitmap))
                    }
                })
        }
        Markwon.builder(context)
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create(context))
            .usePlugin(TaskListPlugin.create(context))
            .usePlugin(LinkifyPlugin.create())
            .usePlugin(HtmlPlugin.create())
            .usePlugin(images)
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                    builder.linkResolver { view: View, link: String -> openSafeLink(view.context, resolve(link)) }
                    builder.imageDestinationProcessor(object : ImageDestinationProcessor() {
                        override fun process(destination: String): String {
                            val url = resolve(destination)
                            return if (SafeNet.validHttps(url)) url else "blocked://image"
                        }
                    })
                }
            }).build()
    }
    val spanned by produceState<android.text.Spanned?>(null, renderer, markdown) {
        value = null
        value = withContext(Dispatchers.Default) {
            runCatching { renderer.toMarkdown(markdown) }
                .getOrElse { android.text.SpannableString(markdown) }
        }
    }
    LaunchedEffect(spanned) { onDocumentReady?.invoke(spanned != null) }
    val refreshRate = LocalAppFrameRate.current
    AndroidView(factory = { c -> TextView(c).apply {
        setTextIsSelectable(selectable)
        setLineSpacing(4f, 1.15f)
        setIncludeFontPadding(false)
        layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
    } }, update = { view ->
        applyNativeFrameRate(view, refreshRate)
        view.setTextColor(foreground)
        view.setLinkTextColor(accent)
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textPx)
        val document = spanned
        if (view.tag !== document) {
            if (document != null) renderer.setParsedMarkdown(view, document) else view.text = ""
            view.tag = document
        }
    }, modifier = Modifier.fillMaxWidth().wrapContentHeight())
}

@Composable
fun DisclaimerScreen(state: LazyListState, padding: PaddingValues, collapse: () -> Float) {
    PolicyDocumentScreen("免责声明", DISCLAIMER_URL, state, padding, collapse)
}

@Composable
fun PrivacyScreen(user: UserData, state: LazyListState, padding: PaddingValues, collapse: () -> Float) {
    PolicyDocumentScreen("隐私政策", PRIVACY_URL, state, padding, collapse, user)
}

@Composable
private fun PolicyDocumentScreen(title: String, documentUrl: String,
                                 state: LazyListState, padding: PaddingValues, collapse: () -> Float,
                                 user: UserData? = null) {
    val context = LocalContext.current
    var retry by remember { mutableIntStateOf(0) }
    var markdown by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var statisticsVisible by remember(documentUrl, retry) { mutableStateOf(false) }
    var renderedDocument by remember(documentUrl, retry) { mutableStateOf(false) }
    val foreground = MusicRuntime.isForeground
    val documentReady = !loading && error.isBlank() && markdown.isNotBlank() && renderedDocument
    LaunchedEffect(documentUrl, retry, documentReady, foreground) {
        if (!foreground) statisticsVisible = false
        if (user != null && documentReady && foreground && !statisticsVisible) {
            delay(300_000L)
            statisticsVisible = true
        }
    }
    LaunchedEffect(retry, documentUrl) {
        loading = true
        markdown = ""
        error = ""
        if (user != null) state.scrollToItem(0)
        try {
            val result = withContext(Dispatchers.IO) {
                SafeNet.read(documentUrl, 512 * 1024).toString(Charsets.UTF_8).removePrefix("\uFEFF")
            }
            require(result.isNotBlank() && !result.trimStart().startsWith("<!DOCTYPE html", true)
                && !result.trimStart().startsWith("<html", true)) { "服务器未返回有效 Markdown 文档" }
            markdown = result
        } catch (cancel: CancellationException) { throw cancel }
        catch (e: Exception) { error = "${title}加载失败：${e.message.orEmpty().take(120)}" }
        finally { loading = false }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(title, collapse) }
        item {
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_227d36d47780), style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
        }
        if (loading) item { Text("正在获取$title…", style = AppTypography.subheadline) }
        if (error.isNotBlank()) item {
            AppGroupedList {
                AppListRow(error, subtitle = "请确认官网文档可访问后重试。", showTopSeparator = false)
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_reload), onClick = { retry++ })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_8b581a0d0f0f), onClick = { openSafeLink(context, documentUrl) })
            }
        }
        if (markdown.isNotBlank()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                MarkdownContent(markdown, documentUrl, onDocumentReady = { renderedDocument = it })
            }
        }
        if (user != null && documentReady) item(key = "policy-reading-end") {
            Spacer(Modifier.height(1.dp))
        }
        if (user != null && documentReady && statisticsVisible) item(key = "policy-statistics") {
            AppGroupedList {
                AppSwitchPreference(searchTitle = "共享使用统计", title = { Text(androidx.compose.ui.res.stringResource(R.string.localized_8e589e251b96)) },
                    description = "默认开启。记录前台页面及切入后台后进程存活期间的访问时段、安装随机标识、设备型号、SoC、系统及应用版本；不采集搜索词、歌曲或账号。服务端可通过网络地址识别国家/地区，不存储精确 IP。可随时关闭并重置安装标识；关闭不代表删除此前上报的数据。",
                    checked = user.settings.analyticsEnabled, showTopSeparator = false,
                    onCheckedChange = { user.updateSettings(user.settings.copy(analyticsEnabled = it)) })
            }
        }
    }
}

@Composable
fun LicenseScreen(state: LazyListState, padding: PaddingValues, collapse: () -> Float) {
    val context = LocalContext.current
    var retry by remember { mutableIntStateOf(0) }
    var markdown by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(retry) {
        loading = true
        error = ""
        try {
            val result = withContext(Dispatchers.IO) {
                SafeNet.read(LICENSE_URL, 1024 * 1024).toString(Charsets.UTF_8).removePrefix("\uFEFF")
            }
            require(result.isNotBlank() && !result.trimStart().startsWith("<html", true)) { "服务器未返回有效 Markdown 文档" }
            markdown = result
        } catch (cancel: CancellationException) { throw cancel }
        catch (e: Exception) { error = "开源协议加载失败：${e.message.orEmpty().take(120)}" }
        finally { loading = false }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_ef9454bff0b4), collapse) }
        if (loading) item { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_4e89a30225c3), style = AppTypography.subheadline) }
        if (error.isNotBlank()) item {
            AppGroupedList {
                AppListRow(error, showTopSeparator = false)
                AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_reload), onClick = { retry++ })
                AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_8b581a0d0f0f), onClick = { openSafeLink(context, LICENSE_URL) })
            }
        }
        if (markdown.isNotBlank()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) { MarkdownContent(markdown, LICENSE_URL) }
        }
    }
}
