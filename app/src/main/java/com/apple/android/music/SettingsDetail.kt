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
    var candidate by remember { mutableStateOf<LibraryBackup?>(null) }
    var statisticsRowCount by remember(user) { mutableIntStateOf(-1) }
    LaunchedEffect(user, busy, status) {
        statisticsRowCount = withContext(Dispatchers.IO) { user.statistics.rowCount() }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                try {
                    withContext(Dispatchers.IO) {
                        val bytes = user.exportBackup().toByteArray(Charsets.UTF_8)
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
                        val bytes = context.contentResolver.openInputStream(uri)?.use {
                            it.readNBytes(BackupCodec.MAX_BYTES + 1)
                        } ?: error("无法读取备份文件")
                        require(bytes.size <= BackupCodec.MAX_BYTES) { "文件超过 32 MiB" }
                        BackupCodec.decode(bytes.toString(Charsets.UTF_8))
                    }
                    status = ""
                } catch (cancel: CancellationException) { throw cancel }
                catch (e: Exception) { status = "导入失败：${e.message.orEmpty().take(100)}；原有数据未被覆盖" }
                finally { busy = false }
            }
        }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { LargeTitle("备份管理", collapse) }
        item { AppPreferenceGroupTitle("本地数据") }
        item {
            AppGroupedList {
                AppListRow("我的收藏", detail = "${user.favorites.size} 首", showTopSeparator = false)
                AppListRow("播放历史", detail = "${user.recent.size} 首")
                AppListRow("已导入歌单", detail = "${user.importedPlaylists.size} 个")
                AppListRow("搜索历史", detail = "${user.searches.size} 条")
                AppListRow("听歌统计", detail = if (statisticsRowCount < 0) "读取中…" else "${statisticsRowCount} 条分时记录")
                AppListRow("跨平台优选音源", detail = "${user.preferredSources.size} 条")
            }
        }
        item { AppPreferenceGroupTitle("导入与导出") }
        item {
            AppGroupedList {
                AppListRow("导出备份文件", subtitle = "保存为NLmusic JSON 备份", showTopSeparator = false,
                    onClick = { if (!busy) exporter.launch("NLmusic备份-${System.currentTimeMillis()}.json") },
                    leading = { AppIcon("square.and.arrow.up", null) })
                AppListRow("导入备份文件", subtitle = "验证文件后确认恢复",
                    onClick = { if (!busy) importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    leading = { AppIcon("square.and.arrow.down", null) })
            }
        }
        item {
            Text("备份包含收藏、历史、公开歌单引用、搜索历史、听歌统计与跨平台优选音源。不会包含音频文件、缓存、账号、音源脚本或授权。换设备后，本地音频需重新授权；旧版 v1/v2 备份仍可导入且不清空新增数据。",
                style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
        }
        if (busy || status.isNotBlank()) item {
            Text(if (busy) "正在处理备份…" else status, style = AppTypography.subheadline,
                color = LocalGlassColors.current.content)
        }
    }
    candidate?.let { pending ->
        AppAlertDialog(onDismissRequest = { if (!busy) candidate = null }, title = "确认恢复备份",
            message = "收藏 ${pending.favorites.size} 首，播放历史 ${pending.recent.size} 首，歌单 ${pending.playlists.size} 个，搜索历史 ${pending.searches.size} 条，听歌统计 ${pending.statistics.size} 条，跨平台优选 ${pending.preferredSources.size} 条。恢复会覆盖备份中包含的本地数据。建议先导出当前备份。") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppButton(onClick = {
                    if (!busy) {
                        candidate = null
                        scope.launch {
                            busy = true
                            try {
                                user.restoreBackup(pending)
                                status = "备份恢复成功"
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (e: Exception) { status = "恢复失败：${e.message.orEmpty().take(100)}" }
                            finally { busy = false }
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("确认恢复") }
                AppButton(onClick = { candidate = null }, modifier = Modifier.fillMaxWidth()) { Text("取消") }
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
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { LargeTitle("关于软件", collapse) }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AndroidView(factory = { c ->
                    android.widget.ImageView(c).apply { setImageResource(R.drawable.ic_launcher); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
                }, update = { applyNativeFrameRate(it, refreshRate) }, modifier = Modifier.size(80.dp))
                Text("NLmusic", style = AppTypography.title1, fontWeight = FontWeight.SemiBold)
                Text("版本 $version", style = AppTypography.subheadline, color = LocalGlassColors.current.secondaryContent)
                Text("全网音乐 · 用心聆听", style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
            }
        }
        item { AppPreferenceGroupTitle("软件信息") }
        item {
            AppGroupedList {
                AppListRow("软件名称", detail = "NLmusic", showTopSeparator = false)
                AppListRow("软件版本", detail = version, onClick = {
                    val now = android.os.SystemClock.elapsedRealtime()
                    versionTapCount = if (now-lastVersionTap > 1800L) 1 else versionTapCount + 1
                    lastVersionTap = now
                    if(versionTapCount>=7){
                        versionTapCount=0
                        debugActivity?.let(DeveloperOverlay::request)
                    }
                })
                AppListRow("系统要求", detail = "Android 13 及以上")
                AppListRow("开发者", detail = "酷安@nailongooo")
                AppListRow("联系方式", subtitle = "nailong1229@icloud.com",
                    onClick = { openSafeLink(context, "mailto:nailong1229@icloud.com") },
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item { AppPreferenceGroupTitle("运行诊断") }
        item {
            AppGroupedList {
                AppListRow("闪退日志", detail = "始终启用", showTopSeparator = false, onClick = {
                    context.startActivity(android.content.Intent(context, RecoveryActivity::class.java).putExtra("history", true))
                })
                AppSwitchPreference(title = { Text("全局运行日志") }, checked = logsEnabled,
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
                AppListRow("查看运行日志", detail = if (logsExpanded) "收起" else "展开",
                    onClick = { logsExpanded = !logsExpanded })
                AppListRow("清空历史运行日志", onClick = {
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
                AppListRow("导出运行日志（TXT）", subtitle = "导出时读取最新记录",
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
        item { AppPreferenceGroupTitle("协议与声明") }
        item {
            AppGroupedList {
                AppListRow("开源协议", showTopSeparator = false,
                    onClick = onLicense, trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow("免责声明", onClick = onDisclaimer,
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
                AppListRow("隐私政策", onClick = onPrivacy,
                    trailing = { AppIcon("chevron.right", null, size = 14.dp) })
            }
        }
        item {
            Text("本软件由 酷安@nailongooo 开发，ChatGPT 辅助生成代码。非官方音乐客户端；请尊重音乐平台及版权所有者的合法权益。",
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
    val reachedEnd by remember(state, documentReady) { derivedStateOf {
        val info = state.layoutInfo
        val end = info.visibleItemsInfo.firstOrNull { it.key == "policy-reading-end" }
        documentReady && end != null && end.offset + end.size <= info.viewportEndOffset &&
            end.offset >= info.viewportStartOffset && !state.isScrollInProgress && !state.canScrollForward
    } }
    LaunchedEffect(documentUrl, retry, documentReady, reachedEnd, foreground) {
        if (user != null && documentReady && reachedEnd && !statisticsVisible &&
            foreground) {
            delay(5000L)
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
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { LargeTitle(title, collapse) }
        item {
            Text("来源：NLmusic官网", style = AppTypography.footnote, color = LocalGlassColors.current.secondaryContent)
        }
        if (loading) item { Text("正在获取$title…", style = AppTypography.subheadline) }
        if (error.isNotBlank()) item {
            AppGroupedList {
                AppListRow(error, subtitle = "请确认官网文档可访问后重试。", showTopSeparator = false)
                AppListRow("重新加载", onClick = { retry++ })
                AppListRow("在浏览器打开原文", onClick = { openSafeLink(context, documentUrl) })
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
                AppSwitchPreference(title = { Text("共享使用统计") },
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
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { LargeTitle("开源协议", collapse) }
        if (loading) item { Text("正在获取开源协议…", style = AppTypography.subheadline) }
        if (error.isNotBlank()) item {
            AppGroupedList {
                AppListRow(error, showTopSeparator = false)
                AppListRow("重新加载", onClick = { retry++ })
                AppListRow("在浏览器打开原文", onClick = { openSafeLink(context, LICENSE_URL) })
            }
        }
        if (markdown.isNotBlank()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) { MarkdownContent(markdown, LICENSE_URL) }
        }
    }
}
