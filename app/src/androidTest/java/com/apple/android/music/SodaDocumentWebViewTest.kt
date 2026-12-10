package com.apple.android.music

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class SodaDocumentWebViewTest {
    @Test fun localDocumentLoadsWithoutDataNavigation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val latch = CountDownLatch(1)
        val result = AtomicReference<String?>()
        val browser = AtomicReference<WebView?>()
        instrumentation.runOnMainSync {
            val view = WebView(instrumentation.targetContext)
            browser.set(view)
            view.settings.javaScriptEnabled = true
            view.settings.allowFileAccess = false
            view.settings.allowContentAccess = false
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse {
                    if (request.isForMainFrame &&
                        PassportVerificationPolicy.sdkDocument(request.url.toString(), request.method, request.isRedirect)) {
                        return SodaVerificationHost.documentResponse(
                            "<!doctype html><html><body>fixture</body></html>".toByteArray(Charsets.UTF_8))
                    }
                    return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden",
                        emptyMap(), java.io.ByteArrayInputStream(byteArrayOf()))
                }
                override fun onPageFinished(v: WebView, url: String?) {
                    if (url != SodaVerificationHost.ORIGIN) return
                    v.evaluateJavascript("location.origin + '|' + document.body.textContent") {
                        result.set(it)
                        latch.countDown()
                    }
                }
            }
            view.loadUrl(SodaVerificationHost.ORIGIN)
        }
        try {
            assertTrue("WebView did not finish", latch.await(15, TimeUnit.SECONDS))
            assertEquals("\"https://api.qishui.com|fixture\"", result.get())
        } finally {
            instrumentation.runOnMainSync { browser.get()?.destroy() }
        }
    }
}
