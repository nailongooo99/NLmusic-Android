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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items

private data class InspectRow(val key: String, val track: MusicTrack, val quality: String,
                              val link: String? = null, val official: Boolean = false,
                              val local: Boolean = false, val candidate: MusicTrack? = null,
                              val error: String = "",
                              val evidence: AudioEvidence? = null)

private data class ScanSnapshot(val rows: List<InspectRow> = emptyList(), val progress: Int = 0,
    val total: Int = 0, val complete: Boolean = false, val note: String = "")

private suspend fun scanSources(context: android.content.Context, user: UserData, tracks: List<MusicTrack>, requestedQuality: String,
                                update: (ScanSnapshot) -> Unit) {
    val engine = MusicRuntime.sources(context)
    val cloudLinks = MusicRuntime.remote(context).sourceUrls.toList()
    val customLinks = user.customScriptUrls.toList()
    suspend fun query(row: InspectRow): InspectRow? {
        return try {
            val candidate = if (row.local) row.candidate
                else if (row.official) PlaybackSources.authorizedNative(row.track, row.quality)
                else row.link?.takeIf(user::sourceEnabled)?.let { engine.exact(row.track, row.quality, it) }
            if (candidate == null || PlaybackSources.isPreview(candidate)) return null
            // A valid URL/header alone is not sufficient. Prepare with Media3,
            // ensure an audio track is selected and reject known truncated previews.
            if ((row.local || row.official) && !SourceMediaCheck.ready(context, candidate)) return null
            val evidence = AudioProbe.inspect(context, candidate)
            row.copy(candidate = candidate, evidence = evidence)
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            RuntimeLog.error("source.inspect", "platform=${row.track.platform.key} quality=${row.quality}", error)
            null
        }
    }
    suspend fun loadRows() {
        val rows = mutableListOf<InspectRow>()
        var progress = 0
        var total = 0
        val pending = mutableListOf<InspectRow>()
        for (track in tracks.distinctBy { it.libraryKey }) {
            for (copy in PlaybackSources.local(context, track)) {
                pending.add(InspectRow("local:${copy.track.playableUri}", track, copy.quality,
                    local = true, candidate = copy.track))
            }
            val requested = requestedQuality
            val quality = AudioQualityPolicy.attempts(requested, user.settings.preferAtmos).firstOrNull() ?: continue
            pending.add(InspectRow("official:${track.libraryKey}:$quality", track, quality, official = true))
            if (PlaybackSources.allowsScriptPlayback(track.platform)) {
                // Preserve the existing platform authorization boundary.
                for (link in (cloudLinks + customLinks).distinct().filter(user::sourceEnabled)) {
                    val declared = engine.declaredFor(track, link)
                    if (declared != null && SourceResolutionPolicy.offeredQuality(quality, declared) == null) continue
                    pending.add(InspectRow("${track.libraryKey}:$link:$quality", track, quality, link = link))
                }
            }
        }
        val candidates = pending.distinctBy { it.key }
        total = candidates.size
        update(ScanSnapshot(emptyList(), 0, total, false))
        // The resolver owns a bounded WebView pool; keep this dialog's network
        // probes bounded too. Results appear progressively without blocking UI.
        val permits = Semaphore(1)
        coroutineScope {
            candidates.map { row -> async {
                permits.withPermit {
                    val result = if (row.local) query(row) else PlaybackTaskPriority.background { query(row) }
                    if (result != null && (result.link == null || user.sourceEnabled(result.link))) rows.add(result)
                    progress++
                    update(ScanSnapshot(rows.toList(), progress, total, false))
                    RuntimeLog.track("source.inspect", row.track, "quality=${row.quality} passed=${result != null}")
                }
            } }.awaitAll()
        }
        update(ScanSnapshot(rows.toList(), progress, total, true, if (rows.isEmpty()) "没有通过媒体检测的音源" else ""))
    }
    loadRows()
}

