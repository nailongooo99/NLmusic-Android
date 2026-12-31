package com.apple.android.music

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.glasmioColorScheme
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import java.io.ByteArrayInputStream

/**
 * Android host for provider-hosted verification and the authorized myMusic SDK
 * challenge. Both modes isolate the browser, preserve the original login attempt,
 * support user-driven verification and cancel cleanly.
 *
 * The activity runs in its own non-exported process and WebView data directory.
 * It returns only non-account cookie state scoped to the original poll request,
 * through a memory-only callback. It never claims the account was authenticated.
 */
internal class PassportVerificationActivity : ComponentActivity() {
    companion object {
        private var suffixInitialized = false
        private var active = false
    }

    private val main = Handler(Looper.getMainLooper())
    private var ownsSession = false
    private var finished = false
    private var view: WebView? by mutableStateOf(null)
    private var status by mutableStateOf("正在初始化独立验证会话…")
    private var pageReady by mutableStateOf(false)
    private var attemptId: String? = null
    private var receiver: ResultReceiver? = null
    private var deadline = 0L
    private var initialPage: String? = null
    private var sdkDecision: String? = null
    private var sdkGeneralParams: String? = null
    private var sdkStarted = false
    private var sdkWaiting = false
    private val sdkMode: Boolean get() = sdkDecision != null
    private val pageTimeout = Runnable {
        if (!finished && !pageReady) {
            view?.stopLoading()
            status = "官方验证页面加载超时，可在本次会话内重新加载"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { RuntimeLog.install(applicationContext) }
        runCatching { CrashReportStore.install(applicationContext) }
        setResult(Activity.RESULT_CANCELED)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState != null || active) {
            finish()
            return
        }
        val id = intent.getStringExtra("attempt")
        val address = PassportVerificationPolicy.page(intent.getStringExtra("url"))
        val decision = intent.getStringExtra("sdk_decision")
        val general = intent.getStringExtra("sdk_general_params")
        val seeds = intent.getStringArrayListExtra("cookies").orEmpty()
        val seedUrls = intent.getStringArrayListExtra("seed_urls").orEmpty()
        val callback = androidx.core.content.IntentCompat.getParcelableExtra(
            intent, "verification_receiver", ResultReceiver::class.java)
        deadline = intent.getLongExtra("deadline_elapsed", 0L)
        intent.removeExtra("url")
        intent.removeExtra("sdk_decision")
        intent.removeExtra("sdk_general_params")
        intent.removeExtra("cookies")
        intent.removeExtra("seed_urls")
        intent.removeExtra("verification_receiver")
        if (id.isNullOrBlank() || address == null || callback == null ||
            (decision == null) != (general == null) ||
            (decision != null && (address != SodaVerificationHost.ORIGIN ||
                !SodaVerificationHost.validEnvelope(decision, general.orEmpty()))) ||
            deadline <= SystemClock.elapsedRealtime() ||
            seeds.size != seedUrls.size || seeds.size > 24 ||
            seeds.sumOf { it.length } + seedUrls.sumOf { it.length } > 32000 ||
            seeds.indices.any { index ->
                val seedUrl = seedUrls[index]
                val target = seedUrl.toHttpUrlOrNull()
                val cookie = target?.let { Cookie.parse(it, seeds[index]) }
                seedUrl !in setOf(address, PassportCookieHandoff.POLL_URL) ||
                    target == null || cookie == null || !cookie.secure ||
                    !cookie.matches(target) || (decision == null && PassportCookieHandoff.accountName(cookie.name))
            }) {
            finish()
            return
        }
        attemptId = id
        receiver = callback
        initialPage = address
        sdkDecision = decision
        sdkGeneralParams = general
        setResult(Activity.RESULT_CANCELED, Intent().putExtra("attempt", id))
        main.postDelayed({ if (!finished) finish() },
            (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
        val preferences = Preferences(
            uiStyle = intent.getStringExtra("style") ?: "ColorOS流体",
            theme = intent.getStringExtra("appearance") ?: "跟随系统",
            themeColor = intent.getStringExtra("themeColor") ?: "默认白色",
            monetEnabled = intent.getBooleanExtra("monet", false),
            monetWallpaper = intent.getBooleanExtra("wallpaper", true),
            customAccent = intent.getStringExtra("accent") ?: "#0088FF",
        )
        try {
            if (!suffixInitialized) {
                WebView.setDataDirectorySuffix("passport_verification")
                suffixInitialized = true
            }
        } catch (_: Exception) {
            // Never fall back to the main application's WebView/cookie store.
            finish()
            return
        }
        active = true
        ownsSession = true
        setContent {
            val content: @Composable () -> Unit = { VerificationContent() }
            if (preferences.uiStyle == "ColorOS流体") {
                ColorOsFluidTheme(preferences, false, content)
            } else {
                val dark = when (preferences.theme) {
                    "暗色" -> true
                    "亮色" -> false
                    else -> isSystemInDarkTheme()
                }
                val colors = ThemeColors.iosColors(preferences, dark)
                GlasmioTheme(isDark = dark, colors = colors,
                    colorScheme = glasmioColorScheme(dark, colors.accent),
                    appearance = io.github.neoruaa.glasmio.core.GlassAppearance(
                        liquidGlassEnabled = false, reduceTransparency = true),
                    content = {
                        GlasmioBackdropProvider(emptyBackdrop()) { content() }
                    })
            }
        }
        main.postDelayed({
            if (!finished && view == null) status = "验证会话初始化超时，请取消并重新扫码"
        }, 20000L)
        try {
            val manager = CookieManager.getInstance()
            manager.setAcceptCookie(true)
            manager.removeAllCookies {
                if (!finished) {
                    try {
                        WebStorage.getInstance().deleteAllData()
                        setSeeds(manager, address, seedUrls, seeds, 0)
                    } catch (_: Exception) { status = "验证会话初始化失败，请取消后重试" }
                }
            }
        } catch (_: Exception) { status = "设备 WebView 不可用，请取消后重试" }
    }

    // Wait for all scope-preserving Set-Cookie callbacks before loading the page.
    private fun setSeeds(manager: CookieManager, address: String, urls: List<String>,
                         cookies: List<String>, index: Int) {
        if (finished || isFinishing || SystemClock.elapsedRealtime() >= deadline) return
        if (index >= cookies.size) {
            openPage(address)
            return
        }
        manager.setCookie(urls[index], cookies[index]) { accepted ->
            if (!finished) {
                if (accepted) setSeeds(manager, address, urls, cookies, index + 1)
                else status = "验证会话未被浏览器接受，请取消并重新扫码"
            }
        }
    }

    private fun blocked(): WebResourceResponse =
        WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(),
            ByteArrayInputStream(ByteArray(0)))

    private fun openPage(address: String) {
        if (finished || isFinishing || view != null || SystemClock.elapsedRealtime() >= deadline) return
        try {
            // Serve only the bundled SDK document at its existing, exact HTTPS entry.
            // loadDataWithBaseURL can expose a synthetic data: main-frame request to
            // shouldInterceptRequest; our fail-closed filter would answer it with 403.
            val sdkDocument = if (sdkMode) SodaVerificationHost.html(this).toByteArray(Charsets.UTF_8) else null
            val web = WebView(this)
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                if (sdkMode) userAgentString = SodaVerificationHost.USER_AGENT
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                safeBrowsingEnabled = true
                cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, sdkMode)
            if (sdkMode) web.addJavascriptInterface(SdkCompletion(web), "__qishuiAndroidVerify")
            web.webChromeClient = WebChromeClient()
            web.setDownloadListener { _, _, _, _, _ ->
                status = "已阻止验证页面下载文件"
            }
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                    val raw = request.url.toString()
                    val allowed = if (request.isForMainFrame)
                        !sdkMode && PassportVerificationPolicy.page(raw) != null
                    else raw == "about:blank" || PassportVerificationPolicy.resource(raw)
                    if (!allowed && request.isForMainFrame) {
                        pageReady = false
                        status = "已阻止非官方验证地址，请取消并重新扫码"
                    }
                    return !allowed
                }
                override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val raw = request.url.toString()
                    val allowed = if (request.isForMainFrame)
                        if (sdkMode) raw == SodaVerificationHost.ORIGIN
                        else PassportVerificationPolicy.page(raw) != null
                    else PassportVerificationPolicy.resource(raw)
                    if (!allowed) return blocked()
                    if (sdkMode && request.isForMainFrame) {
                        // Never fetch a replacement document from the network, including redirects.
                        // Only this GET is handled; the server challenge and poll remain unchanged.
                        if (!PassportVerificationPolicy.sdkDocument(raw, request.method, request.isRedirect) ||
                            sdkDocument == null) return blocked()
                        return SodaVerificationHost.documentResponse(sdkDocument)
                    }
                    return if (sdkMode) SodaVerificationHost.localAsset(this@PassportVerificationActivity, raw)
                    else null
                }
                override fun onPageStarted(v: WebView, url: String?, favicon: Bitmap?) {
                    pageReady = false
                    main.removeCallbacks(pageTimeout)
                    main.postDelayed(pageTimeout, 25_000L)
                    if (if (sdkMode) url != SodaVerificationHost.ORIGIN
                        else PassportVerificationPolicy.page(url) == null) {
                        v.stopLoading()
                        status = "验证地址未通过安全检查"
                    } else status = if (sdkMode) "正在加载汽水安全验证组件…" else "正在加载平台验证页面…"
                }
                override fun onPageFinished(v: WebView, url: String?) {
                    main.removeCallbacks(pageTimeout)
                    if (sdkMode) {
                        if (url == SodaVerificationHost.ORIGIN && status == "正在加载汽水安全验证组件…")
                            startSdkWhenReady(v)
                    } else if (PassportVerificationPolicy.page(url) != null && status == "正在加载平台验证页面…") {
                        pageReady = true
                        status = "请在平台页面完成验证，再返回继续检查登录状态"
                    }
                }
                override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        main.removeCallbacks(pageTimeout)
                        pageReady = false
                        status = "官方验证页面加载失败，请检查网络后重新扫码"
                    }
                }
                override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) {
                        main.removeCallbacks(pageTimeout)
                        pageReady = false
                        status = "官方验证页面不可用（HTTP ${response.statusCode}）"
                    }
                }
                override fun onRenderProcessGone(v: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    pageReady = false
                    status = "验证页面进程已退出，请重新扫码"
                    if (view === v) view = null
                    runCatching {
                        (v.parent as? ViewGroup)?.removeView(v)
                        v.destroy()
                    }
                    finish()
                    return true
                }
                override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) {
                    handler.cancel()
                    main.removeCallbacks(pageTimeout)
                    pageReady = false
                    status = "验证页面 TLS 证书异常，已停止加载"
                }
            }
            view = web
            web.loadUrl(if (sdkMode) SodaVerificationHost.ORIGIN else address)
        } catch (_: Exception) { status = "无法打开官方验证页面，请取消并重新扫码" }
    }

    /** Only a completion flag crosses the JS bridge. The account is still
     * accepted exclusively by a fresh server poll and profile check. */
    @androidx.annotation.Keep
    private inner class SdkCompletion(private val browser: WebView) {
        @android.webkit.JavascriptInterface
        fun complete(success: Boolean, message: String) {
            main.post {
                if (finished || isFinishing || !sdkStarted || view !== browser || !sdkMode) return@post
                if (SystemClock.elapsedRealtime() >= deadline) { finish(); return@post }
                if (success) {
                    pageReady = true
                    status = "安全验证已完成，正在检查平台确认结果…"
                    returnVerification()
                } else {
                    // Do not display untrusted SDK response text or expose it to logs.
                    status = "安全验证未完成，请取消并重新扫码"
                    pageReady = false
                    sdkStarted = false
                }
            }
        }
    }

    private fun startSdkWhenReady(browser: WebView) {
        if (sdkStarted || sdkWaiting || finished) return
        sdkWaiting = true
        val end = minOf(deadline, SystemClock.elapsedRealtime() + 60_000L)
        fun poll() {
            if (finished || isFinishing || view !== browser || !sdkWaiting) return
            if (SystemClock.elapsedRealtime() >= end) {
                sdkWaiting = false
                status = "安全验证组件加载超时，请取消并重新扫码"
                return
            }
            browser.evaluateJavascript("(window.bdms && typeof window.__runSecondVerify === 'function') ? '1' : '0'") { ready ->
                if (finished || isFinishing || view !== browser || !sdkWaiting) return@evaluateJavascript
                if (ready == "\"1\"") {
                    val decision = sdkDecision ?: return@evaluateJavascript
                    val params = sdkGeneralParams ?: return@evaluateJavascript
                    sdkWaiting = false
                    sdkStarted = true
                    status = "请在下方完成汽水安全验证"
                    // JSON quote + JSON.parse avoids inserting server strings as executable source.
                    val script = "window.__runSecondVerify(JSON.parse(" +
                        org.json.JSONObject.quote(decision) + "), {generalParams:JSON.parse(" +
                        org.json.JSONObject.quote(params) + ")})"
                    browser.evaluateJavascript(script, null)
                } else main.postDelayed({ poll() }, 250L)
            }
        }
        poll()
    }

    private fun returnVerification() {
        val id = attemptId ?: return
        val callback = receiver ?: return
        if (SystemClock.elapsedRealtime() >= deadline) { finish(); return }
        try {
            val header = PassportCookieHandoff.sanitized(
                CookieManager.getInstance().getCookie(PassportCookieHandoff.POLL_URL))
            val payload = Bundle().apply {
                putString("attempt", id)
                putString("poll_cookies", header)
            }
            callback.send(Activity.RESULT_OK, payload)
            // ActivityResult carries the ID only, never session data.
            setResult(Activity.RESULT_OK, Intent().putExtra("attempt", id))
            pageReady = false
            receiver = null
            finish()
        } catch (_: Exception) {
            status = "无法恢复原扫码会话，请取消后重试"
        }
    }

    @Composable
    private fun VerificationContent() {
        val colors = LocalGlassColors.current
        BackHandler { finish() }
        Column(Modifier.fillMaxSize().background(colors.groupedBackground)
            .statusBarsPadding().navigationBarsPadding().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_2a8d11a1f3f9), style = AppTypography.title2, color = colors.content)
            Text(status, style = AppTypography.subheadline, color = colors.secondaryContent)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                view?.let { browser -> AndroidView(factory = { browser }, modifier = Modifier.fillMaxSize()) }
            }
            if (!sdkMode) {
                AppButton(onClick = { returnVerification() }, enabled = pageReady,
                    modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_ef8706240c54)) }
                if (view != null && !pageReady && (status.contains("加载失败") ||
                        status.contains("加载超时") || status.contains("页面不可用"))) {
                    AppButton(onClick = {
                        val address = initialPage ?: return@AppButton
                        if (SystemClock.elapsedRealtime() < deadline) view?.loadUrl(address)
                    }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_audit_d86cc5ed4ec9)) }
                }
            }
            AppButton(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.localized_11228b61c529)) }
        }
    }

    override fun onPause() {
        runCatching { view?.onPause() }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (ownsSession && SystemClock.elapsedRealtime() >= deadline) {
            finish()
            return
        }
        runCatching { view?.onResume() }
    }

    override fun onDestroy() {
        finished = true
        receiver = null
        initialPage = null
        sdkDecision = null
        sdkGeneralParams = null
        sdkStarted = false
        sdkWaiting = false
        main.removeCallbacksAndMessages(null)
        view?.let { web ->
            runCatching {
                (web.parent as? ViewGroup)?.removeView(web)
                web.removeJavascriptInterface("__qishuiAndroidVerify")
                web.stopLoading()
                web.clearHistory()
                web.clearCache(true)
                web.destroy()
            }
        }
        view = null
        if (ownsSession) {
            // No other activity uses this process's cookie/storage partition.
            try {
                WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies {
                    // Do not perform synchronous cookie disk flushing on the UI thread.
                    // Every new isolated session clears the store before inserting its seeds.
                    active = false
                }
            } catch (_: Exception) { active = false }
        }
        attemptId = null
        super.onDestroy()
    }
}
