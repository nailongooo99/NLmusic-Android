package com.apple.android.music

import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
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

/** Search and rank only metadata for extra features; never replace playback. */
internal suspend fun resolveKugouExtraTrack(song: MusicTrack): MusicTrack? {
    if (song.kugouAudioId.isNotBlank()) return song
    if (KugouExtraMatchPolicy.title(song.title).isBlank()) return null
    val candidates = linkedMapOf<String, MusicTrack>()
    var successful = false
    for (query in listOf("${song.title} ${song.artist}".trim(), song.title.trim()).distinct()) {
        val result = MusicApi.search(Platform.KUGOU, query)
        if (result.failed) continue
        successful = true
        result.items.forEach { if (it.kugouAudioId.isNotBlank()) candidates.putIfAbsent(it.kugouAudioId, it) }
    }
    if (!successful) throw IllegalStateException("酷狗搜索失败")
    val ranked = candidates.values.mapNotNull { candidate ->
        val score = KugouExtraMatchPolicy.score(song.title, song.artist, song.duration,
            candidate.title, candidate.artist, candidate.duration)
        if (score < 0) null else candidate to score
    }.sortedByDescending { it.second }
    val best = ranked.firstOrNull() ?: return null
    // Avoid an arbitrary unrelated same-name result when the artist is missing.
    if (best.second < 125 && ranked.count { it.second == best.second } > 1) return null
    return best.first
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
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
      CompositionLocalProvider(LocalTransparentBackgroundControls provides false) {
        AppCard(Modifier.fillMaxSize().safeDrawingPadding()) {
          Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(onClick = onClose) { AppIcon("chevron.left", "返回曲谱列表") }
                Text(title, Modifier.weight(1f), style = AppTypography.headline)
            }
        if (loading) LoadingNote("正在加载官方谱面…")
        if (failed) {
            InfoNote("谱面无法加载，请检查网络或平台访问权限")
            AppButton(onClick = { reload++; failed = false; loading = true }) { Text("重试") }
        }
        key(url, reload) {
            AndroidView(modifier = Modifier.fillMaxWidth().weight(1f), factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.setSupportZoom(true)
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean =
                            !officialHttps(request.url.toString())
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (url != null && officialHttps(url)) view?.evaluateJavascript(SHEET_PRESENTATION_CSS, null)
                            loading = false
                        }
                        override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest, errorResponse: android.webkit.WebResourceResponse?) {
                            if (request.isForMainFrame) { failed = true; loading = false }
                        }
                        override fun onReceivedError(view: WebView?, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) { failed = true; loading = false }
                        }
                    }
                    if (officialHttps(url)) loadUrl(url) else { failed = true; loading = false }
                }
            }, onRelease = { it.stopLoading(); it.destroy() }, update = {})
        }
          }
        }
      }
    }
}

/** Video is opened only when the platform returns an authorized first-party address. */
@Composable
internal fun KugouMvViewer(song: MusicTrack, mv: JSONObject, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var qualities by remember(mv) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selected by remember(mv) { mutableStateOf("") }
    var url by remember(mv) { mutableStateOf("") }
    var urls by remember(mv) { mutableStateOf<List<String>>(emptyList()) }
    var error by remember(mv) { mutableStateOf("") }
    var loading by remember(mv) { mutableStateOf(true) }
    var retry by remember(mv) { mutableIntStateOf(0) }
    var loadedGeneration by remember(mv) { mutableIntStateOf(-1) }
    LaunchedEffect(mv, retry) {
        loading = true; error = ""; url = ""; urls = emptyList(); selected = ""; qualities = emptyList()
        try {
            qualities = runInterruptible(Dispatchers.IO) { KugouAccountAdapter.mvQualities(mv) }
            selected = qualities.firstOrNull()?.second.orEmpty()
            loadedGeneration = retry
            if (selected.isBlank()) { error = "该 MV 暂无可用清晰度"; loading = false }
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { error = "MV 详情获取失败，请检查授权或网络"; loading = false }
    }
    LaunchedEffect(mv, selected, retry, loadedGeneration) {
        if (selected.isBlank() || loadedGeneration != retry) return@LaunchedEffect
        loading = true; error = ""; url = ""; urls = emptyList()
        try {
            urls = runInterruptible(Dispatchers.IO) { KugouAccountAdapter.mvPlaybackUrls(selected) }
            url = urls.firstOrNull().orEmpty()
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { error = "MV 地址不可用，请登录酷狗账号、检查观看权限或切换清晰度" }
        finally { loading = false }
    }
    AppAlertDialog(onDismissRequest = onClose, title = "MV · ${song.title}", fixedHeader = true) {
        if (qualities.isNotEmpty()) AppWrappingChoices(qualities.map { it.second to it.first }, selected, {
            if (selected != it) { url = ""; error = ""; selected = it }
        })
        if (loading) LoadingNote("正在获取 MV 播放地址…")
        if (error.isNotBlank()) { InfoNote(error); AppButton(onClick = { retry++ }) { Text("重试") } }
        if (url.isNotBlank() && loadedGeneration == retry) {
            key(url) {
                AndroidView(modifier = Modifier.fillMaxWidth().height(230.dp), factory = { ctx ->
                    VideoView(ctx).apply {
                        setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                        setOnPreparedListener {
                            MusicRuntime.player(context).pause()
                            start()
                        }
                        setOnErrorListener { _, _, _ ->
                            val next = urls.getOrNull(urls.indexOf(url) + 1)
                            if (next != null && next != url) url = next
                            else error = "视频播放失败，可重试或切换清晰度"
                            true
                        }
                        setVideoURI(Uri.parse(url))
                    }
                }, onRelease = { it.stopPlayback() }, update = {})
            }
        }
        AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text("返回 MV 列表") }
    }
}

private const val SHEET_PRESENTATION_CSS = """
(function() {
  if (document.getElementById('nl-sheet-presentation')) return;
  var style = document.createElement('style');
  style.id = 'nl-sheet-presentation';
  style.textContent = '[class*="mod_navigation_title_bar"][class*="mod_navigation_share"],[class*="top_bar"],[class*="RateModal_"],[class*="CouponSuccessToast"],.song_info_tme_placeholder{display:none!important;}';
  document.head.appendChild(style);
})();
"""
