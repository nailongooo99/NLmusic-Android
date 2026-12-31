package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.io.IOException

@Composable
internal fun NeteaseTasksScreen(controller: NeteaseTaskController, uid: String?, state: LazyListState,
                                padding: PaddingValues, collapse: () -> Float, active: Boolean) {
    val scope = rememberCoroutineScope()
    var day by remember { mutableStateOf(Release33Policy.signDay(System.currentTimeMillis())) }
    LaunchedEffect(active) {
        if (active) while (true) {
            day = Release33Policy.signDay(System.currentTimeMillis())
            kotlinx.coroutines.delay(30_000)
        }
    }
    val pages = remember(uid, day) { mutableStateMapOf<NeteaseTaskKind, NeteaseTaskProgress>() }
    val errors = remember(uid, day) { mutableStateMapOf<NeteaseTaskKind, String>() }
    val notices = remember(uid, day) { mutableStateMapOf<NeteaseTaskKind, String>() }
    var refresh by remember(uid) { mutableIntStateOf(0) }
    var loading by remember(uid) { mutableStateOf(false) }
    // Reading the revision also updates account-specific switches and local sign receipts.
    val revision = controller.revision
    LaunchedEffect(uid, day, revision, refresh, active) {
        if (uid == null || !active) return@LaunchedEffect
        loading = true
        try {
            for (kind in NeteaseTaskKind.entries) {
                try {
                    val result = controller.load(uid, kind)
                    pages[kind] = result
                    errors.remove(kind)
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { errors[kind] = "读取失败，请检查账号资格、登录状态或网络后刷新" }
            }
        } finally { loading = false }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(12.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.ui_audit_81a7c7739157), collapse) }
        if (uid == null) item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_49d3cf9e1dda)) }
        else {
            item {
                AppGroupedList {
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_1bb1e785ad5a), subtitle = "ID 尾号 ${uid.takeLast(4)}", showTopSeparator = false, showDisclosure = false)
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_refresh_tasks), subtitle = if (loading) "正在读取平台任务…" else "查询四类任务的实际进度",
                        enabled = active && !loading && !controller.busy, onClick = { refresh++ })
                }
            }
            item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_7444b31b0a49)) }
            items(NeteaseTaskKind.entries.toList(), key = { it.name }) { kind ->
                val page = pages[kind]
                val receipt = controller.lastResult(uid, kind)
                val localSigned = controller.signedToday(uid, kind)
                val signed = page?.signedToday == true || localSigned
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppPreferenceGroupTitle(kind.title)
                    AppGroupedList {
                        AppListRow("${kind.title}签到", subtitle = when {
                            page?.signedToday == true -> "平台确认今日已签到"
                            page?.signedToday == false && localSigned -> "本机收到成功回执，平台状态待更新"
                            page?.signedToday == false -> "平台显示今日尚未签到"
                            localSigned -> "本机记录今日已签到"
                            else -> "以平台签到结果为准"
                        }, detail = if (signed) "已签到" else "签到", showTopSeparator = false,
                            enabled = active && !controller.busy && !signed,
                            onClick = {
                                scope.launch {
                                    notices[kind] = try { controller.sign(uid, kind) }
                                    catch (cancel: CancellationException) { throw cancel }
                                    catch (_: Exception) { "签到未完成，请检查平台资格、登录状态和网络" }
                                }
                            })
                        AppSwitchPreference(title = { Text("使用时自动${kind.title}签到") },
                            checked = controller.automatic(uid, kind), isEnabled = active,
                            onCheckedChange = { value ->
                                try { controller.setAutomatic(uid, kind, value) }
                                catch (_: Exception) { notices[kind] = "账号已变化，请返回重新进入" }
                            })
                        AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_task_progress), subtitle = page?.summary ?: if (loading) "读取中…" else "尚未读取",
                            showDisclosure = false)
                        page?.items?.forEach { task ->
                            AppListRow(task.title, subtitle = task.detail.takeIf { it.isNotBlank() }, detail = task.progress, showDisclosure = false)
                        }
                        if (receipt.isNotBlank()) AppListRow(androidx.compose.ui.res.stringResource(R.string.ui_checkin_history), subtitle = receipt, showDisclosure = false)
                    }
                    errors[kind]?.let { InfoNote(it) }
                    notices[kind]?.let { InfoNote(it) }
                }
            }
        }
    }
}

