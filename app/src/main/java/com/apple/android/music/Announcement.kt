package com.apple.android.music

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

internal const val ANNOUNCEMENT_URL = "https://www.nailong.link/nlmusic/gonggao.md"

/** Store the read receipt in app-owned persistent preferences, outside clearable caches.
 * A changed remote Markdown SHA-256 is a NEW unread announcement. 404 is never "read". */
internal class AnnouncementRepository(context: Context) {
    private val app = context.applicationContext
    private val store = app.getSharedPreferences("nailong_announcements", Context.MODE_PRIVATE)
    private val offlineFile = File(app.filesDir, "nailong_announcement.md")
    var content by mutableStateOf("")
        private set
    var error by mutableStateOf("")
        private set
    var loading by mutableStateOf(false)
        private set
    var visible by mutableStateOf(false)
        private set
    private var currentHash = ""

    private fun hash(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun openManual() { visible = true }
    fun dismiss() { visible = false } // On HTTP errors this must NOT set a read receipt.
    fun acknowledge() {
        if (content.isBlank() || currentHash.isBlank()) return
        check(store.edit().putString("readHash", currentHash).commit()) { "无法保存公告已读状态" }
        visible = false
    }

    suspend fun check(force: Boolean = false) {
        loading = true
        error = ""
        try {
            val remote = withContext(Dispatchers.IO) {
                val bytes = SafeNet.read(ANNOUNCEMENT_URL, 256 * 1024)
                val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
                require(text.isNotBlank() && !text.startsWith("<html", true) &&
                    !text.startsWith("<!DOCTYPE", true)) { "公告不是有效的 Markdown 文本" }
                runCatching { offlineFile.writeText(text, Charsets.UTF_8) }
                text
            }
            content = remote
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            error = "公告暂时无法加载（${failure.message.orEmpty().take(90)}），可重试。"
            // Cached copy is in filesDir rather than cacheDir; a previously read
            // copy may be shown manually without demanding re-acknowledgment.
            content = withContext(Dispatchers.IO) {
                runCatching { offlineFile.takeIf { it.isFile && it.length() <= 256 * 1024 }
                    ?.readText(Charsets.UTF_8).orEmpty() }.getOrDefault("")
            }
        } finally { loading = false }
        currentHash = if (content.isBlank()) "" else hash(content)
        // A corrupted SharedPreferences value can be ClassCastException. A broken
        // announcement receipt should be treated as unread, never as an app crash.
        val readHash = runCatching { store.getString("readHash", "") }.getOrNull().orEmpty()
        val unread = currentHash.isNotBlank() && readHash != currentHash
        visible = force || unread || (content.isBlank() && error.isNotBlank())
    }
}

@Composable
internal fun AnnouncementDialog(repo: AnnouncementRepository) {
    if (!repo.visible) return
    val scope = rememberCoroutineScope()
    var commitError by remember { mutableStateOf("") }
    GlasmioAlertDialog(
        title = "奶龙音乐公告",
        onDismissRequest = {
            // When the server is unavailable allow a later retry, but do not treat
            // dismissing a real unread announcement as consent.
            if (repo.content.isBlank() && !repo.loading) repo.dismiss()
        }
    ) {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (repo.loading) Text("正在获取公告…", style = IosTypography.subheadline)
            if (repo.error.isNotBlank()) Text(repo.error,
                color = LocalGlassColors.current.secondaryContent, style = IosTypography.footnote)
            if (repo.content.isNotBlank()) {
                MarkdownContent(repo.content, ANNOUNCEMENT_URL)
            }
            if (commitError.isNotBlank()) Text(commitError, style = IosTypography.footnote)
            if (repo.error.isNotBlank()) GlasmioButton(onClick = {
                scope.launch { repo.check(force = true) }
            }, enabled = !repo.loading, modifier = Modifier.fillMaxWidth()) { Text("重新加载公告") }
            GlasmioButton(modifier = Modifier.fillMaxWidth(),
                enabled = repo.content.isNotBlank() && !repo.loading,
                onClick = {
                    runCatching { repo.acknowledge() }.onFailure {
                        commitError = "保存已读状态失败，请重试"
                    }
                }) { Text("确认") }
            if (repo.content.isBlank() && !repo.loading) {
                GlasmioButton(onClick = repo::dismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("稍后再试（仍保持未读）")
                }
            }
        }
    }
}
