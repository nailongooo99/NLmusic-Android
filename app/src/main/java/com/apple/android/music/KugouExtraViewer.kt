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
import androidx.compose.ui.res.stringResource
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
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
      CompositionLocalProvider(LocalTransparentBackgroundControls provides false) {
        Box(Modifier.fillMaxSize().background(LocalGlassColors.current.elevatedBackground).safeDrawingPadding()) {
          Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(onClick = onClose) { AppIcon("chevron.left", stringResource(R.string.sheet_back)) }
                Text(title, Modifier.weight(1f), style = AppTypography.headline,
                    color = LocalGlassColors.current.content, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        Box(Modifier.fillMaxWidth().weight(1f)) {
        key(url, reload) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = true
                    isVerticalScrollBarEnabled = true
                    isHorizontalScrollBarEnabled = false
                    // Match the actual mobile CSS viewport instead of a desktop-width layout.
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.textZoom = 100
                    settings.setSupportZoom(true)
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    // Like MD3Music, the official H5 is the score renderer. Do not
                    // substitute an XML parser or intercept its authorized assets.
                    var resourceErrors = 0
                    webChromeClient = object : android.webkit.WebChromeClient() {
                        override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                            if (message.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR &&
                                resourceErrors++ < 20)
                                RuntimeLog.event("sheet.web", "JS error line=${message.lineNumber()}")
                            return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean =
                            if (request.isForMainFrame) !officialHttps(request.url.toString())
                            else request.url.scheme != "https"
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (url != null && officialHttps(url)) {
                                view?.evaluateJavascript(SHEET_PRESENTATION_CSS, null)
                                // SPA score data is asynchronous; sample layout after rendering, not just
                                // onPageFinished. No document text, score content or URLs are logged.
                                view?.let { web ->
                                    listOf(1500L, 6000L).forEach { delay ->
                                        web.postDelayed({
                                            if (web.isAttachedToWindow && officialHttps(web.url.orEmpty()))
                                                web.evaluateJavascript(SHEET_LAYOUT_DIAGNOSTIC) { result ->
                                                    RuntimeLog.event("sheet.layout", "delayMs=$delay ${result.orEmpty().take(512)}")
                                                }
                                        }, delay)
                                    }
                                }
                            }
                            loading = false
                        }
                        override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest, errorResponse: android.webkit.WebResourceResponse?) {
                            if (request.isForMainFrame || resourceErrors++ < 20)
                                RuntimeLog.event("sheet.http", "main=${request.isForMainFrame} status=${errorResponse?.statusCode}")
                            if (request.isForMainFrame) { failed = true; loading = false }
                        }
                        override fun onReceivedError(view: WebView?, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame || resourceErrors++ < 20)
                                RuntimeLog.event("sheet.network", "main=${request.isForMainFrame} code=${error.errorCode}")
                            if (request.isForMainFrame) { failed = true; loading = false }
                        }
                    }
                    if (officialHttps(url)) loadUrl(url) else { failed = true; loading = false }
                }
            }, onRelease = { it.stopLoading(); it.destroy() }, update = {})
        }
        if (loading && !failed) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LoadingNote(stringResource(R.string.sheet_render_loading))
        }
        if (failed) Column(Modifier.align(Alignment.Center).background(LocalGlassColors.current.elevatedBackground).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            InfoNote(stringResource(R.string.sheet_render_error))
            AppButton(onClick = { reload++; failed = false; loading = true }) { Text(stringResource(R.string.ui_retry)) }
        }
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
    val audio = MusicRuntime.player(context)
    if (audio.lanGuestActive) {
        AppAlertDialog(onDismissRequest = onClose, title = "MV",
            message = stringResource(R.string.lan_guest_blocked)) {
            AppButton(onClick = onClose) { Text(stringResource(R.string.ui_close)) }
        }
        return
    }
    var qualities by remember(mv) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selected by remember(mv) { mutableStateOf("") }
    var url by remember(mv) { mutableStateOf("") }
    var urls by remember(mv) { mutableStateOf<List<String>>(emptyList()) }
    var error by remember(mv) { mutableStateOf("") }
    var loading by remember(mv) { mutableStateOf(true) }
    var retry by remember(mv) { mutableIntStateOf(0) }
    var fullscreen by remember(mv) { mutableStateOf(false) }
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
    Dialog(onDismissRequest = { if (fullscreen) fullscreen = false else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
      val dialogWindow = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
      DisposableEffect(dialogWindow, fullscreen) {
          val window = dialogWindow
          val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
          if (fullscreen) {
              controller?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
              controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
          }
          onDispose { if (fullscreen) controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
      }
      CompositionLocalProvider(LocalTransparentBackgroundControls provides false) {
        BoxWithConstraints(Modifier.fillMaxSize().background(if (fullscreen) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.Transparent),
            contentAlignment = Alignment.Center) {
          Column(Modifier.fillMaxWidth().then(if (fullscreen) Modifier.fillMaxHeight() else Modifier.widthIn(max = 520.dp))
              .background(if (fullscreen) androidx.compose.ui.graphics.Color.Black else LocalGlassColors.current.elevatedBackground)
              .safeDrawingPadding().padding(if (fullscreen) 0.dp else 16.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!fullscreen) Text("MV · ${song.title}", style = AppTypography.headline, color = LocalGlassColors.current.content)
        if (!fullscreen && qualities.isNotEmpty()) AppWrappingChoices(qualities.map { it.second to it.first }, selected, {
            if (selected != it) { url = ""; error = ""; selected = it }
        })
        if (loading) LoadingNote(stringResource(R.string.mv_loading))
        if (error.isNotBlank()) { InfoNote(error); AppButton(onClick = { retry++ }) { Text(stringResource(R.string.ui_retry)) } }
        if (url.isNotBlank() && loadedGeneration == retry) {
            key(url) {
                AndroidView(modifier = Modifier.fillMaxWidth().then(if (fullscreen) Modifier.weight(1f) else Modifier.height(230.dp)), factory = { ctx ->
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
        if (url.isNotBlank()) AppButton(modifier = Modifier.fillMaxWidth(), onClick = { fullscreen = !fullscreen }) {
            Text(androidx.compose.ui.res.stringResource(if (fullscreen) R.string.mv_exit_fullscreen else R.string.mv_fullscreen))
        }
        if (!fullscreen) AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text(stringResource(R.string.mv_back)) }
          }
        }
      }
    }
}

private const val SHEET_PRESENTATION_CSS = """
(function() {
  // MD3Music uses CSS-module substring selectors. Restrict the port to the
  // top promotional banner; preserve open_pulu_tips, song_info, doc-top-msg-bar,
  // page_handle, bottom_select and all authorization / purchase / viewing gates.
  if (!document.getElementById('nlmusic-sheet-presentation')) {
    var style = document.createElement('style');
    style.id = 'nlmusic-sheet-presentation';
    style.textContent = '[class*="mod_navigation_title_bar"][class*="mod_navigation_share"] { display: none !important; }';
    (document.head || document.documentElement).appendChild(style);
  }
  requestAnimationFrame(function() {
    window.dispatchEvent(new Event('resize'));
    requestAnimationFrame(function() { window.dispatchEvent(new Event('resize')); });
  });
})();
"""

private const val SHEET_LAYOUT_DIAGNOSTIC = """
(function() {
  function visibleCount(selector) {
    return Array.from(document.querySelectorAll(selector)).slice(0, 500).filter(function(node) {
      var r = node.getBoundingClientRect();
      return r.width > 0 && r.height > 0 && getComputedStyle(node).visibility !== 'hidden';
    }).length;
  }
  return JSON.stringify({ viewportW: window.innerWidth, viewportH: window.innerHeight,
    documentH: document.documentElement.scrollHeight, canvas: visibleCount('canvas'),
    svg: visibleCount('svg'), images: visibleCount('img'), iframe: visibleCount('iframe'),
    ready: document.readyState });
})();
"""