/** One bounded, application-owned scan. A new playing track cancels stale probes. */
private object SourceInspection {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    private var key: String? = null
    private var startedAt = 0L
    private var job: kotlinx.coroutines.Job? = null
    private var snapshot = kotlinx.coroutines.flow.MutableStateFlow(ScanSnapshot())

    private fun fingerprint(context: android.content.Context, song: MusicTrack, user: UserData): String =
        song.libraryKey + "|" + MusicAccountVault.sessionRevision + "|" + MusicRuntime.remote(context).revision + "|" +
            ListenSave.revisionFor(song.libraryKey) + "|" + DownloadedAudioIndex.revisionFor(song.libraryKey) + "|" +
            (MusicRuntime.remote(context).sourceUrls.toList() + user.customScriptUrls.toList())
            .distinct().filter(user::sourceEnabled).joinToString("|")

    fun cancelForPlayback() {
        job?.cancel()
        job = null
        if (!snapshot.value.complete) key = null
    }

    private fun acquire(context: android.content.Context, song: MusicTrack, user: UserData, quality: String, force: Boolean = false):
        kotlinx.coroutines.flow.StateFlow<ScanSnapshot> {
        val id = fingerprint(context, song, user) + "|" + quality + "|" + SourceNetworkEpoch.current()
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && key == id && (job?.isActive == true || (snapshot.value.complete && now - startedAt < 60_000L))) return snapshot
        job?.cancel()
        key = id
        startedAt = now
        val state = kotlinx.coroutines.flow.MutableStateFlow(ScanSnapshot())
        snapshot = state
        job = scope.launch {
            try {
                scanSources(context.applicationContext, user, listOf(song), quality) { state.value = it }
            } catch (c: CancellationException) {
                state.value = state.value.copy(complete = true, note = "检测已取消")
                throw c
            } catch (e: Exception) {
                state.value = state.value.copy(complete = true, note = "音源检测失败")
                RuntimeLog.error("source.inspect", "preload", e)
            }
        }
        return state
    }

    suspend fun await(context: android.content.Context, song: MusicTrack, user: UserData, quality: String, force: Boolean,
                             update: (ScanSnapshot) -> Unit) {
        val state = acquire(context, song, user, quality, force)
        try { state.first { update(it); it.complete } }
        finally { if (snapshot === state && job?.isActive == true) cancelForPlayback() }
    }

}
internal fun cancelSourceInspection() = SourceInspection.cancelForPlayback()

