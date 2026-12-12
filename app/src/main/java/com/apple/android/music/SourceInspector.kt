package com.apple.android.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items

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
    var busy by remember(song.libraryKey) { mutableStateOf(true) }
    var note by remember(song.libraryKey) { mutableStateOf("") }
    var progress by remember(song.libraryKey) { mutableIntStateOf(0) }
    var total by remember(song.libraryKey) { mutableIntStateOf(0) }
    val engine = remember(context.applicationContext) { MusicRuntime.sources(context) }
    val origin = song.copy(playableUri = "")
    val cloudLinks = MusicRuntime.remote(context).sourceUrls.toList()
    val customLinks = user.customScriptUrls.toList()
    fun label(row: InspectRow): String {
        if (row.local) return if (row.candidate?.playableUri?.startsWith("content://") == true) "本地文件" else "本地缓存"
        if (row.official) return "${row.track.platform.title} 官方音源"
        val cloudIndex = cloudLinks.indexOf(row.link.orEmpty())
        return if (cloudIndex >= 0) "服务器音源${cloudIndex + 1}"
        else "自定义音源${(customLinks.indexOf(row.link.orEmpty()) + 1).coerceAtLeast(1)}"
    }
    suspend fun query(row: InspectRow): InspectRow? {
        val start = android.os.SystemClock.elapsedRealtime()
        return try {
            val candidate = if (row.local) row.candidate
                else if (row.official) PlaybackSources.official(row.track, row.quality)
                else row.link?.takeIf(user::sourceEnabled)?.let { engine.exact(row.track, row.quality, it) }
            if (candidate == null || PlaybackSources.isPreview(candidate)) return null
            // A valid URL/header alone is not sufficient. Prepare with Media3,
            // ensure an audio track is selected and reject known truncated previews.
            if (!SourceMediaCheck.ready(context, candidate)) return null
            val evidence = AudioProbe.inspect(context, candidate)
            row.copy(candidate = candidate, elapsed = android.os.SystemClock.elapsedRealtime() - start, evidence = evidence)
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            RuntimeLog.error("source.inspect", "platform=${row.track.platform.key} quality=${row.quality}", error)
            null
        }
    }
    suspend fun loadRows(tracks: List<MusicTrack>) {
        rows.clear()
        progress = 0
        total = 0
        val pending = mutableListOf<InspectRow>()
        for (track in tracks.distinctBy { it.libraryKey }) {
            for (copy in PlaybackSources.local(context, track)) {
                pending.add(InspectRow("local:${copy.track.playableUri}", track, copy.quality,
                    local = true, candidate = copy.track))
            }
            if (track.platform in setOf(Platform.NETEASE, Platform.QISHUI)) {
                for (quality in AudioQualityPolicy.expected.filterNot { it == "highest" })
                    pending.add(InspectRow("official:${track.libraryKey}:$quality", track, quality, official = true))
            } else {
                // Preserve the existing platform authorization boundary.
                for (link in (cloudLinks + customLinks).distinct().filter(user::sourceEnabled)) {
                    val declared = engine.declaredFor(track, link)
                    val qualities = declared.ifEmpty { setOf("128k", "320k", "flac", "flac24bit", "master", "atmos", "atmos_plus") }
                    for (quality in qualities) pending.add(InspectRow("${track.libraryKey}:$link:$quality", track, quality, link = link))
                }
            }
        }
        val candidates = pending.distinctBy { it.key }
        total = candidates.size
        // The resolver owns a bounded WebView pool; keep this dialog's network
        // probes bounded too. Results appear progressively without blocking UI.
        val permits = Semaphore(2)
        coroutineScope {
            candidates.map { row -> async {
                permits.withPermit {
                    val result = query(row)
                    if (result != null && (result.link == null || user.sourceEnabled(result.link))) rows.add(result)
                    progress++
                    RuntimeLog.track("source.inspect", row.track, "quality=${row.quality} source=${label(row)} passed=${result != null}")
                }
            } }.awaitAll()
        }
        if (rows.isEmpty()) note = "没有通过媒体检测的音源"
    }
    fun play(row: InspectRow) {
        val candidate = row.candidate ?: return
        RuntimeLog.track("source.selected", row.track, "quality=${row.quality} source=${label(row)}")
        if (row.link != null && !user.sourceEnabled(row.link)) { note = "此音源已停用"; return }
        if (row.official) user.updateSettings(PlaybackNetwork.setExpected(context, user.settings, row.quality))
        if (row.official && candidate.platform == Platform.QISHUI) {
            // The account can change while this dialog is open; reacquire authorization.
            busy = true
            scope.launch {
                try {
                    val fresh = PlaybackSources.official(row.track, row.quality)
                    if (fresh == null || PlaybackSources.isPreview(fresh) || !SourceMediaCheck.ready(context, fresh)) note = "账号未返回可准备的完整授权音频"
                    else { MusicRuntime.playSelectedSource(context, origin, fresh); onDismiss() }
                } catch (c: CancellationException) { throw c }
                catch (e: Exception) { note = "重新验证音源失败"; RuntimeLog.error("source.inspect", "refresh authorization", e) }
                finally { busy = false }
            }
        } else {
            MusicRuntime.playSelectedSource(context, origin, candidate)
            onDismiss()
        }
    }
    LaunchedEffect(song.libraryKey) {
        busy = true
        try { loadRows(listOf(song)) }
        catch (cancel: CancellationException) { throw cancel }
        catch (e: Exception) { note = "音源检测失败"; RuntimeLog.error("source.inspect", "initial scan", e) }
        finally { busy = false }
    }
    AppAlertDialog(onDismissRequest = onDismiss, title = "音源优选",
        message = "仅显示通过媒体准备检测的非试听音源；完整播放仍受网络和授权状态影响。") {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (busy) InfoNote("正在检测 $progress / $total")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = {
                    busy = true; note = ""
                    scope.launch {
                        try { loadRows(listOf(song)) }
                        catch (c: CancellationException) { throw c }
                        catch (e: Exception) { note = "音源检测失败"; RuntimeLog.error("source.inspect", "rescan", e) }
                        finally { busy = false }
                    }
                }) { Text("重新检测") }
                AppButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = {
                    busy = true; note = ""
                    scope.launch {
                        try {
                            val alternatives = MusicRuntime.findVerifiedAlternatives(origin)
                            loadRows(listOf(song) + alternatives)
                            if (alternatives.isEmpty()) note = "未找到匹配的其他平台版本"
                        } catch (c: CancellationException) { throw c }
                        catch (e: Exception) { note = "跨平台检测失败"; RuntimeLog.error("source.inspect", "alternatives", e) }
                        finally { busy = false }
                    }
                }) { Text("匹配其他平台") }
            }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = rows.any { (it.evidence?.rank ?: 0) > 0 } && !busy,
                onClick = {
                    rows.maxWithOrNull(compareBy<InspectRow> { it.evidence?.rank ?: 0 }.thenBy { it.local })?.let { play(it) }
                }) { Text("切换已核实的最佳音源") }
            if (note.isNotBlank()) InfoNote(note)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.key }) { row ->
                    val evidence = row.evidence
                    AppGroupedList {
                        AppListRow("${row.track.platform.title} · ${AudioQualityPolicy.label(row.quality)}",
                            subtitle = label(row), detail = "通过检测", enabled = !busy, showTopSeparator = false,
                            onClick = { play(row) })
                        if (evidence != null) {
                            val actual = evidence.actual?.let(AudioQualityPolicy::label) ?: "未核实档位"
                            Text("实际：$actual · ${evidence.format}" +
                                (evidence.bitDepth?.let { " · ${it}bit" } ?: "") +
                                (evidence.bitrate?.let { " · ${it} kbps" + if (evidence.estimated) "（估算）" else "" } ?: ""),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                        row.elapsed?.let { InfoNote("检测耗时：$it ms") }
                    }
                }
            }
        }
    }
}
