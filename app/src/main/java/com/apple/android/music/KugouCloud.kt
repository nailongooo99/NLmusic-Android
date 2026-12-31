package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal data class KugouCloudEntry(val id: String, val title: String, val artist: String, val fileName: String, val durationMs: Long)
internal data class KugouCloudPage(val entries: List<KugouCloudEntry>, val total: Int?, val more: Boolean)

private fun accountArray(root: JSONObject, vararg keys: String): JSONArray {
    val data = root.opt("data")
    if (data is JSONArray) return data
    for (scope in listOfNotNull(data as? JSONObject, root)) {
        for (key in keys) scope.optJSONArray(key)?.let { return it }
    }
    throw IOException("平台未返回支持的数据列表")
}
private fun checkAccountResult(root: JSONObject) {
    require(root.optInt("status", 1) == 1 && root.optInt("error_code", root.optInt("err_code", 0)) == 0)
}
internal fun parseKugouCloud(root: JSONObject, page: Int, size: Int): KugouCloudPage {
    checkAccountResult(root)
    val rows = accountArray(root, "list", "lists", "info", "songs", "data", "items")
    val entries = (0 until rows.length()).mapNotNull { i ->
        val row = rows.optJSONObject(i) ?: return@mapNotNull null
        val hash = row.kgField("hash", "FileHash")
        val id = row.kgField("kv_id").ifBlank { hash }
        if (id.isBlank()) return@mapNotNull null
        val file = row.kgField("filename", "FileName", "name")
        val name = file.replace(Regex("\\.(mp3|flac|wav|ape|m4a|ogg|aac|wma|opus)$", RegexOption.IGNORE_CASE), "")
        val title = row.kgField("songname", "song_name").ifBlank { name.substringAfter(" - ", name) }.ifBlank { "未知歌曲" }
        val artist = row.kgField("singername", "singer", "artist").ifBlank { name.substringBefore(" - ", "") }.ifBlank { "未知歌手" }
        val d = row.kgField("duration", "timelength", "time_length", "timelen").toLongOrNull()?.coerceIn(0L, 86_400_000L) ?: 0
        KugouCloudEntry(id, title, artist, file, if (d in 1..999) d * 1000 else d)
    }.distinctBy { it.id }
    val data = root.optJSONObject("data") ?: root
    val count = sequenceOf("list_count", "total").mapNotNull { data.optString(it).toIntOrNull() }.firstOrNull { it >= 0 }
    val more = if (count != null) page * size < count else rows.length() >= size
    return KugouCloudPage(entries, count ?: if (!more) (page - 1) * size + rows.length() else null, more)
}
internal fun parseKugouHistory(root: JSONObject): List<NeteaseRecentPlay> {
    checkAccountResult(root)
    val rows = accountArray(root, "lists", "info", "list", "songs", "data", "items")
    return (0 until rows.length()).mapNotNull { i ->
        val row = rows.optJSONObject(i) ?: return@mapNotNull null
        val inner = row.optJSONObject("info") ?: row.optJSONObject("song") ?: row.optJSONObject("data") ?: row
        val data = JSONObject(inner.toString())
        if (data.kgField("album_audio_id", "mixsongid").isBlank()) data.put("album_audio_id", row.kgField("mxid"))
        if (data.kgField("songname", "SongName", "filename").isBlank()) data.put("songname", data.kgField("name", "audio_name"))
        val track = MusicCatalogAdapters.kgTrack(data) ?: return@mapNotNull null
        val stamp = row.kgField("ot", "timestamp", "time", "play_time", "last_time").toLongOrNull() ?: 0L
        NeteaseRecentPlay(track, if (stamp in 1..9_999_999_999L) stamp * 1000 else stamp)
    }.distinctBy { it.track.libraryKey to it.playedAtMs }.sortedByDescending { it.playedAtMs }
}

@Composable
internal fun KugouCloudScreen(vault: MusicAccountVault, uid: String?, state: LazyListState,
                              padding: PaddingValues, collapse: () -> Float, active: Boolean) {
    var entries by remember(uid) { mutableStateOf<List<KugouCloudEntry>>(emptyList()) }
    var total by remember(uid) { mutableStateOf<Int?>(null) }
    var page by remember(uid) { mutableIntStateOf(1) }
    var next by remember(uid) { mutableIntStateOf(1) }
    var retry by remember(uid) { mutableIntStateOf(0) }
    var loaded by remember(uid) { mutableStateOf(false) }
    var loading by remember(uid) { mutableStateOf(false) }
    var more by remember(uid) { mutableStateOf(false) }
    var error by remember(uid) { mutableStateOf("") }
    LaunchedEffect(uid, active, page, retry) {
        if (uid == null || !active) return@LaunchedEffect
        loading = true; error = ""
        try {
            val owner = vault.kugouOwner()?.takeIf { it.uid == uid } ?: throw IOException("账号变化")
            val result = runInterruptible(Dispatchers.IO) { KugouAccountAdapter.cloudPage(owner.cookie, page) }
            if (!vault.ownsKugou(owner)) return@LaunchedEffect
            val old = if (page == 1) emptyList() else entries
            val merged = (old + result.entries).distinctBy { it.id }
            if (page > 1 && result.more && merged.size == old.size) throw IOException("重复分页")
            entries = merged
            total = result.total ?: total
            next = page + 1
            more = result.more && next <= 2000
            loaded = true
        } catch (c: CancellationException) { throw c }
        catch (_: Exception) { error = "酷狗云盘同步失败，请检查账号或网络后重试" }
        finally { loading = false }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        contentPadding = padding, verticalArrangement = Arrangement.spacedBy(8.dp), flingBehavior = appScrollFlingBehavior()) {
        item { LargeTitle(androidx.compose.ui.res.stringResource(R.string.localized_28928e9be2d5), collapse) }
        if (uid == null) item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_audit_9dedf133eb50)) }
        else {
            item {
                AppGroupedList {
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_8eb0006a84a5), subtitle = "当前账号 · ID 尾号 ${uid.takeLast(4)}",
                        detail = total?.let { "$it 首" } ?: if (loaded) "已同步 ${entries.size} 首" else "尚未同步", showDisclosure = false)
                    AppListRow(androidx.compose.ui.res.stringResource(R.string.localized_8cc73b9061ea), enabled = active && !loading, onClick = { page = 1; retry++ })
                }
            }
            if (loading) item { LoadingNote(androidx.compose.ui.res.stringResource(R.string.ui_loading_cloud_files)) }
            if (error.isNotBlank()) item {
                InfoNote(error)
                AppButton(onClick = { retry++ }, enabled = active && !loading) { Text(androidx.compose.ui.res.stringResource(R.string.ui_retry)) }
            }
            if (loaded && entries.isEmpty() && !loading) item { InfoNote(androidx.compose.ui.res.stringResource(R.string.ui_empty_cloud_files)) }
            items(entries, key = { it.id }) { entry ->
                AppListRow(entry.title, subtitle = listOf(entry.artist, entry.fileName).filter(String::isNotBlank).distinct().joinToString(" · "),
                    detail = if (entry.durationMs > 0) "%d:%02d".format(entry.durationMs / 60_000, entry.durationMs / 1000 % 60) else null,
                    leading = { AppIcon("music.note", null) }, showTopSeparator = false, showDisclosure = false)
            }
            if (more) item { AppButton(onClick = { page = next }, enabled = active && !loading && error.isBlank(), modifier = Modifier.fillMaxWidth()) { Text("加载更多（已同步 ${entries.size} 首）") } }
        }
    }
}
