package com.apple.android.music

import android.content.Context
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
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

internal val announcementReadHash = stringPreferencesKey("readHash")
private val Context.announcementReceiptStore by preferencesDataStore(
    name = "nailong_announcement_receipt",
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, "nailong_announcements", setOf("readHash")))
    },
)

/** Store the read receipt in app-owned persistent preferences, outside clearable caches.
 * A changed remote Markdown SHA-256 is a NEW unread announcement. 404 is never "read". */
internal class AnnouncementRepository(context: Context) {
    private val app = context.applicationContext
    private val store = app.announcementReceiptStore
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
    private var dismissRevision = 0L

    private fun hash(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun openManual() { visible = true }
    fun dismiss() { dismissRevision++; visible = false } // On HTTP errors this must NOT set a read receipt.
    suspend fun acknowledge() {
        if (content.isBlank() || currentHash.isBlank()) return
        val acknowledgedHash = currentHash
        // DataStore completes only after the durable write succeeds.
        store.edit { it[announcementReadHash] = acknowledgedHash }
        if (currentHash == acknowledgedHash) dismiss()
    }

    suspend fun check(force: Boolean = false) {
        if (loading) return
        val revision = dismissRevision
        loading = true
        error = ""
        try {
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
            }
            currentHash = if (content.isBlank()) "" else hash(content)
            // A corrupt or unavailable receipt must not mark a new notice as read.
            val readHash = try { store.data.first()[announcementReadHash].orEmpty() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { "" }
            val unread = currentHash.isNotBlank() && readHash != currentHash
            if (revision == dismissRevision) visible = visible || force || unread || (content.isBlank() && error.isNotBlank())
        } finally { loading = false }
    }
}

@Composable
internal fun AnnouncementDialog(repo: AnnouncementRepository) {
    if (!repo.visible) return
    val scope = rememberCoroutineScope()
    var commitError by remember { mutableStateOf("") }
    var savingReceipt by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val bodyHeight = with(density) {
        val height = window.height.toDp()
        minOf(height * 0.62f, height - 150.dp)
    }.coerceIn(48.dp, 480.dp)
    AppAlertDialog(
        title = "NLmusic公告",
        onDismissRequest = { if (repo.content.isBlank() && !repo.loading) repo.dismiss() },
        buttons = listOf(GlasmioAlertButtonSpec(
            label = if (repo.content.isBlank() || repo.loading) "关闭" else "确认",
            enabled = !savingReceipt,
            onClick = {
                if (repo.content.isBlank() || repo.loading) repo.dismiss()
                else if (!savingReceipt) {
                    savingReceipt = true
                    commitError = ""
                    scope.launch {
                        try { repo.acknowledge() }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { commitError = "保存已读状态失败，请重试" }
                        finally { savingReceipt = false }
                    }
                }
            }
        ))
    ) {
        Column(Modifier.fillMaxWidth().height(bodyHeight).verticalScroll(rememberScrollState(), flingBehavior = appScrollFlingBehavior()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (repo.loading) Text(androidx.compose.ui.res.stringResource(R.string.ui_loading_announcement), style = AppTypography.subheadline)
            if (repo.error.isNotBlank()) Text(repo.error,
                color = LocalGlassColors.current.secondaryContent, style = AppTypography.footnote)
            if (repo.content.isNotBlank()) MarkdownContent(repo.content, ANNOUNCEMENT_URL, selectable = false)
            if (commitError.isNotBlank()) Text(commitError, style = AppTypography.footnote)
            if (repo.error.isNotBlank()) AppButton(onClick = {
                scope.launch { repo.check(force = true) }
            }, enabled = !repo.loading, modifier = Modifier.fillMaxWidth()) { Text(androidx.compose.ui.res.stringResource(R.string.ui_reload_announcement)) }
        }
    }
}