@Composable
internal fun SourceInspectorDialog(song: MusicTrack, user: UserData, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val defaultQuality = PlaybackNetwork.expected(context, user.settings)
    var selectedQuality by remember(song.libraryKey, defaultQuality) { mutableStateOf(defaultQuality) }
    var choosingQuality by remember(song.libraryKey) { mutableStateOf(false) }
    val rows = remember(song.libraryKey) { mutableStateListOf<InspectRow>() }
    var busy by remember(song.libraryKey) { mutableStateOf(true) }
    var note by remember(song.libraryKey) { mutableStateOf("") }
    var progress by remember(song.libraryKey) { mutableIntStateOf(0) }
    var total by remember(song.libraryKey) { mutableIntStateOf(0) }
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
    fun updateSnapshot(value: ScanSnapshot) {
        rows.clear(); rows.addAll(value.rows)
        progress = value.progress; total = value.total; note = value.note
    }
    suspend fun loadRows(tracks: List<MusicTrack>) {
        scanSources(context.applicationContext, user, tracks, selectedQuality, ::updateSnapshot)
    }
    fun play(row: InspectRow) {
        val candidate = row.candidate ?: return
        val accountAtSelection = MusicAccountVault.sessionRevision
        RuntimeLog.track("source.selected", row.track, "quality=${row.quality} source=${label(row)}")
        if (row.link != null && !user.sourceEnabled(row.link)) { note = "此音源已停用"; return }
        if (row.official) user.updateSettings(PlaybackNetwork.setExpected(context, user.settings, row.quality))
        if (row.official && candidate.platform in setOf(Platform.QISHUI, Platform.KUGOU)) {
            // The account can change while this dialog is open; reacquire authorization.
            busy = true
            scope.launch {
                try {
                    val fresh = PlaybackSources.official(row.track, row.quality)
                    if (fresh == null || PlaybackSources.isPreview(fresh) || !SourceMediaCheck.ready(context, fresh) ||
                        MusicAccountVault.sessionRevision != accountAtSelection) note = "账号未返回可准备的完整授权音频"
                    else { MusicRuntime.playSelectedSource(context, origin, fresh); onDismiss() }
                } catch (c: CancellationException) { throw c }
                catch (e: Exception) { note = "重新验证音源失败"; RuntimeLog.error("source.inspect", "refresh authorization", e) }
                finally { busy = false }
            }
        } else {
            busy = true
            scope.launch {
                try {
                    val fresh = if (row.local) candidate else row.link?.let { MusicRuntime.sources(context).exact(row.track, row.quality, it) }
                        ?: if (row.official) PlaybackSources.authorizedNative(row.track, row.quality) else null
                    if (fresh != null && !PlaybackSources.isPreview(fresh) && SourceMediaCheck.ready(context, fresh) &&
                        MusicAccountVault.sessionRevision == accountAtSelection &&
                        (row.link == null || user.sourceEnabled(row.link) && row.link in (MusicRuntime.remote(context).sourceUrls + user.customScriptUrls))) {
                        MusicRuntime.playSelectedSource(context, origin, fresh); onDismiss()
                    } else note = "音源已过期或媒体不可用，请重新检测"
                } catch (c: CancellationException) { throw c }
                catch (e: Exception) { note = "重新验证音源失败"; RuntimeLog.error("source.inspect", "selection revalidate", e) }
                finally { busy = false }
            }
        }
    }
    LaunchedEffect(song.libraryKey, user.disabledSourceUrls, MusicRuntime.remote(context).revision, MusicAccountVault.sessionRevision, selectedQuality) {
        busy = true
        try { SourceInspection.await(context, song, user, selectedQuality, false, ::updateSnapshot) }
        catch (cancel: CancellationException) { throw cancel }
        catch (e: Exception) { note = "音源检测失败"; RuntimeLog.error("source.inspect", "initial scan", e) }
        finally { busy = false }
    }
    AppAlertDialog(onDismissRequest = onDismiss, title = "音源优选") {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { choosingQuality = true }) {
                Text("检测音质：${AudioQualityPolicy.label(selectedQuality)}")
            }
            if (busy) InfoNote("正在检测 $progress / $total")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = {
                    busy = true; note = ""
                    scope.launch {
                        try { SourceInspection.await(context, song, user, selectedQuality, true, ::updateSnapshot) }
                        catch (c: CancellationException) { throw c }
                        catch (e: Exception) { note = "音源检测失败"; RuntimeLog.error("source.inspect", "rescan", e) }
                        finally { busy = false }
                    }
                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_a13550662fea)) }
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
                }) { Text(androidx.compose.ui.res.stringResource(R.string.localized_f9cab9cea98b)) }
            }
            AppButton(modifier = Modifier.fillMaxWidth(), enabled = rows.any { (it.evidence?.rank ?: 0) > 0 } && !busy,
                onClick = {
                    rows.maxWithOrNull(compareBy<InspectRow> { it.evidence?.rank ?: 0 }.thenBy { it.local })?.let { play(it) }
                }) { Text(androidx.compose.ui.res.stringResource(R.string.ui_switch_best_source)) }
            if (note.isNotBlank()) InfoNote(note)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp), flingBehavior = appScrollFlingBehavior()) {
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
                    }
                }
            }
        }
    }
    if (choosingQuality) AppAlertDialog(onDismissRequest = { choosingQuality = false }, title = "按需检测其他音质") {
        AppGroupedList {
            AudioQualityPolicy.expected.filter { it != "highest" }.forEach { quality ->
                AppListRow(AudioQualityPolicy.label(quality), showTopSeparator = false,
                    onClick = { selectedQuality = quality; choosingQuality = false })
            }
        }
    }

}
