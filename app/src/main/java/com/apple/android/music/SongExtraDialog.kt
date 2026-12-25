package com.apple.android.music

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject

private fun MusicTrack.kgExtra() = runCatching { JSONObject(extra) }.getOrDefault(JSONObject())
internal val MusicTrack.kugouAudioId: String get() {
    if (platform != Platform.KUGOU || playableUri.startsWith("content://")) return ""
    val data = kgExtra()
    return sequenceOf(data.optString("albumAudioId"), data.optString("album_audio_id"), data.optString("mixSongId"),
        data.optString("mixsongid"), data.optString("MixSongID"), data.optString("mix_song_id"))
        .firstOrNull { it.matches(Regex("[0-9]{1,20}")) && it.any { c -> c != '0' } }.orEmpty()
}
internal val MusicTrack.hasKugouMvHint: Boolean get() {
    if (platform != Platform.KUGOU) return false
    val data = kgExtra()
    return listOf("mvHash", "mvhash", "mv_hash", "videoId").any {
        data.optString(it).let { value -> value.isNotBlank() && value != "null" && value != "0" }
    } || data.optBoolean("hasMv", false)
}
internal fun JSONObject.kgField(vararg keys: String): String =
    keys.asSequence().map { optString(it) }.firstOrNull { it.isNotBlank() && it != "null" && it != "0" }.orEmpty()

internal fun songExtraRows(raw: Any?): List<JSONObject> = when (raw) {
    is JSONArray -> (0 until raw.length().coerceAtMost(200)).flatMap { i ->
        when (val obj = raw.opt(i)) {
            is JSONObject -> listOf(obj)
            is JSONArray -> (0 until obj.length().coerceAtMost(100)).mapNotNull { obj.optJSONObject(it) }
            else -> emptyList()
        }
    }
    is JSONObject -> listOf(raw)
    else -> emptyList()
}.take(200)

