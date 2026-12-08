package com.apple.android.music

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

    val sourceUrls: List<String> get() = entries.toList()
    @Volatile var lastRefreshIssue: String = ""
        private set

    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        try {
            InteractionNetworkGate.awaitIdle()
            val request = SafeNet.connect(indexUrl, connectTimeoutMs = 7000, readTimeoutMs = 9000)
            request.connectTimeout = 7000
            request.readTimeout = 9000
            request.instanceFollowRedirects = false
            try {
                if (request.responseCode != 200) {
                    lastRefreshIssue = "云端音源清单返回 HTTP ${request.responseCode}"
                    return@withContext false
                }
                val bytes = request.inputStream.use { InteractionNetworkGate.readLimited(it, 128 * 1024) }
                if (bytes.size > 128 * 1024) {
                    lastRefreshIssue = "云端音源清单超出 128 KiB 限制"
                    return@withContext false
                }
                val parsed = parseIndex(bytes.toString(Charsets.UTF_8))
                // Do not overwrite a previously healthy index with an error page / empty payload.
                if (parsed.isEmpty()) {
                    lastRefreshIssue = "云端音源清单没有有效 HTTPS .js 地址"
                    return@withContext false
                }
                lastRefreshIssue = ""
                entries = parsed
                prefs.edit().putString("urls", parsed.joinToString("\n")).apply()
                true
            } finally { request.disconnect() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            lastRefreshIssue = "云端音源清单访问失败：${error.message?.take(100) ?: "连接异常"}"
            false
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
