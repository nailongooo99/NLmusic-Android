package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class InspectRow(val key: String, val track: MusicTrack, val quality: String,
                              val link: String? = null, val official: Boolean = false,
                              val local: Boolean = false, val candidate: MusicTrack? = null,
                              val error: String = "", val elapsed: Long? = null,
                              val evidence: AudioEvidence? = null)

@Composable
internal fun SourceInspectorDialog(song: MusicTrack, user: UserData, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows = remember(song.libraryKey) { mutableStateListOf<InspectRow>() }
    var busy by remember(song.libraryKey) { mutableStateOf(false) }
    var note by remember(song.libraryKey) { mutableStateOf("") }
    val engine = remember(context.applicationContext) { MusicRuntime.sources(context) }
    val origin = song.copy(playableUri = "")
    fun upsert(row: InspectRow) {
        val i = rows.indexOfFirst { it.key == row.key }
        if (i < 0) rows.add(row) else rows[i] = row
    }
    suspend fun loadRows(track: MusicTrack) {
        val local = PlaybackSources.local(context, track)
        for (copy in local) {
            val key = "local:${copy.track.playableUri}"
            if (rows.none { it.key == key }) upsert(InspectRow(key, track, copy.quality,
                local = true, candidate = copy.track, evidence = AudioProbe.inspect(context, copy.track)))
        }
        if (track.platform in setOf(Platform.NETEASE, Platform.QISHUI)) {
            for (quality in AudioQualityPolicy.expected.filterNot { it == "highest" }) {
                val key = "official:${track.libraryKey}:$quality"
                if (rows.none { it.key == key }) upsert(InspectRow(key, track, quality, official = true))
            }
        }
        if (track.platform == Platform.QISHUI || track.platform == Platform.NETEASE) return
        val known = engine.knownQueries(track)
        val cloud = MusicRuntime.remote(context).sourceUrls
        val links = (cloud + user.customScriptUrls).distinct().filter(user::sourceEnabled)
        for (link in links) {
            val declared = engine.declaredFor(track, link)
            val qualities = declared.ifEmpty { setOf("128k", "320k", "flac", "flac24bit", "master", "atmos", "atmos_plus") }
            for (quality in qualities) {
                val key = "${track.libraryKey}:$link:$quality"
                if (rows.none { it.key == key }) {
                    val result = known.firstOrNull { it.link == link && it.quality == quality }
                    upsert(InspectRow(key, track, quality, link = link, candidate = result?.track,
                        error = result?.error.orEmpty(), elapsed = result?.elapsedMs))
                }
            }
        }
        for (result in known) {
            val key = "${track.libraryKey}:${result.link}:${result.quality}"
            if (rows.none { it.key == key }) upsert(InspectRow(key, track, result.quality,
                link = result.link, candidate = result.track, error = result.error, elapsed = result.elapsedMs))
        }
    }
    suspend fun query(row: InspectRow): InspectRow {
        val start = android.os.SystemClock.elapsedRealtime()
        return try {
            val candidate = row.candidate ?: if (row.official) PlaybackSources.official(row.track, row.quality)
                else row.link?.let { engine.exact(row.track, row.quality, it) }
            val elapsed = row.elapsed ?: android.os.SystemClock.elapsedRealtime() - start
            if (candidate == null) row.copy(error = if (row.official && row.track.platform == Platform.QISHUI &&
                MusicAccountVault.qishuiSession() == null) "未登录：需要平台授权" else "未返回该档授权音频", elapsed = elapsed)
            else if (PlaybackSources.isPreview(candidate)) row.copy(error = "平台仅返回试听", elapsed = elapsed)
            else row.copy(candidate = candidate, error = "", elapsed = elapsed,
                evidence = AudioProbe.inspect(context, candidate))
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { row.copy(error = SourceResolutionPolicy.safeDiagnostic(error.message),
            elapsed = android.os.SystemClock.elapsedRealtime() - start) }
    }
    fun play(row: InspectRow) {
        val candidate = row.candidate ?: return
        if (row.official) user.updateSettings(PlaybackNetwork.setExpected(context, user.settings, row.quality))
        if (row.official && candidate.platform == Platform.QISHUI) {
            // The account can change while this dialog is open; reacquire authorization.
            busy = true
            scope.launch {
                try {
                    val fresh = PlaybackSources.official(row.track, row.quality)
                    if (fresh == null || PlaybackSources.isPreview(fresh)) note = "账号未返回完整授权音频"
                    else { MusicRuntime.playSelectedSource(context, origin, fresh); onDismiss() }
                } finally { busy = false }
            }
        } else {
            MusicRuntime.playSelectedSource(context, origin, candidate)
            onDismiss()
        }
    }
    LaunchedEffect(song.libraryKey) {
        busy = true
        try { loadRows(song) }
        catch (cancel: CancellationException) { throw cancel }
        catch (e: Exception) { note = "本地音源索引读取失败" }
        finally { busy = false }
    }
    AppAlertDialog(onDismissRequest = onDismiss, title = "音源优选",
        message = "默认展示本地副本及已知查询结果；点击音质查询，实际音质以检测结果为准。") {
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        val alternatives = MusicRuntime.findVerifiedAlternatives(origin)
                        for (alternative in alternatives) loadRows(alternative)
                        if (alternatives.isEmpty()) note = "未找到歌名、歌手和时长均匹配的平台版本"
                    } finally { busy = false }
                }
            }) { Text("查询其他平台的匹配歌曲") }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        // Query explicitly requested rows; once a platform returns audio, stop its remaining rows.
                        val pending = rows.toList().filter { !it.local && it.candidate == null }
                            .sortedBy { AudioQualityPolicy.attempts(PlaybackNetwork.expected(context, user.settings),
                                user.settings.preferAtmos).indexOf(it.quality).let { n -> if (n < 0) Int.MAX_VALUE else n } }
                        val done = rows.filter { it.candidate != null && !it.local }.map { it.track.platform }.toMutableSet()
                        for (row in pending) {
                            if (row.track.platform in done) continue
                            val result = query(row)
                            upsert(result)
                            if (result.candidate != null) done.add(row.track.platform)
                        }
                    } finally { busy = false }
                }
            }) { Text(if (busy) "处理中…" else "查询其余") }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy &&
                rows.any { it.candidate != null && (it.evidence?.rank ?: 0) > 0 }, onClick = {
                val best = rows.filter { it.candidate != null && (it.evidence?.rank ?: 0) > 0 }
                    .maxWithOrNull(compareBy<InspectRow> { it.evidence?.rank ?: 0 }.thenBy { it.local })
                if (best != null) play(best)
            }) { Text("切换已核实的最佳音源") }
            if (note.isNotBlank()) InfoNote(note)
            for ((title, group) in listOf("本地音源" to rows.filter { it.local },
                "官方音源" to rows.filter { it.official },
                "云端与自定义音源" to rows.filter { !it.official && !it.local })) {
                AppPreferenceGroupTitle(title)
                if (group.isEmpty()) InfoNote(if (title == "官方音源") "当前平台未接入可验证的官方播放接口" else "暂无结果")
                for (row in group) {
                    val description = if (row.local) {
                        if (row.candidate?.playableUri?.startsWith("content://") == true) "已下载／本地" else "已缓存"
                    } else if (row.official) row.track.platform.title
                    else row.link?.let(user::customScriptLabel).orEmpty()
                    val label = AudioQualityPolicy.label(row.quality)
                    AppGroupedList {
                        AppListRow("${row.track.platform.title} · $label", subtitle = description,
                            detail = when { row.candidate != null -> "可用"; row.error.isNotBlank() -> "不可用"; else -> "未查询" },
                            enabled = !busy, showTopSeparator = false, onClick = {
                                busy = true
                                scope.launch {
                                    try { upsert(query(row)); loadRows(row.track) }
                                    finally { busy = false }
                                }
                            })
                        val evidence = row.evidence
                        if (evidence != null) {
                            val actual = evidence.actual?.let(AudioQualityPolicy::label) ?: "无法核实"
                            val mismatch = evidence.actual != null && AudioQualityPolicy.normalize(row.quality) != evidence.actual
                                && row.quality != "unknown"
                            Text("实际：$actual · ${evidence.format}" +
                                (evidence.bitDepth?.let { " · ${it}bit" } ?: "") +
                                (evidence.bytes?.let { " · ${it / 1024} KiB" } ?: "") +
                                (evidence.bitrate?.let { " · ${it} kbps" + if (evidence.estimated) "（估算）" else "" } ?: ""),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                color = if (mismatch) Color(0xFFC62828) else Color.Unspecified)
                        }
                        if (row.error.isNotBlank()) InfoNote(row.error)
                        if (row.elapsed != null) InfoNote("地址响应：${row.elapsed} ms")
                        if (row.candidate != null) AppListRow("播放此音源", enabled = !busy, onClick = { play(row) })
                    }
                }
            }
        }
    }
}