/** The cloud page only lists private metadata from the active provider session.
 * No cloud IDs/filenames are imported into public search, shared caches or source scripts. */
@Composable
internal fun NeteaseCloudScreen(vault: MusicAccountVault, uid: String?, state: LazyListState,
                                padding: PaddingValues, collapse: () -> Float, active: Boolean) {
    val context = LocalContext.current.applicationContext
    var entries by remember(uid) { mutableStateOf<List<NeteaseCloudEntry>>(emptyList()) }
    var total by remember(uid) { mutableStateOf<Int?>(null) }
    var nextOffset by remember(uid) { mutableIntStateOf(0) }
    var more by remember(uid) { mutableStateOf(false) }
    var requestedOffset by remember(uid) { mutableIntStateOf(0) }
    var request by remember(uid) { mutableIntStateOf(0) }
    var loadedRequest by remember(uid) { mutableIntStateOf(-1) }
    var loading by remember(uid) { mutableStateOf(false) }
    var error by remember(uid) { mutableStateOf("") }
    LaunchedEffect(uid, active, request, MusicAccountVault.sessionRevision) {
        if (!active || uid == null || loadedRequest == request) return@LaunchedEffect
        loading = true
        error = ""
        try {
            val owner = vault.neteaseOwner()?.takeIf { it.uid == uid } ?: throw IOException("账号已变化")
            val offset = requestedOffset
            val page = runInterruptible(Dispatchers.IO) {
                val session = NeteaseAccountSession(context, owner.cookie)
                if (session.profile().id != owner.uid) throw IOException("账号身份不匹配")
                session.cloudPage(offset)
            }
            currentCoroutineContext().ensureActive()
            if (!vault.ownsNetease(owner)) throw IOException("账号已变化")
            val old = if (offset == 0) emptyList() else entries
            val merged = (old + page.entries).distinctBy { it.id }
            if (offset != 0 && page.more && merged.size == old.size)
                throw IOException("云盘重复返回数据，请刷新")
            entries = merged
            total = page.total
            nextOffset = page.nextOffset
            more = page.more && nextOffset > offset && nextOffset <= 100_000
            loadedRequest = request
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { error = "云盘同步失败，请检查网易云账号或网络后重试" }
        finally { loading = false }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(8.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_f9731c14985c), collapse) }
        if (uid == null) item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_0c40b4ee7467)) }
        else {
            item {
                AppGroupedList {
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_8eb0006a84a5), subtitle = "当前账号 · ID 尾号 ${uid.takeLast(4)}",
                        detail = total?.let { "$it 首" } ?: if (loadedRequest >= 0) "已同步 ${entries.size} 首" else "尚未同步", showTopSeparator = false, showDisclosure = false)
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_8cc73b9061ea), enabled = active && !loading, onClick = { requestedOffset = 0; request++ })
                }
            }
            if (loading) item { LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_cloud_tracks)) }
            if (error.isNotBlank()) item {
                InfoNote(error)
                AppButton(onClick = { request++ }, enabled = active && !loading, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_retry)) }
            }
            if (loadedRequest >= 0 && entries.isEmpty() && !loading) item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_empty_cloud_tracks)) }
            items(entries, key = { it.id }) { entry ->
                AppListRow(entry.title, subtitle = listOf(entry.artist, entry.album, entry.fileName).filter(String::isNotBlank).distinct().joinToString(" · ").ifBlank { "个人云盘文件" },
                    detail = if (entry.durationMs > 0) "%d:%02d".format(entry.durationMs / 60_000, entry.durationMs / 1000 % 60) else null,
                    leading = { AppIcon("music.note", null) }, showTopSeparator = false, showDisclosure = false)
            }
            if (more) item {
                AppButton(onClick = { requestedOffset = nextOffset; request++ }, enabled = active && !loading && error.isBlank(),
                    modifier = Modifier.fillMaxWidth()) { Text("加载更多（已同步 ${entries.size} 首）") }
            }
            item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_a595fe212c16)) }
        }
    }
}