@Composable
internal fun SongExtraDialog(song: MusicTrack, kind: String, user: UserData, onPlay: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var instrument by remember { mutableIntStateOf(1) }
    var retry by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var hot by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var root by remember { mutableStateOf<JSONObject?>(null) }
    var comments by remember { mutableStateOf<List<SongComment>>(emptyList()) }
    var commentMore by remember { mutableStateOf(false) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var artist by remember { mutableStateOf(artistReferences(song).firstOrNull()) }
    var profile by remember { mutableStateOf<ArtistProfileData?>(null) }
    var songs by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var expandedPlatform by remember { mutableStateOf("") }
    var history by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var historyStatus by remember { mutableStateOf("") }
    var historyPage by remember { mutableIntStateOf(1) }
    var historyRetry by remember { mutableIntStateOf(0) }
    var externalError by remember { mutableStateOf("") }
    var matched by remember(song.libraryKey) { mutableStateOf<MusicTrack?>(null) }
    var sheetUrl by remember(song.libraryKey) { mutableStateOf<String?>(null) }
    var mvChoice by remember(song.libraryKey) { mutableStateOf<JSONObject?>(null) }


    LaunchedEffect(song.libraryKey, kind, instrument, retry, page, hot, artist) {
        loading = true
        status = ""
        externalError = ""
        try {
            when (kind) {
                "评论" -> {
                    val result = MusicDetailApi.comments(song, hot, page, if (page == 1) null else cursor)
                    comments = if (page == 1) result.items else (comments + result.items).distinctBy { it.id }
                    cursor = result.nextCursor; commentMore = result.hasMore
                }
                "查看歌手" -> artist?.let {
                    profile = ArtistAlbumCatalog.profile(song.platform, it)
                    songs = ArtistAlbumCatalog.songs(song.platform, it, 1).items
                }
                "查看专辑" -> song.albumReference()?.let { songs = ArtistAlbumCatalog.album(it).songs }
                else -> {
                    root = null
                    val target = matched ?: resolveKugouExtraTrack(song)?.also { matched = it }
                    if (target == null) {
                        status = "未找到匹配的酷狗歌曲，请检查歌名或歌手后重试"
                        return@LaunchedEffect
                    }
                    root = runInterruptible(Dispatchers.IO) {
                        KugouAccountAdapter.songExtras(target, when (kind) {
                            "成绩单" -> "ranking"; "曲谱" -> "sheet"; else -> "mv"
                        }, instrument)
                    }
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { status = "加载失败，请检查网络或账号后重试" }
        finally { loading = false }
    }

    LaunchedEffect(song.libraryKey, matched, expandedPlatform, historyPage, historyRetry) {
        history = emptyList()
        historyStatus = ""
        if (expandedPlatform.isBlank()) return@LaunchedEffect
        val target = matched ?: return@LaunchedEffect
        if (MusicAccountVault.verifiedSession(MusicAccountProvider.KUGOU) == null) {
            historyStatus = "登录酷狗账号后查看子榜单历史"
            return@LaunchedEffect
        }
        historyStatus = "正在读取榜单历史…"
        try {
            val response = runInterruptible(Dispatchers.IO) { KugouAccountAdapter.songExtras(target, "rankingDetail", page = historyPage) }
            val data = response.optJSONObject("data") ?: response
            history = songExtraRows(data.opt("info") ?: data.opt("list") ?: data.opt("data"))
                .filter { it.kgField("platform") == expandedPlatform }
            historyStatus = if (history.isEmpty()) "本页暂无该平台的历史数据" else ""
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { historyStatus = "榜单历史读取失败" }
    }

    if (sheetUrl != null) {
        KugouSheetViewer(song.title, requireNotNull(sheetUrl)) { sheetUrl = null }
        return
    }
    if (mvChoice != null) {
        KugouMvViewer(song, requireNotNull(mvChoice)) { mvChoice = null }
        return
    }
    AppAlertDialog(onDismissRequest = onClose, title = "$kind：${song.title}", fixedHeader = true) {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (kind in setOf("MV", "成绩单", "曲谱") && matched != null && song.platform != Platform.KUGOU)
                InfoNote("酷狗音乐 · ${matched?.title} · ${matched?.artist}")
            if (kind == "曲谱") AppWrappingChoices(listOf(1 to "吉他", 2 to "尤克里里", 3 to "钢琴", 4 to "简谱"),
                instrument, { instrument = it })
            if (kind == "评论") AppWrappingChoices(listOf(true to "热门", false to "最新"), hot, {
                hot = it; page = 1; cursor = null; comments = emptyList()
            })
            if (kind == "查看歌手" && artistReferences(song).size > 1)
                AppWrappingChoices(artistReferences(song).map { it to it.name }, artist, { artist = it })
            if (loading) LoadingNote("正在加载…")
            else if (status.isNotBlank()) {
                InfoNote(status); AppButton(onClick = { retry++ }) { Text("重试") }
            } else when (kind) {
                "评论" -> {
                    if (comments.isEmpty()) InfoNote("暂无评论")
                    comments.forEach { comment ->
                        AppGroupedList {
                            AppListRow(comment.author, subtitle = comment.time, detail = "${comment.likes} 赞", showTopSeparator = false)
                            Text(comment.text, modifier = Modifier.padding(12.dp), style = AppTypography.body)
                        }
                    }
                    if (commentMore) AppButton(onClick = { page++ }) { Text("加载更多") }
                }
                "成绩单" -> {
                    val data = root?.optJSONObject("data") ?: root ?: JSONObject()
                    val summary = data.kgField("title2", "title1", "title")
                    if (summary.isNotBlank()) InfoNote(summary)
                    val rows = songExtraRows(data.opt("info"))
                    if (rows.isEmpty()) InfoNote("暂无成绩单数据")
                    rows.forEach { rank ->
                        val platform = rank.kgField("platform")
                        val name = rank.kgField("platform_name", "platformName").ifBlank { "未知平台" }
                        val rankNum = rank.optInt("ranking_num", rank.optInt("rankingNum", 0))
                        val times = rank.kgField("ranking_times", "rankingTimes").ifBlank { "未知" }
                        val last = rank.kgField("last_time", "lastTime").ifBlank { "未知" }
                        AppGroupedList {
                            AppListRow(name, subtitle = "累计上榜：$times · 最近上榜：$last",
                                detail = if (rankNum > 0) "第 $rankNum 名" else "暂无排名", showTopSeparator = false,
                                leading = { Artwork(MusicApi.artworkUrl(rank.kgField("platform_logo", "logo_pic", "logo")), Platform.KUGOU, name, Modifier.size(40.dp)) },
                                onClick = if (platform.isBlank()) null else ({
                                    expandedPlatform = if (expandedPlatform == platform) "" else platform
                                    historyPage = 1
                                }))
                            if (platform.isNotBlank() && expandedPlatform == platform) {
                                if (historyStatus.isNotBlank()) InfoNote(historyStatus)
                                history.forEach { entry ->
                                    AppListRow(entry.kgField("name").ifBlank { "子榜单" },
                                        subtitle = "累计上榜：${entry.kgField("count").ifBlank { "未知" }}",
                                        detail = entry.kgField("top_ranking", "topRanking").toIntOrNull()?.takeIf { it > 0 }?.let { "最高第 $it 名" } ?: "暂无排名")
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AppButton(onClick = { historyRetry++ }, modifier = Modifier.weight(1f)) { Text("刷新") }
                                    AppButton(onClick = { historyPage-- }, enabled = historyPage > 1, modifier = Modifier.weight(1f)) { Text("上一页") }
                                    AppButton(onClick = { historyPage++ }, enabled = historyPage < 100, modifier = Modifier.weight(1f)) { Text("下一页") }
                                }
                            }
                        }
                    }
                }
                "曲谱" -> {
                    val data = root?.optJSONObject("data") ?: root ?: JSONObject()
                    val rows = songExtraRows(data.opt("list")).filter { it.kgField("opern_id").isNotBlank() }
                    if (rows.isEmpty()) InfoNote("暂无该类型的曲谱")
                    AppGroupedList {
                        rows.forEachIndexed { index, item ->
                            val tune = item.kgField("original_tune")
                            val level = item.kgField("opern_level")
                            val subtitle = listOf(item.kgField("opern_type_name"), item.kgField("opern_draw_type_name"),
                                tune.takeIf { it.isNotBlank() }?.let { "原调 $it" }, level.takeIf { it.isNotBlank() }?.let { "难度 $it" }).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
                            AppListRow(item.kgField("opern_name", "name").ifBlank { song.title }, subtitle = subtitle,
                                leading = { AppIcon("music.note.list", null) }, showTopSeparator = index > 0,
                                onClick = {
                                    sheetUrl = officialSheetUrl(item.kgField("opern_id"), item.kgField("jump_url"))
                                })
                        }
                    }
                }
                "MV" -> {
                    val rows = KugouMvMetadata.rows(root?.opt("data"))
                    if (rows.isEmpty()) InfoNote("暂无可用 MV 资料")
                    rows.forEach { mv ->
                        val title = mv.kgField("mv_name","video_name","title").ifBlank { song.title }
                        AppGroupedList {
                            Artwork(MusicApi.artworkUrl(mv.kgField("hdpic","thumb","cover","cover_url")), Platform.KUGOU, title,
                                Modifier.fillMaxWidth().height(166.dp))
                            AppListRow(title, subtitle = song.artist, showTopSeparator = false)
                            AppButton(onClick = { mvChoice = mv }, modifier = Modifier.fillMaxWidth()) { Text("播放 MV") }
                        }
                    }
                }
                else -> {
                    profile?.let { p ->
                        Text(p.name, style = AppTypography.headline)
                        if (p.intro.isNotBlank()) Text(p.intro, maxLines = 8, overflow = TextOverflow.Ellipsis)
                    }
                    if (songs.isEmpty()) InfoNote("暂无歌曲")
                    songs.take(80).forEach { item ->
                        AppListRow(item.title, subtitle = item.artist, onClick = {
                            val player = MusicRuntime.player(context.applicationContext)
                            player.setQueue(songs); player.requestTrack(item); onClose()
                        })
                    }
                }
            }
            if (externalError.isNotBlank()) InfoNote(externalError)
            AppButton(modifier = Modifier.fillMaxWidth(), onClick = onClose) { Text("返回更多") }
        }
    }
}
