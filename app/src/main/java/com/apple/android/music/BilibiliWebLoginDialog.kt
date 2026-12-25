package com.apple.android.music

import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Official hosted password/SMS and human verification. No password or CAPTCHA data is read by NLmusic. */
@Composable
internal fun BilibiliWebLoginDialog(onSaved: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var view by remember { mutableStateOf<WebView?>(null) }
    fun clearWebSession() {
        val cookies=CookieManager.getInstance()
        for(name in listOf("SESSDATA","bili_jct","DedeUserID","DedeUserID__ckMd5","sid")) {
            for(host in listOf("passport.bilibili.com","api.bilibili.com","www.bilibili.com")) {
                cookies.setCookie("https://$host/", "$name=; Max-Age=0; Path=/; Secure")
                cookies.setCookie("https://$host/", "$name=; Max-Age=0; Domain=.bilibili.com; Path=/; Secure")
            }
        }
        cookies.flush()
    }
    DisposableEffect(Unit) {
        onDispose {
            view?.apply { stopLoading(); destroy() }
            clearWebSession()
        }
    }
    AppAlertDialog(onDismissRequest = { if (!busy) onClose() }, title = "哔哩哔哩官方登录",
        message = "在官方网页选择密码登录或短信登录，完成安全验证后点击确认。NLmusic 不读取密码。") {
        Column(Modifier.fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            AndroidView(factory = { context ->
                WebView(context).apply {
                    view = this
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.saveFormData = false
                    importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                            val host = request.url.host.orEmpty().lowercase(java.util.Locale.ROOT)
                            return request.isForMainFrame && (request.url.scheme != "https" ||
                                !(host == "bilibili.com" || host.endsWith(".bilibili.com")))
                        }
                    }
                    loadUrl("https://passport.bilibili.com/login")
                }
            }, modifier=Modifier.fillMaxWidth().height(320.dp))
            if (error.isNotBlank()) InfoNote(error)
            AppButton(modifier=Modifier.fillMaxWidth(), enabled=!busy, onClick={
                busy=true; error=""
                scope.launch {
                    try {
                        val cookie = CookieManager.getInstance().getCookie("https://api.bilibili.com/").orEmpty()
                        BilibiliProvider.authorizeWeb(cookie)
                        onSaved()
                    } catch (c: CancellationException) { throw c }
                    catch (_: Exception) { error="未取得有效授权。请登录并完成官方验证，或改用扫码登录。" }
                    finally { busy=false }
                }
            }) { Text(if (busy) "验证中…" else "确认并保存登录态") }
            AppButton(modifier=Modifier.fillMaxWidth(), enabled=!busy, onClick=onClose) { Text(androidx.compose.ui.res.stringResource(R.string.localized_572cf45ba436)) }
        }
    }
}
