package com.apple.android.music

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private object QualityDiagnosticPolicy {
    const val SAMPLE_BYTES = 128 * 1024
    const val REQUEST_TIMEOUT = 12_000L
    const val GAP = 1_200L
    val tiers = AudioQualityPolicy.expected.filterNot { it == "highest" } + listOf("atmos", "atmos_plus", "hd")
    val singleRun = Mutex()
    // Keep server backoff across dialog reopenings for this process.
    var retryAfterUntil = 0L
}
private data class QualityTestRow(val key: String, val name: String, val state: String)
private data class QualitySample(val text: String, val retryAfterMs: Long = 0L)

private suspend fun qualitySample(track: MusicTrack): QualitySample {
    if (!SafeNet.validAudio(track.playableUri) || PlaybackSources.isPreview(track))
        return QualitySample("没有可用的完整授权网络音源")
    val request = Request.Builder().url(track.playableUri)
        .header("Range", "bytes=0-${QualityDiagnosticPolicy.SAMPLE_BYTES - 1}")
        .header("Accept-Encoding", "identity").header("Cache-Control", "no-cache").build()
    val call = SourceTransport.client(5_000, 8_000, redirects = true).newBuilder()
        .retryOnConnectionFailure(false).callTimeout(QualityDiagnosticPolicy.REQUEST_TIMEOUT, TimeUnit.MILLISECONDS)
        .build().newCall(request)
    val started = SystemClock.elapsedRealtime()
    return suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use { r ->
                        if (r.code == 429 || r.code == 503) {
                            val retry = (r.header("Retry-After")?.toLongOrNull()?.coerceIn(1L, 86_400L) ?: 60L) * 1000
                            QualitySample("HTTP ${r.code} · 限流/服务繁忙，已停止本轮", retry)
                        } else if (!r.isSuccessful) QualitySample("HTTP ${r.code} · 无法检测")
                        else if (r.header("Content-Type").orEmpty().startsWith("text/html", true))
                            QualitySample("返回网页，不是音频")
                        else {
                            val bytes = ByteArray(QualityDiagnosticPolicy.SAMPLE_BYTES)
                            var count = 0
                            r.body?.byteStream()?.use { stream ->
                                while (count < bytes.size && continuation.isActive) {
                                    val n = stream.read(bytes, count, bytes.size - count)
                                    if (n <= 0) break
                                    count += n
                                }
                            }
                            if (count == 0) QualitySample("未取得音频数据")
                            else {
                                val elapsed = (SystemClock.elapsedRealtime() - started).coerceAtLeast(1L)
                                val total = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                                    ?: r.body?.contentLength()?.takeIf { r.code == 200 && it > 0L }
                                val evidence = AudioHeader.inspect(bytes.copyOf(count), total, track.duration)
                                val actual = evidence.actual?.let(AudioQualityPolicy::label) ?: "档位未核实"
                                val speed = String.format(java.util.Locale.ROOT, "%.1f", count * 1000.0 / elapsed / 1024.0)
                                QualitySample("$speed KiB/s · ${count / 1024} KiB · ${elapsed}ms\n实际：$actual · ${evidence.format}" +
                                    if (evidence.estimated) "（估算）" else "")
                            }
                        }
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }
}

/** Explicit user-triggered test only, serial per platform/tier; existing resolver respects source/account policy. */
@Composable
internal fun QualityTestDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf(emptyList<QualityTestRow>()) }
    var summary by remember { mutableStateOf("输入一首歌曲，按各平台实际搜索结果逐档检测。") }
    var job by remember { mutableStateOf<Job?>(null) }
    val busy = job?.isActive == true
    fun close() { job?.cancel(); onDismiss() }
    AppAlertDialog(onDismissRequest = ::close, title = androidx.compose.ui.res.stringResource(R.string.localized_d5d5d2b15144)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(keyword, { keyword = it }, Modifier.fillMaxWidth(), placeholder = "测试歌曲 / 歌手")
            InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_4a7178911618))
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = busy || keyword.isNotBlank(), onClick = {
                if (busy) { job?.cancel(); return@AppButton }
                val query = keyword.trim()
                job = scope.launch(start = CoroutineStart.LAZY) {
                    if (!QualityDiagnosticPolicy.singleRun.tryLock()) { summary = "已有检测运行中"; job = null; return@launch }
                    try {
                        if (SystemClock.elapsedRealtime() < QualityDiagnosticPolicy.retryAfterUntil) {
                            summary = "服务限流，请稍后再检测"; return@launch
                        }
                        rows = emptyList()
                        var done = 0
                        val total = Platform.entries.size * QualityDiagnosticPolicy.tiers.size
                        for (platform in Platform.entries) {
                            summary = "${platform.title} · 搜索测试歌曲…"
                            val song = withTimeoutOrNull(12_000L) { MusicCatalogAdapters.search(platform, query, 1).items.firstOrNull() }
                            for (tier in QualityDiagnosticPolicy.tiers) {
                                ensureActive()
                                val key = "${platform.key}:$tier"
                                val title = "${platform.title} · ${AudioQualityPolicy.label(tier)} ($tier)"
                                rows = rows + QualityTestRow(key, title, "检测中…")
                                summary = "检测 ${done + 1} / $total" + (song?.let { " · ${it.title} / ${it.artist}" } ?: "")
                                val result = if (song == null) QualitySample("未找到测试歌曲") else try {
                                    val candidate = withTimeoutOrNull(QualityDiagnosticPolicy.REQUEST_TIMEOUT) {
                                        PlaybackTaskPriority.background {
                                            PlaybackSources.online(context, song, listOf(tier), emptySet())
                                        }
                                    }
                                    if (candidate == null) QualitySample("未返回音源或解析超时")
                                    else qualitySample(candidate)
                                } catch (c: CancellationException) { throw c }
                                catch (_: Exception) { QualitySample("检测失败或请求超时") }
                                rows = rows.map { if (it.key == key) it.copy(state = result.text) else it }
                                done++
                                if (result.retryAfterMs > 0L) {
                                    QualityDiagnosticPolicy.retryAfterUntil = SystemClock.elapsedRealtime() + result.retryAfterMs
                                    summary = "服务器要求限流，已终止；至少等待 ${result.retryAfterMs / 1000} 秒。"
                                    return@launch
                                }
                                delay(QualityDiagnosticPolicy.GAP)
                            }
                        }
                        summary = "检测结束 · $done / $total"
                    } catch (c: CancellationException) {
                        rows = rows.map { if (it.state == "检测中…") it.copy(state = "已取消") else it }
                        summary = "检测已取消"; throw c
                    } finally { QualityDiagnosticPolicy.singleRun.unlock(); job = null }
                }
                job?.start()
            }) { Text(if (busy) "停止检测" else "开始检测") }
            Text(summary, style = AppTypography.footnote)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp), flingBehavior = appScrollFlingBehavior()) {
                items(rows, key = { it.key }) { row ->
                    AppGroupedList {
                        AppListRow(row.name, subtitle = row.state, showTopSeparator = false)
                    }
                }
            }
        }
    }
}
