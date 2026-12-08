package com.apple.android.music

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import kotlin.coroutines.resume

/** The bundled, trusted LX QRC implementation uses a network-disabled WebView.
 * Only hex data is passed to the fixed JS function; no remote scripts or bridge interfaces.
 * [PERF-P0-2/5] The decode script is cached in-process and a single hidden WebView is reused
 * across calls, so lyric pages no longer pay a full WebView create/destroy + asset read cycle.
 */
internal object QrcDecoder {
    // [PERF-P0-2] Assets are immutable; read the decoder once per process on IO.
    @Volatile private var cachedScript: String? = null
    private val scriptLock = Any()
    private fun decodeScript(context: Context): String {
        cachedScript?.let { return it }
        return synchronized(scriptLock) {
            cachedScript ?: context.assets.open("lx-qrc-decode.js")
                .bufferedReader().use { it.readText() }.also { cachedScript = it }
        }
    }

    // [PERF-P0-2/5] One reusable hidden WebView, confined to the main looper. Access is
    // serialized so concurrent decode requests cannot interleave JS evaluations.
    private val webGate = Mutex()
    private var web: WebView? = null
    private var pageReady: CompletableDeferred<Unit>? = null

    private fun ensureWeb(context: Context): Pair<WebView, CompletableDeferred<Unit>> {
        web?.let { existing -> return existing to pageReady!! }
        val w = WebView(context.applicationContext)
        w.settings.apply {
            javaScriptEnabled = true
            blockNetworkLoads = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
        }
        val ready = CompletableDeferred<Unit>()
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                if (!ready.isCompleted) ready.complete(Unit)
            }
        }
        web = w
        pageReady = ready
        w.loadDataWithBaseURL(null, "<html><body></body></html>", "text/html", "UTF-8", null)
        return w to ready
    }

    /** Called on the main looper only; a failed/stuck page forces a clean recreate next time. */
    private fun resetWeb() {
        val w = web ?: return
        runCatching { w.stopLoading(); w.destroy() }
        web = null
        pageReady = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun decode(context: Context, values: List<String>): List<String> {
        val inputs = values.map {
            it.takeIf { s -> s.length in 16..524288 && s.length % 16 == 0 && s.matches(Regex("[a-fA-F0-9]+")) }.orEmpty()
        }
        if (inputs.all { it.isEmpty() }) return inputs
        val js = withContext(Dispatchers.IO) { decodeScript(context.applicationContext) }
        // [PERF-P0-1/2] Only the JS evaluation touches WebView; asset reading and result
        // parsing stay on IO, and the reusable WebView is never destroyed on the hot path.
        val output = withContext(Dispatchers.Main.immediate) {
            webGate.withLock {
                try {
                    withTimeout(15_000) {
                        val (w, ready) = ensureWeb(context.applicationContext)
                        ready.await()
                        suspendCancellableCoroutine<String> { continuation ->
                            val input = JSONArray(inputs).toString()
                            w.evaluateJavascript(
                                "(function(){ $js\nreturn JSON.stringify($input.map(decodeQrcBytes)); })()"
                            ) { value ->
                                if (continuation.isActive) continuation.resume(value ?: "null")
                            }
                        }
                    }
                } catch (cancel: CancellationException) {
                    resetWeb()
                    throw cancel
                } catch (e: Exception) {
                    resetWeb()
                    throw e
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
