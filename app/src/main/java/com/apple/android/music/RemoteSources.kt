package com.apple.android.music

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit
import okhttp3.Request

/**
 * Always-on cloud source URL index, independent from user-editable sources.
 * Each HTTPS JS URL is fetched only when resolving a track through UserApiEngine.
 * Remote code is untrusted; the bridge constrains network operations but does not
 * provide the same isolation guarantees as a separate-process JavaScript sandbox.
 */
class RemoteSources(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("cloud_source_index", Context.MODE_PRIVATE)
    private val indexUrl = "https://www.nailong.link/nlmusic/yinyuan.md"
    @Volatile private var entries: List<String> = parseIndex(
        runCatching { prefs.getString("urls", "") }.getOrNull() ?: "")

    private val refreshLock = Mutex()
    @Volatile private var lastSuccessMs = 0L
    @Volatile internal var revision = 0L
        private set
    val sourceUrls: List<String> get() = entries.toList()
    data class IndexSnapshot(val urls: List<String>, val lastSuccess: Long, val issue: String = "", val cached: Boolean = false)
    private val indexState = MutableStateFlow(IndexSnapshot(entries,
        prefs.getLong("lastSuccessWallMs", 0L), cached = entries.isNotEmpty()))
    val indexUpdates = indexState.asStateFlow()
    @Volatile var lastRefreshIssue: String = ""
        private set

    private fun reportIssue(issue: String) {
        lastRefreshIssue = issue
        indexState.value = indexState.value.copy(issue = issue, cached = entries.isNotEmpty())
    }

    suspend fun refresh(interactive: Boolean = false, force: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            if (!interactive) InteractionNetworkGate.awaitIdle()
            val observedRevision = revision
            refreshLock.withLock {
                if (revision != observedRevision) return@withLock true
                val now = android.os.SystemClock.elapsedRealtime()
                if (!force && lastSuccessMs > 0L && now - lastSuccessMs < 30_000L && entries.isNotEmpty())
                    return@withLock true
                RuntimeLog.event("source.index", "refresh force=$force cached=${entries.size} revision=$revision")
                try {
                    val request = Request.Builder().url(indexUrl)
                        .header("User-Agent", "NLmusic/Android LX UserApi")
                        .header("Accept", "text/markdown,text/plain,*/*")
                        .header("Cache-Control", "no-cache").build()
                    SourceTransport.client(7_000, 9_000, redirects = true).newBuilder()
                        .callTimeout(SourceResolutionPolicy.INDEX_MS, TimeUnit.MILLISECONDS)
                        .build().newCall(request).execute().use { response ->
                            if (!response.isSuccessful) {
                                reportIssue("云端音源清单返回 HTTP ${response.code}")
                                RuntimeLog.event("source.index", "HTTP=${response.code} cacheRetained=${entries.size}")
                                return@withLock false
                            }
                            val body = response.body ?: throw java.io.IOException("云端音源清单为空")
                            val bytes = body.byteStream().use {
                                InteractionNetworkGate.readLimited(it, 128 * 1024, false)
                            }
                            if (bytes.size > 128 * 1024) throw java.io.IOException("云端音源清单超出 128 KiB 限制")
                            val parsed = parseIndex(bytes.toString(Charsets.UTF_8))
                            if (parsed.isEmpty()) {
                                reportIssue("云端音源清单没有有效 HTTPS .js 地址")
                                RuntimeLog.event("source.index", "no valid script links; retained=${entries.size}")
                                return@withLock false
                            }
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            entries = parsed
                            // The same list URL can serve new script bytes; each actual refresh invalidates old bundles.
                            revision++
                            FailedAudioAddresses.clear()
                            RuntimeLog.event("source.index", "HTTP=${response.code} entries=${parsed.size} revision=$revision")
                            lastSuccessMs = android.os.SystemClock.elapsedRealtime()
                            lastRefreshIssue = ""
                            val successAt = System.currentTimeMillis()
                            prefs.edit().putString("urls", parsed.joinToString("\n"))
                                .putLong("lastSuccessWallMs", successAt).apply()
                            indexState.value = IndexSnapshot(parsed.toList(), successAt)
                            true
                        }
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) {
                    RuntimeLog.error("source.index", "refresh failed retained=${entries.size}", error)
                    reportIssue("云端音源清单访问失败：" + LxHttpPolicy.failure(error))
                    false
                }
            }
        }

    companion object {
        /** Cloud index is Markdown, while cached values are plain URLs. Accept both
         * bare links and [source](https://host/source.js) without treating headings as URLs. */
        internal fun parseIndex(text: String): List<String> {
            if (text.take(512).contains("<html", ignoreCase = true)) return emptyList()
            val urls = Regex("""https://[^\s<>"'`)\]]+""", RegexOption.IGNORE_CASE)
            return text.lineSequence()
                .filterNot { it.trimStart().startsWith("#") }
                .flatMap { line -> urls.findAll(line).map { it.value }.asSequence() }
                .map { it.trimEnd('.', ',', ';') }
                .filter(::isValidJsUrl).distinct().take(512).toList()
        }

        fun isValidJsUrl(value: String): Boolean = try {
            val u = Uri.parse(value.trim())
            SafeNet.validHttps(value) && u.path?.endsWith(".js", true) == true &&
                value.length <= 2048
        } catch (_: Exception) { false }
    }
}
