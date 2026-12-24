package com.apple.android.music

import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONObject

/** Match only complete metadata, then reject conflicting duration/version. No
 * change to the original song, its source, or the user's collection. */
internal suspend fun resolveKugouExtraTrack(song: MusicTrack): MusicTrack? {
    if (song.kugouAudioId.isNotBlank()) return song
    val identity = MusicRuntime.recordingKey(song)
    if (identity.first.isBlank() || identity.second.isEmpty()) return null
    val page = MusicApi.search(Platform.KUGOU, "${song.title} ${song.artist}")
    if (page.failed) throw IllegalStateException("酷狗搜索失败")
    val candidates = page.items.filter { candidate ->
        candidate.kugouAudioId.isNotBlank() && MusicRuntime.recordingKey(candidate) == identity &&
            (song.duration <= 0L || candidate.duration <= 0L ||
                kotlin.math.abs(song.duration - candidate.duration) <= maxOf(2500L, (song.duration * .03).toLong()))
    }.distinctBy { it.kugouAudioId }
    val verified = candidates.filter { MusicRuntime.verifiedVersionMatch(song, it) }
    return verified.singleOrNull() ?: candidates.singleOrNull()
}

private fun officialHttps(url: String): Boolean {
    val u = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    val host = u.host?.lowercase().orEmpty()
    return u.scheme == "https" && u.userInfo == null && (host == "kugou.com" || host.endsWith(".kugou.com"))
}

internal fun officialSheetUrl(id: String, jump: String): String =
    if (officialHttps(jump)) jump else Uri.parse("https://h5.kugou.com/voo/v-73bc3efd/xml.html")
        .buildUpon().appendQueryParameter("isHideTitleBar", "1").appendQueryParameter("opernid", id)
        .appendQueryParameter("opern_source", "7").appendQueryParameter("sheetDataType", "0")
        .appendQueryParameter("sheetType", "1").appendQueryParameter("status", "1").build().toString()

internal fun isOfficialMvUrl(url: String): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    val host = uri.host?.lowercase().orEmpty()
    // MD3Music documents this first-party legacy CDN as HTTP-only. Never upgrade
    // its URL or forward any account credentials to the video surface.
    return officialHttps(url) || (uri.scheme in setOf("http", "https") && uri.userInfo == null &&
        (host == "fsmvpc.kugou.com" || host == "fsmvpc.tx.kugou.com" || host.endsWith(".stream.tencentmusic.com")))
}

/** Android performs the rendering; no external browser or privileged JS bridge. */
@Composable
internal fun KugouSheetViewer(title: String, url: String, onClose: () -> Unit) {
    var failed by remember(url) { mutableStateOf(false) }
    var loading by remember(url) { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    AppAlertDialog(onDismissRequest = onClose, title = "曲谱 · $title", fixedHeader = true) {
        if (loading) LoadingNote("正在加载官方谱面…")
        if (failed) {
            InfoNote("谱面无法加载，请检查网络或平台访问权限")
            AppButton(onClick = { reload++; failed = false; loading = true }) { Text("重试") }
        }
        key(url, reload) {
            AndroidView(modifier = Modifier.fillMaxWidth().height(440.dp), factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean =
                            !officialHttps(request.url.toString())
                        override fun onPageFinished(view: WebView?, url: String?) { loading = false }
                        override fun onReceivedError(view: WebView?, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) { failed = true; loading = false }
                        }
                    }
                    if (officialHttps(url)) loadUrl(url) else { failed = true; loading = false }
                }
            }, onRelease = { it.stopLoading(); it.destroy() }, update = {})
        }
        AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text("返回曲谱列表") }
    }
}

/** Video is opened only when the platform returns an authorized first-party address. */
@Composable
internal fun KugouMvViewer(song: MusicTrack, mv: JSONObject, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var qualities by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(mv, retry) {
        loading = true; error = ""; url = ""; selected = ""
        try {
            qualities = runInterruptible(Dispatchers.IO) { KugouAccountAdapter.mvQualities(mv) }
            selected = qualities.lastOrNull()?.second.orEmpty()
            if (selected.isBlank()) { error = "该 MV 暂无可用清晰度"; loading = false }
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { error = "MV 详情获取失败，请检查授权或网络"; loading = false }
    }
    LaunchedEffect(selected, retry) {
        if (selected.isBlank()) return@LaunchedEffect
        loading = true; error = ""; url = ""
        try {
            url = runInterruptible(Dispatchers.IO) { KugouAccountAdapter.mvPlaybackUrl(selected) }
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { error = "MV 地址不可用，请登录酷狗账号、检查观看权限或切换清晰度" }
        finally { loading = false }
    }
    AppAlertDialog(onDismissRequest = onClose, title = "MV · ${song.title}", fixedHeader = true) {
        if (qualities.isNotEmpty()) AppWrappingChoices(qualities.map { it.second to it.first }, selected, { selected = it })
        if (loading) LoadingNote("正在获取 MV 播放地址…")
        if (error.isNotBlank()) { InfoNote(error); AppButton(onClick = { retry++ }) { Text("重试") } }
        if (url.isNotBlank()) {
            key(url) {
                AndroidView(modifier = Modifier.fillMaxWidth().height(230.dp), factory = { ctx ->
                    VideoView(ctx).apply {
                        setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                        setOnPreparedListener {
                            MusicRuntime.player(context).pause()
                            start()
                        }
                        setOnErrorListener { _, _, _ -> error = "视频播放失败，可重试或切换清晰度"; true }
                        setVideoURI(Uri.parse(url))
                    }
                }, onRelease = { it.stopPlayback() }, update = {})
            }
        }
        AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text("返回 MV 列表") }
    }
}
