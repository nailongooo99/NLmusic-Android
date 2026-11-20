package com.apple.android.music

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/** The bundled, trusted LX QRC implementation uses a disposable, network-disabled WebView.
 * Only hex data is passed to the fixed JS function; no remote scripts or bridge interfaces.
 */
internal object QrcDecoder {
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun decode(context: Context, values: List<String>): List<String> {
        val inputs = values.map {
            it.takeIf { s -> s.length in 16..524288 && s.length % 16 == 0 && s.matches(Regex("[a-fA-F0-9]+")) }.orEmpty()
        }
        if (inputs.all { it.isEmpty() }) return inputs
        val js = withContext(Dispatchers.IO) {
            context.assets.open("lx-qrc-decode.js").bufferedReader().use { it.readText() }
        }
        val output = withContext(Dispatchers.Main) {
            withTimeout(15000) {
                suspendCancellableCoroutine<String> { continuation ->
                    val web = WebView(context.applicationContext)
                    val handler = Handler(Looper.getMainLooper())
                    var disposed = false
                    fun dispose() {
                        if (disposed) return
                        disposed = true
                        web.stopLoading()
                        web.destroy()
                    }
                    continuation.invokeOnCancellation { handler.post { dispose() } }
                    web.settings.apply {
                        javaScriptEnabled = true
                        blockNetworkLoads = true
                        allowFileAccess = false
                        allowContentAccess = false
                        domStorageEnabled = false
                    }
                    web.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            if (disposed || !continuation.isActive) return
                            val input = JSONArray(inputs).toString()
                            web.evaluateJavascript("(function(){ $js\nreturn JSON.stringify($input.map(decodeQrcBytes)); })()") { value ->
                                if (continuation.isActive) continuation.resume(value ?: "null")
                                handler.post { dispose() }
                            }
                        }
                    }
                    web.loadDataWithBaseURL(null, "<html><body></body></html>", "text/html", "UTF-8", null)
                }
            }
        }
        return withContext(Dispatchers.IO) {
            val json = JSONArray("[$output]").optString(0)
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val hex = arr.optString(i)
                runCatching {
                    val bytes = ByteArray(hex.length / 2) { j -> hex.substring(j * 2, j * 2 + 2).toInt(16).toByte() }
                    if (bytes.isEmpty()) "" else MusicDetailApi.inflateText(bytes)
                }.getOrDefault("")
            }
        }
    }
}
