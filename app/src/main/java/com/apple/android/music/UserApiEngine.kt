package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineStart
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume

/**
 * LX UserApi v2 compatibility bridge, driven by the protocol from the uploaded LX source.
 * JS runs in a non-navigable WebView; no filesystem, intent, Java reflection, or direct web
 * networking is exposed. A bounded public HTTP(S) and crypto bridge is provided instead.
 * Note: unreviewed remote JS is still untrusted code and is NOT a full process sandbox.
 */
class UserApiEngine(private val context: Context, private val cloud: RemoteSources, private val user: UserData) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private class ScriptRequestControl {
        private val cancelled = AtomicBoolean(false)
        private val connection = AtomicReference<Call?>(null)
        fun isCancelled(): Boolean = cancelled.get() || Thread.currentThread().isInterrupted
        fun check() {
            if (cancelled.get() || Thread.currentThread().isInterrupted) throw IOException("音源请求已取消")
        }
        fun attach(value: Call) {
            check()
            connection.set(value)
            if (cancelled.get()) {
                connection.getAndSet(null)?.cancel()
                throw IOException("音源请求已取消")
            }
        }
        fun detach(value: Call) {
            connection.compareAndSet(value, null)
            value.cancel()
        }
        fun cancel() {
            cancelled.set(true)
            val active = connection.getAndSet(null)
            if (active != null) cancellationExecutor.execute { runCatching { active.cancel() } }
        }
        companion object {
            private val cancellationExecutor = java.util.concurrent.Executors.newFixedThreadPool(2) { task ->
                Thread(task, "Nailong-HTTP-cancel").apply { isDaemon = true }
            }
        }
    }
    private data class ScriptHttpTask(val control: ScriptRequestControl, val job: Job)
    private val failureCooldown = mutableMapOf<Platform, MutableMap<String, Long>>()
    private fun cooldown(platform: Platform): MutableMap<String, Long> =
        failureCooldown.getOrPut(platform) { mutableMapOf() }
    private val preferred = mutableMapOf<Platform, String>()
    @Volatile private var closed = false
    // [PERF-P0-1] The old global resolveMutex serialized every request end-to-end. Replace it
    // with per-request in-flight merging + bounded concurrency; the registry Mutex only guards
    // the map registration, never a network call or WebView script.
    private data class ResolutionKey(
        val track: MusicTrack, val qualities: List<String>, val rejected: Set<String>,
        val download: Boolean, val downloadSource: String?, val mode: SourceRunMode,
        val custom: List<String>, val cloudRevision: Long, val accountRevision: Long, val network: Long, val disabled: Set<String>,
    )
    private data class InFlight(val deferred: Deferred<MusicTrack?>, var waiters: Int = 0)
    private val inFlight = mutableMapOf<ResolutionKey, InFlight>()
    private val registryMutex = Mutex()
    private val resolvePermits = Semaphore(3)
    // Global active HTTP cap; each isolated runtime has a separate bounded waiting ledger.
    private val httpScheduler = BoundedHttpScheduler(SourceResolutionPolicy.HTTP_ACTIVE) { android.os.SystemClock.elapsedRealtime() }
    internal data class QueryResult(
        val link: String, val trackKey: String, val quality: String,
        val track: MusicTrack?, val error: String, val elapsedMs: Long, val at: Long, val verified: Boolean = false
    )
    private data class QueryKey(val link: String, val digest: String, val revision: Long,
                                val trackKey: String, val quality: String, val accountRevision: Long, val download: Boolean, val network: Long)
    private val queryResults = LinkedHashMap<QueryKey, QueryResult>(32, .75f, true)
    private val queryLocks = Array(32) { Mutex() }
    private data class MetadataEntry(val at: Long, val track: MusicTrack, val status: LxTrackMetadata.State)
    private val metadata = LinkedHashMap<String, MetadataEntry>(16, .75f, true)
    private val metadataLocks = Array(16) { Mutex() }

    private suspend fun metadataFor(track: MusicTrack): MetadataEntry {
        val initial = LxTrackMetadata.assess(track)
        val now = android.os.SystemClock.elapsedRealtime()
        if (initial == LxTrackMetadata.State.MISSING_ID || initial == LxTrackMetadata.State.COMPLETE || track.platform != Platform.QQ)
            return MetadataEntry(now, track, initial)
        val key = "${track.libraryKey}:${RuntimeLog.sourceId(track.extra)}:${SourceNetworkEpoch.current()}"
        return metadataLocks[(key.hashCode() and Int.MAX_VALUE) % metadataLocks.size].withLock {
            synchronized(metadata) {
                metadata[key]?.takeIf { now - it.at in 0..(if (it.status == LxTrackMetadata.State.ENRICHED) 300_000L else 20_000L) }
            }?.let { return@withLock it }
            val result = try {
                val full = withTimeoutOrNull(8_000L) { runInterruptible(Dispatchers.IO) { MusicCatalogAdapters.completeQqMetadata(track) } }
                if (full == null) MetadataEntry(now, track, LxTrackMetadata.State.COMPLETION_FAILED)
                else MetadataEntry(now, full, if (LxTrackMetadata.assess(full) == LxTrackMetadata.State.COMPLETE)
                    LxTrackMetadata.State.ENRICHED else if (full.extra != track.extra) LxTrackMetadata.State.PARTIAL else LxTrackMetadata.State.COMPLETION_FAILED)
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                RuntimeLog.error("source.metadata", "code=METADATA_COMPLETION_FAILED", error)
                MetadataEntry(now, track, LxTrackMetadata.State.COMPLETION_FAILED)
            }
            synchronized(metadata) {
                metadata[key] = result
                while (metadata.size > 128) metadata.remove(metadata.keys.first())
            }
            result
        }
    }
    private val declaredQualities = mutableMapOf<String, Pair<Long, Map<String, Set<String>>>>()
    private fun recent(key: QueryKey): QueryResult? {
        val value = queryResults[key] ?: return null
        if (key.accountRevision != MusicAccountVault.sessionRevision || key.network != SourceNetworkEpoch.current() ||
            value.track?.let { FailedAudioAddresses.contains(key.trackKey, it.playableUri) } == true) {
            queryResults.remove(key)
            return null
        }
        val age = android.os.SystemClock.elapsedRealtime() - value.at
        if (age !in 0..(if (value.track != null) 90_000L else 15_000L)) {
            queryResults.remove(key)
            return null
        }
        return value
    }
    private fun remember(key: QueryKey, track: MusicTrack?, error: String, started: Long) {
        val now = android.os.SystemClock.elapsedRealtime()
        queryResults[key] = QueryResult(key.link, key.trackKey, key.quality, track, error, now - started, now)
        while (queryResults.size > 384) queryResults.remove(queryResults.keys.first())
    }
    private fun markVerified(link: String, track: MusicTrack, downloadOnly: Boolean) {
        queryResults.entries.filter { (key, value) ->
            key.link == link && key.trackKey == track.libraryKey && key.download == downloadOnly &&
                value.track?.playableUri == track.playableUri
        }.forEach { it.setValue(it.value.copy(verified = true)) }
    }
    internal suspend fun knownQueries(track: MusicTrack, downloadOnly: Boolean = false): List<QueryResult> = onMain {
        val allowed = (cloud.sourceUrls + user.customScriptUrls).filter(user::sourceEnabled).toSet()
        // Do not extend URL lifetime by opening the UI. Old revisions are not displayed.
        val now = android.os.SystemClock.elapsedRealtime()
        val digests = synchronized(bundles) { bundles.filterValues { now - it.at in 0..SourceResolutionPolicy.SCRIPT_TTL_MS }.mapValues { it.value.bundle.digest } }
        queryResults.keys.toList().filter { it.trackKey == track.libraryKey && it.download == downloadOnly && it.link in allowed &&
            (it.revision == -1L || it.revision == cloud.revision) && digests[it.link] == it.digest }
            .mapNotNull { recent(it) }.filter { it.verified }.distinctBy { it.link to it.quality }
    }
    internal suspend fun declaredFor(track: MusicTrack, link: String): Set<String>? = onMain {
        val entry = declaredQualities[link]
        val live = synchronized(bundles) {
            bundles[link]?.takeIf { android.os.SystemClock.elapsedRealtime() - it.at in 0..SourceResolutionPolicy.SCRIPT_TTL_MS }
        }
        if (entry != null && live != null && entry.first == live.revision &&
            (entry.first == -1L || entry.first == cloud.revision)) entry.second[track.platform.key].orEmpty() else null
    }
    internal suspend fun exact(track: MusicTrack, quality: String, link: String): MusicTrack? =
        if (PlaybackSources.allowsScriptPlayback(track.platform))
            resolve(track.copy(playableUri = ""), quality, downloadSource = link) else null

    // WebViews must remain on the main looper; isolated slots allow network requests to
    // overlap without one script destroying another's callbacks. Low-RAM devices stay serial.
    private val slotCount = if (context.getSystemService(android.app.ActivityManager::class.java)
        ?.let { it.isLowRamDevice || it.memoryClass <= 128 } != false) 1 else 2
    private val slots = List(slotCount) { ScriptSlot() }
    private val slotPool = SourceSlotPool(slots)

    /** Snapshot the LX script selection on the UI looper. Keep the original
     * single-source download behavior when no user scripts are configured. */
    internal suspend fun selectDownloadSource(track: MusicTrack): String? = onMain {
        if (closed) return@onMain null
        val custom = user.customScriptUrls.filter(user::sourceEnabled)
        val cooling = cooldown(track.platform)
        val now = android.os.SystemClock.elapsedRealtime()
        cooling.entries.removeAll { it.value <= now }
        val links = SourceRunMode.CLOUD_FIRST.ordered(custom, cloud.sourceUrls.filter(user::sourceEnabled),
            preferred[track.platform], cooling.keys)
            .filter { RemoteSources.isValidJsUrl(it) || LocalSourceScripts.isLocal(it) }
        links.firstOrNull()
    }

    /** On-demand timing through the same media-ready exact-source route as playback.
     * Never starts the audible player or downloads an archive. */
    internal suspend fun measurePlatforms(link: String, onResult: (Platform, String) -> Unit) {
        onMain {
            check(!closed && user.sourceEnabled(link)) { "请先启用音源" }
            check(link in cloud.sourceUrls || link in user.customScriptUrls) { "音源已移除" }
        }
        for (platform in Platform.entries) {
            currentCoroutineContext().ensureActive()
            while (MusicRuntime.resolving) kotlinx.coroutines.delay(100)
            if (!onMain { user.sourceEnabled(link) }) break
            if (!PlaybackSources.allowsScriptPlayback(platform)) {
                onResult(platform, "该平台使用账号授权线路")
                continue
            }
            val started = android.os.SystemClock.elapsedRealtime()
            val result = try {
                val sample = withTimeoutOrNull(8_000L) {
                    MusicCatalogAdapters.search(platform, "晴天", 1).items.firstOrNull()
                }
                if (sample == null) "无测试歌曲"
                else if (PlaybackTaskPriority.background { exact(sample, "128k", link)?.takeUnless(PlaybackSources::isPreview) } != null)
                    (android.os.SystemClock.elapsedRealtime() - started).toString() + " ms"
                else "未找到可播放音源"
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                SourceResolutionPolicy.safeDiagnostic(error.message).take(100)
            }
            onResult(platform, result)
        }
    }

    /** Try groups in configured order; a preferred/cooling script can only reorder its own group. */
    suspend fun resolve(track: MusicTrack, quality: String, rejectedUrls: Set<String> = emptySet(),
                        downloadOnly: Boolean = false, downloadSource: String? = null,
                        fallbackQualities: List<String> = emptyList()): MusicTrack? {
        if (closed || !PlaybackSources.allowsScriptPlayback(track.platform)) return null
        val (custom, mode) = onMain { user.customScriptUrls.filter(user::sourceEnabled) to SourceRunMode.CLOUD_FIRST }
        val normalized = (listOf(quality) + if (downloadOnly) emptyList() else fallbackQualities)
            .map(SourceResolutionPolicy::normalizedQuality).distinct()
        val rejected = rejectedUrls.toSet()
        val key = ResolutionKey(track.copy(playableUri = ""), normalized, rejected, downloadOnly,
            downloadSource, mode, custom, cloud.revision, MusicAccountVault.sessionRevision, SourceNetworkEpoch.current(), onMain { user.disabledSourceUrls.toSet() })
        // Retain the existing bounded concurrency and per-request merge.
        val flight = registryMutex.withLock {
            val existing = inFlight[key]
            (existing ?: InFlight(scope.async(start = CoroutineStart.LAZY) {
                resolvePermits.withPermit { doResolve(track, normalized, rejected, downloadOnly, downloadSource, custom, mode) }
            }).also { inFlight[key] = it }).also { it.waiters++ }
        }
        return try {
            flight.deferred.await()
        } finally {
            // An abandoned foreground/preload lookup must not hold the shared WebView
            // while a new policy or song is being resolved. Other waiters remain intact.
            withContext(NonCancellable) {
                registryMutex.withLock {
                    flight.waiters--
                    if (flight.waiters == 0 && inFlight[key] === flight) {
                        inFlight.remove(key)
                        flight.deferred.cancel()
                    }
                }
            }
        }
    }

    /** WebView state and evaluateJavascript must stay on the UI looper; everything else is IO. */
    private suspend fun <T> onMain(block: suspend CoroutineScope.() -> T): T =
        withContext(Dispatchers.Main.immediate, block)

    private suspend fun doResolve(track: MusicTrack, qualities: List<String>, rejectedUrls: Set<String>,
                                  downloadOnly: Boolean, downloadSource: String?,
                                  custom: List<String>, mode: SourceRunMode): MusicTrack? = withContext(Dispatchers.IO) {
        // Foreground playback is not discretionary artwork/prefetch I/O. A finger
        // held on the screen must not consume the entire music URL deadline.
        if (closed) return@withContext null
        val failures = mutableListOf<String>()
        val firstPreview = AtomicReference<Triple<String, Long, MusicTrack>?>(null)
        CrashReportStore.phase("lx.resolve.${track.platform.key}")
        val correlation = onMain { MusicRuntime.correlationFor(track) }
            ?: java.util.UUID.randomUUID().toString().take(12)
        RuntimeLog.event("source.resolve", "request=$correlation platform=${track.platform.key} qualities=${qualities.joinToString()} mode=${mode.name} slots=$slotCount download=$downloadOnly")
        val accountRevision = MusicAccountVault.sessionRevision
        val networkEpoch = SourceNetworkEpoch.current()
        val disabled = onMain { user.disabledSourceUrls.toSet() }
        // A bounded ledger of already resolved alternatives avoids another full
        // race on media failure. Revalidate the address and current source policy.
        if (rejectedUrls.isNotEmpty() && !closed) {
            val backups = knownQueries(track, downloadOnly).filter {
                it.track != null && qualities.any { q -> AudioQualityPolicy.normalize(q) == AudioQualityPolicy.normalize(it.quality) } &&
                    (downloadSource == null || it.link == downloadSource) &&
                    it.track.playableUri !in rejectedUrls
            }.distinctBy { it.track?.playableUri }.take(2)
            for (backup in backups) {
                val candidate = backup.track ?: continue
                if (accountRevision != MusicAccountVault.sessionRevision || !onMain { user.sourceEnabled(backup.link) }) break
                RuntimeLog.event("source.backup", "id=" + RuntimeLog.sourceId(backup.link) + " task=recovery validating")
                if (SourceMediaCheck.ready(context, candidate) && accountRevision == MusicAccountVault.sessionRevision &&
                    networkEpoch == SourceNetworkEpoch.current() &&
                    onMain { user.sourceEnabled(backup.link) }) return@withContext candidate
                FailedAudioAddresses.mark(candidate)
            }
        }
        val meta = metadataFor(track)
        val lxTrack = meta.track
        RuntimeLog.event("source.metadata", "request=$correlation platform=${track.platform.key} state=${meta.status}")
        if (meta.status == LxTrackMetadata.State.MISSING_ID) throw IOException("METADATA_MISSING_ID")
        val attempted = ConcurrentHashMap.newKeySet<String>()
        suspend fun policyCurrent(): Boolean = onMain {
            !closed && accountRevision == MusicAccountVault.sessionRevision && SourceNetworkEpoch.current() == networkEpoch && user.disabledSourceUrls == disabled && user.customScriptUrls.filter(user::sourceEnabled) == custom
        }
        for (isCloud in mode.groups(custom.isNotEmpty())) {
            currentCoroutineContext().ensureActive()
            var groupFinished = false
            var scheduledLinks = emptyList<String>()
            val groupResult = withTimeoutOrNull(SourceResolutionPolicy.GROUP_MS) group@{
                if (isCloud && cloud.sourceUrls.isEmpty()) cloud.refresh(interactive = true)
                val revision = if (isCloud) cloud.revision else -1L
                val links = (if (isCloud) onMain { cloud.sourceUrls.filter(user::sourceEnabled) } else custom)
                    .distinct().filter { RemoteSources.isValidJsUrl(it) || LocalSourceScripts.isLocal(it) }
                val candidates = onMain {
                    val cooling = cooldown(track.platform)
                    val now = android.os.SystemClock.elapsedRealtime()
                    cooling.entries.removeAll { it.value <= now }
                    val ordered = SourceRunMode.CLOUD_FIRST.ordered(emptyList(), links,
                        preferred[track.platform], cooling.keys)
                    if (downloadSource != null) ordered.filter { it == downloadSource }
                    else ordered
                }.filterNot { it in attempted }.let { ordered ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    val available = ordered.filterNot { SourceHealth.cooling(track.platform.key + ":" + RuntimeLog.sourceId(it), now) }
                    val ranked = { values: List<String> -> values.sortedByDescending {
                        SourceHealth.score(track.platform.key + ":" + RuntimeLog.sourceId(it))
                    } }
                    // Cooling is a scheduling hint only. Never exclude a legal candidate
                    // just because a different recording or quality failed.
                    ranked(available) + ranked(ordered.filterNot { it in available })
                }
                // Continuously fill a free worker; a slow script must not block the next
                // candidate behind a completed failed sibling. Limit downloads and slots.
                scheduledLinks = candidates
                val ordinal = candidates.withIndex().associate { it.value to it.index + 1 }
                val workers = Semaphore(slotCount)
                // Each started source receives its own phase budgets. Waiting for a worker
                // consumes only the group deadline, not an artificially divided URL timeout.
                val attemptBudget = SourceResolutionPolicy.SCRIPT_MS + SourceResolutionPolicy.SOURCE_MS +
                    SourceResolutionPolicy.MEDIA_MS + 2_000L
                RuntimeLog.event("source.group", "cloud=$isCloud candidates=${candidates.size} revision=$revision")
                val result = firstSourceResult(candidates, attempt = { link ->
                    workers.withPermit {
                        if (!policyCurrent()) throw CancellationException("音源运行逻辑已更改")
                        if (!onMain { user.sourceEnabled(link) }) return@withPermit SourceAttempt(link, null, "音源已停用")
                        attempted.add(link)
                        RuntimeLog.count("sourceAttempts")
                        val sourceId = RuntimeLog.sourceId(link)
                        val started = android.os.SystemClock.elapsedRealtime()
                        val healthKey = track.platform.key + ":" + sourceId
                        var phase = "脚本下载"
                        RuntimeLog.event("source.attempt", "request=$correlation id=$sourceId cloud=$isCloud number=${ordinal[link]} platform=${track.platform.key} start")
                        try {
                            val resolved = withTimeout(attemptBudget) {
                            val bundle = withTimeout(SourceResolutionPolicy.SCRIPT_MS + 1_000L) {
                                prepareScript(link, revision)
                            }
                            phase = "等待独立音源引擎"
                            RuntimeLog.event("source.script", "id=$sourceId prepared digest=${bundle.digest.take(12)}")
                            val address = slotPool.borrow({ it.matches(link) }) { slot ->
                                slot.resolveOne(link, bundle, revision, lxTrack,
                                    qualities, rejectedUrls, downloadOnly, "$correlation:$sourceId:${ordinal[link]}") {
                                    phase = it
                                    MusicRuntime.reportResolutionPhase(track, it)
                                    RuntimeLog.event("source.phase", "id=$sourceId platform=${track.platform.key} phase=$phase")
                                }
                            }
                            // A URL is only a candidate. Playback races are won by a
                            // media-ready, non-preview full stream, not a callback.
                            phase = "媒体准备验证"
                            val validation = SourceMediaCheck.check(context, address)
                            if (validation == SourceMediaCheck.Result.PREVIEW) {
                                if (!downloadOnly) {
                                    val info = JSONObject(address.extra).put("nlmusicPreview", true)
                                    firstPreview.compareAndSet(null, Triple(link, revision, address.copy(extra = info.toString())))
                                }
                                throw IOException("MEDIA_PREVIEW")
                            }
                            if (validation != SourceMediaCheck.Result.FULL) {
                                FailedAudioAddresses.mark(address, kind = validation.quarantineKind())
                                throw IOException("MEDIA_${validation.name}")
                            }
                            onMain { markVerified(link, address, downloadOnly) }
                            address
                            }
                            RuntimeLog.event("source.attempt", "request=$correlation id=$sourceId resolved elapsedMs=${android.os.SystemClock.elapsedRealtime() - started}")
                            val actual = resolved?.let { runCatching { JSONObject(it.extra).optString("nlmusicActualQuality") }.getOrDefault("") }.orEmpty()
                            if (!downloadOnly) SourceHealth.record(healthKey, true, android.os.SystemClock.elapsedRealtime()-started,
                                BilibiliAudioPolicy.rank(actual), android.os.SystemClock.elapsedRealtime())
                            SourceAttempt(link, resolved, "")
                        } catch (timeout: TimeoutCancellationException) {
                            currentCoroutineContext().ensureActive()
                            RuntimeLog.event("source.attempt", "request=$correlation id=$sourceId timeout phase=$phase elapsedMs=${android.os.SystemClock.elapsedRealtime() - started}")
                            SourceAttempt(link, null, "$phase 超时")
                        } catch (cancel: CancellationException) {
                            RuntimeLog.event("source.attempt", "request=$correlation id=$sourceId cancelled phase=$phase")
                            throw cancel
                        } catch (e: Exception) {
                            val diagnostic = SourceResolutionPolicy.safeDiagnostic(e.message)
                            RuntimeLog.error("source.attempt", "request=$correlation id=$sourceId phase=$phase detail=$diagnostic", e)
                            if ((phase == "脚本下载" || phase == "脚本初始化") &&
                                e is IOException && LxHttpPolicy.failure(e) == "REQUEST_FAILED" &&
                                !diagnostic.contains("不支持") && !diagnostic.contains("授权") &&
                                !diagnostic.contains("HTTP ") && !diagnostic.contains("超时"))
                                SourceHealth.record(healthKey, false, android.os.SystemClock.elapsedRealtime()-started, 0, android.os.SystemClock.elapsedRealtime())
                            SourceAttempt(link, null, "$phase：$diagnostic")
                        }
                    }
                }, succeeds = { it.track != null }, onFailure = { attempt ->
                    MusicRuntime.reportResolutionPhase(track, "正在尝试备用线路")
                    failures.add("${if (isCloud) "云端" else "自定义"}音源 #${ordinal[attempt.link]}：${attempt.failure}")
                    // A single song/quality failure is not a source-wide fault.
                }, backupGraceMs = 750L, onBackup = { backup ->
                    RuntimeLog.event("source.backup", "id=" + RuntimeLog.sourceId(backup.link) + " retained=true")
                })
                if (result?.track != null) {
                    candidates.filterNot { it in attempted }.forEach { link ->
                        RuntimeLog.event("source.skipped", "id=" + RuntimeLog.sourceId(link) + " reason=validated_candidate")
                    }
                    if (!policyCurrent() || (isCloud && revision != cloud.revision) || !onMain { user.sourceEnabled(result.link) && (result.link in cloud.sourceUrls || result.link in user.customScriptUrls) })
                        throw CancellationException("音源运行逻辑已更改")
                    onMain {
                        preferred[track.platform] = result.link
                        cooldown(track.platform).remove(result.link)
                    }
                    RuntimeLog.event("source.group", "cloud=$isCloud selected=${RuntimeLog.sourceId(result.link)}")
                    return@group result.track
                }
                groupFinished = true
                null
            }
            if (groupResult != null) return@withContext groupResult
            if (!groupFinished) {
                scheduledLinks.filterNot { it in attempted }.forEach { link ->
                    RuntimeLog.event("source.skipped", "request=$correlation id=" + RuntimeLog.sourceId(link) + " reason=group_deadline")
                }
                RuntimeLog.event("source.group", "cloud=$isCloud deadline reached; queued/running attempts cancelled")
                failures.add(if (isCloud) "云端音源解析总时限已到" else "自定义音源解析总时限已到")
            }
        }
        if (!downloadOnly && policyCurrent()) {
            firstPreview.get()?.let { (link, revision, sample) ->
                if ((revision == -1L || revision == cloud.revision) &&
                    onMain { user.sourceEnabled(link) && (link in cloud.sourceUrls || link in user.customScriptUrls) })
                    return@withContext sample
            }
        }
        if (attempted.isEmpty()) throw IOException("暂无符合音源运行逻辑的可用音源：${cloud.lastRefreshIssue}")
        RuntimeLog.event("source.resolve", "request=$correlation platform=${track.platform.key} completed without URL failures=${failures.size}")
        throw IOException("本轮已尝试音源未返回可播放链接：${failures.takeLast(3).joinToString("；").ifBlank { "未返回地址" }}")
    }

    private data class SourceAttempt(val link: String, val track: MusicTrack?, val failure: String)

    private data class ScriptBundle(val digest: String, val info: String, val bootstrap: String, val quoted: String)
    private data class CachedBundle(val revision: Long, val at: Long, val bundle: ScriptBundle)
    private val bundles = LinkedHashMap<String, CachedBundle>(16, .75f, true)

    private suspend fun prepareScript(link: String, revision: Long): ScriptBundle {
        val now = android.os.SystemClock.elapsedRealtime()
        synchronized(bundles) {
            bundles[link]?.takeIf {
                it.revision == revision && now - it.at in 0..SourceResolutionPolicy.SCRIPT_TTL_MS
            }?.let { return it.bundle }
        }
        val bytes = if (LocalSourceScripts.isLocal(link)) runInterruptible { LocalSourceScripts.read(context, link) }
            else SourceTransport.readScript(link, SourceResolutionPolicy.MAX_SCRIPT_BYTES)
        val js = SourceResolutionPolicy.scriptBody(bytes.toString(Charsets.UTF_8))
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it.toInt() and 255)
        }
        val bundle = ScriptBundle(digest, LocalSourceScripts.scriptInfo(js).toString(),
            bridgeScript(context), JSONObject.quote(js))
        synchronized(bundles) {
            bundles[link] = CachedBundle(revision, android.os.SystemClock.elapsedRealtime(), bundle)
            while (bundles.size > 12) bundles.remove(bundles.keys.first())
        }
        return bundle
    }

    fun close() {
        closed = true
        scope.cancel()
        val dispose = Runnable { slots.forEach { it.disposeWebView() } }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) dispose.run()
        else android.os.Handler(android.os.Looper.getMainLooper()).post(dispose)
    }

    companion object {
        // [PERF-P0-2] The bundled bridge script is read once per process instead of on every
        // source initialization; assets are immutable for the lifetime of the app.
        @Volatile private var bridgeScriptText: String? = null
        private val bridgeScriptLock = Any()
        private fun bridgeScript(context: Context): String {
            bridgeScriptText?.let { return it }
            return synchronized(bridgeScriptLock) {
                bridgeScriptText ?: context.assets.open("lx-user-api-bridge.js")
                    .bufferedReader().use { it.readText() }.also { bridgeScriptText = it }
            }
        }

    }

    private inner class ScriptSlot {
        private val webMutex = Mutex()
        private var web: WebView? = null
        private var initialization: CompletableDeferred<Map<String, Set<String>>>? = null
        // All runtime mutations and JS delivery are main-looper confined; identity is per slot.
        private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()
        private val httpTasks = mutableMapOf<String, ScriptHttpTask>()
        @Volatile private var activeScript = ""
        fun matches(link: String): Boolean = activeScript == link
        private var activeDigest = ""
        private var activeRevision = -1L
        private var supported = emptyMap<String, Set<String>>()
        private var explicitlyDeclared = emptySet<String>()
        private var attemptId = ""

        suspend fun resolveOne(link: String, bundle: ScriptBundle, revision: Long, track: MusicTrack,
                               qualities: List<String>, rejectedUrls: Set<String>, downloadOnly: Boolean, correlation: String,
                               freshProbe: Boolean = false,
                               probeElapsed: ((Long) -> Unit)? = null,
                               phase: (String) -> Unit): MusicTrack = webMutex.withLock {
            // Acquire the slot before starting its own budget. All mutable WebView state is
            // accessed on main; suspended URL/network waits do not block the UI looper.
            try {
                withTimeout(SourceResolutionPolicy.SOURCE_MS) {
                    onMain {
                        if (closed) throw IOException("音源引擎已关闭")
                        attemptId = correlation
                        phase("脚本初始化")
                        CrashReportStore.phase("lx.slot.init")
                        if (activeScript != link || activeDigest != bundle.digest ||
                            activeRevision != revision || web == null)
                            withTimeout(SourceResolutionPolicy.INIT_MS) { initialize(link, bundle, revision) }
                        phase("能力匹配")
                        RuntimeLog.event("source.capability", "id=${RuntimeLog.sourceId(link)} platform=${track.platform.key} offered=${supported[track.platform.key].orEmpty().sorted().joinToString()}")
                        if (!freshProbe) declaredQualities[link] = revision to supported
                        val requests = supported[track.platform.key]?.let { offered ->
                            qualities.mapNotNull { SourceResolutionPolicy.offeredQuality(it, offered) }.distinct()
                        }.orEmpty()
                        if (requests.isEmpty() || (downloadOnly && track.platform.key !in explicitlyDeclared))
                            throw IOException("音源不支持${track.platform.title}请求的音质")
                        var failure = "未返回播放地址"
                        for (requested in requests) {
                            val key = QueryKey(link, bundle.digest, revision, track.libraryKey, requested, MusicAccountVault.sessionRevision, downloadOnly, SourceNetworkEpoch.current())
                            val gate = queryLocks[(key.hashCode() and Int.MAX_VALUE) % queryLocks.size]
                            val result = gate.withLock query@{
                                if (!user.sourceEnabled(link)) return@query null
                                val known = if (freshProbe) null else recent(key)
                                if (known != null && (known.track == null || known.track.playableUri !in rejectedUrls)) {
                                    failure = known.error.ifBlank { failure }
                                    return@query known.track
                                }
                                val started = android.os.SystemClock.elapsedRealtime()
                                if (web == null) {
                                    phase("重建音源运行时")
                                    withTimeout(SourceResolutionPolicy.INIT_MS) { initialize(link, bundle, revision) }
                                    if (requested !in supported[track.platform.key].orEmpty()) return@query null
                                }
                                phase("播放地址解析 ($requested)")
                                CrashReportStore.phase("lx.slot.request.${track.platform.key}")
                                val id = "music-${java.util.UUID.randomUUID()}"
                                val deferredUrl = CompletableDeferred<String>()
                                pending[id] = deferredUrl
                                try {
                                    if (web == null || closed) throw IOException("音源 WebView 不可用")
                                    val queryStarted = android.os.SystemClock.elapsedRealtime()
                                    evaluate("__nailongMusicUrl(${JSONObject.quote(id)}, ${JSONObject.quote(track.platform.key)}, ${track.toLxInfo()}, ${JSONObject.quote(requested)});")
                                    val rawUri = withTimeoutOrNull(SourceResolutionPolicy.URL_MS) { deferredUrl.await() }
                                        ?: throw IOException("当前音质播放地址解析超时")
                                    val uri = SafeNet.normalizeAudio(rawUri) ?: throw IOException("音源返回了无效或非公网 HTTP/HTTPS 播放地址")
                                    if (uri in rejectedUrls || FailedAudioAddresses.contains(track.libraryKey, uri))
                                        throw IOException("音源返回了刚刚播放失败的旧链接")
                                    if (httpTasks.isNotEmpty()) disposeWebView()
                                    val metadata = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
                                    metadata.remove("nlmusicCachedOnly")
                                    metadata.put("nlmusicRequestedQuality", requested)
                                    metadata.put("nlmusicDeclaredQuality", requested)
                                    metadata.put("nlmusicActualQuality", "unknown")
                                    metadata.put("nlmusicSource", RuntimeLog.sourceId(link))
                                    val found = track.copy(playableUri = uri, extra = metadata.toString())
                                    if (freshProbe) probeElapsed?.invoke(android.os.SystemClock.elapsedRealtime() - queryStarted)
                                    else remember(key, found, "", started)
                                    found
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (e: Exception) {
                                    failure = SourceResolutionPolicy.safeDiagnostic(e.message)
                                    if (!freshProbe) remember(key, null, failure, started)
                                    RuntimeLog.error("source.quality", "id=${RuntimeLog.sourceId(link)} quality=$requested detail=$failure", e)
                                    if (closed || failure.contains("地址格式或安全策略拒绝") ||
                                        failure.contains("音源请求必须使用公网 HTTP/HTTPS")) throw e
                                    disposeWebView()
                                    null
                                } finally { pending.remove(id) }
                            }
                            if (result != null && result.playableUri !in rejectedUrls) return@onMain result
                        }
                        throw IOException(failure)
                    }
                }
            } catch (error: Exception) {
                // Clear only the failed/cancelled slot, never another script's runtime.
                withContext(NonCancellable) { onMain { disposeWebView() } }
                throw error
            }
        }

        private suspend fun initialize(link: String, bundle: ScriptBundle, revision: Long) {
            // [PERF-P0-1/2] WebView construction and JS injection are confined to the main thread.
            // The expensive script read/quote already happened on IO in prepareScript().
            onMain {
                if (closed) throw IOException("音源引擎已关闭")
                disposeWebView()
                val w = WebView(context)
                web = w
                activeScript = link
                activeDigest = bundle.digest
                activeRevision = revision
                initialization = CompletableDeferred()
                supported = emptyMap()
                explicitlyDeclared = emptySet()
                w.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    blockNetworkLoads = true
                }
                w.addJavascriptInterface(Bridge(w), "NailongJsBridge")
                w.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                }
                withTimeout(8_000) { suspendCancellableCoroutine<Unit> { continuation ->
                    w.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            if (web === view) {
                                CrashReportStore.phase("lx.slot.renderer_exit")
                                val error = IOException("音源 WebView 渲染进程退出")
                                initialization?.completeExceptionally(error)
                                pending.values.forEach { it.completeExceptionally(error) }
                                if (continuation.isActive) continuation.resumeWithException(error)
                                disposeWebView()
                            }
                            return true
                        }
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                    }
                    w.loadDataWithBaseURL("https://nailong.invalid/", "<html><body></body></html>",
                        "text/html", "UTF-8", null)
                } }
                evaluate("globalThis.__nailongScriptInfo = ${bundle.info};" +
                    "globalThis.__nailongRawScript = ${bundle.quoted};\n${bundle.bootstrap}\n" +
                    "globalThis.__nailongRunScript();")
            }
            // [PERF-P0-1] Wait for the JS 'inited' callback off the main thread.
            val ready = onMain { initialization ?: throw IOException("音源引擎初始化已终止") }
            val capabilities = ready.await()
            onMain {
                if (web == null || initialization !== ready) throw IOException("音源引擎已重建")
                supported = capabilities
            }
            // Empty accepted declaration means known unsupported; do not create speculative quality jobs.
        }

        private fun evaluate(script: String) { web?.evaluateJavascript(script, null) }

        fun disposeWebView() {
            val old = web
            web = null
            val error = IOException("音源引擎已释放")
            initialization?.completeExceptionally(error)
            initialization = null
            pending.values.forEach { it.completeExceptionally(error) }
            pending.clear()
            val tasks = httpTasks.values.toList()
            httpTasks.clear()
            tasks.forEach { it.control.cancel(); it.job.cancel() }
            if (old != null) {
                runCatching { old.stopLoading() }
                runCatching { old.removeJavascriptInterface("NailongJsBridge") }
                runCatching { old.destroy() }
            }
            activeScript = ""
            activeDigest = ""
            activeRevision = -1L
            supported = emptyMap()
            explicitlyDeclared = emptySet()
        }

        private inner class Bridge(private val owner: WebView) {
            @JavascriptInterface
            fun post(action: String, raw: String) {
                if (raw.length > 2_000_000 || action.length > 32) return
                scope.launch {
                    if (web !== owner || closed) return@launch
                    when (action) {
                        "inited" -> {
                            val info = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
                            val sources = info.optJSONObject("sources") ?: JSONObject()
                            // LX Mobile v2 sends { sources: { kw: {type,actions,qualitys}, ... } }.
                            // The standard event has NO 'status' field; rejecting its absence
                            // made every standards-compliant source fail before URL resolution.
                            explicitlyDeclared = Platform.entries.filter {
                                sources.optJSONObject(it.key)?.optJSONArray("qualitys") != null
                            }.map { it.key }.toSet()
                            val enabled = Platform.entries.mapNotNull { platform ->
                                val desc = sources.optJSONObject(platform.key) ?: return@mapNotNull null
                                if (desc.optString("type") != "music") return@mapNotNull null
                                val actions = desc.optJSONArray("actions") ?: return@mapNotNull null
                                if ((0 until actions.length()).none { actions.optString(it) == "musicUrl" })
                                    return@mapNotNull null
                                val qualitys = desc.optJSONArray("qualitys")
                                // Older scripts omitted qualitys; keep compatibility with their
                                // declared musicUrl support, but honor explicit restrictions.
                                val offered = if (qualitys == null)
                                    setOf("128k", "320k")
                                else (0 until qualitys.length()).map { SourceResolutionPolicy.normalizedQuality(qualitys.optString(it)) }
                                    .filter { it in setOf("64k", "128k", "192k", "320k", "exhigh", "flac", "flac24bit", "hires", "atmos", "atmos_plus", "master", "hd") }.toSet()
                                if (offered.isEmpty()) null else platform.key to offered
                            }.toMap()
                            RuntimeLog.event("source.bridge", "id=${RuntimeLog.sourceId(activeScript)} initialized platforms=${enabled.keys.sorted().joinToString()} status=${info.optBoolean("status", true)}")
                            if (!info.has("status") || info.optBoolean("status", true))
                                initialization?.complete(enabled)
                            else initialization?.completeExceptionally(IOException("音源显式报告初始化失败"))
                        }
                        "musicUrl", "error" -> {
                            val json = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
                            pending[json.optString("key")]?.let { call ->
                                RuntimeLog.event("source.bridge", "id=${RuntimeLog.sourceId(activeScript)} callback=$action")
                                if (action == "musicUrl") call.complete(json.optString("url"))
                                else call.completeExceptionally(IOException(json.optString("message", "解析失败")))
                            }
                        }
                        "http" -> {
                            val request = runCatching { JSONObject(raw) }.getOrNull() ?: return@launch
                            val key = request.optString("requestKey")
                            if (key.isBlank() || key.length > 128 || httpTasks.containsKey(key)) return@launch
                            if (httpTasks.size >= SourceResolutionPolicy.HTTP_PENDING_PER_SLOT) {
                                runCatching { owner.evaluateJavascript("__nailongHttpResponse(${JSONObject.quote(key)}, {error:'HTTP_QUEUE_FULL'});", null) }
                                    .onFailure { error -> pending.values.forEach { it.completeExceptionally(error) } }
                                return@launch
                            }
                            val control = ScriptRequestControl()
                            val enqueuedAt = android.os.SystemClock.elapsedRealtime()
                            val deadline = enqueuedAt + request.optJSONObject("options")
                                .let { it?.optInt("timeout", 13_000) ?: 13_000 }.coerceIn(1_000, 60_000)
                            val job = scope.launch(start = CoroutineStart.LAZY) {
                                try {
                                    val sourceId = RuntimeLog.sourceId(activeScript)
                                    val httpId = RuntimeLog.sourceId(key)
                                    val httpAttempt = attemptId
                                    val result = httpScheduler.execute(deadline) {
                                        RuntimeLog.event("source.http.queue", "id=$sourceId attemptId=$httpAttempt httpId=$httpId waitMs=${android.os.SystemClock.elapsedRealtime() - enqueuedAt}")
                                        // Explicit script/slot cancellation closes the active OkHttp Call.
                                        try {
                                            runInterruptible(Dispatchers.IO) { fetchScriptRequest(request, control, sourceId, deadline, httpId, httpAttempt) }
                                        } finally { control.cancel() }
                                    } ?: JSONObject().put("error", "HTTP_REQUEST_DEADLINE")
                                    if (web === owner && httpTasks[key]?.control === control) {
                                        httpTasks.remove(key)
                                        try { owner.evaluateJavascript("__nailongHttpResponse(${JSONObject.quote(key)}, $result);", null) }
                                        catch (error: Exception) { pending.values.forEach { it.completeExceptionally(error) } }
                                    }
                                } finally {
                                    if (httpTasks[key]?.control === control) httpTasks.remove(key)
                                }
                            }
                            httpTasks[key] = ScriptHttpTask(control, job)
                            job.start()
                        }
                        "cancel" -> httpTasks.remove(raw)?.let { task ->
                            task.control.cancel()
                            task.job.cancel()
                        }
                        "scriptError" -> {
                            RuntimeLog.event("source.bridge", "id=${RuntimeLog.sourceId(activeScript)} JavaScript error=${SourceResolutionPolicy.safeDiagnostic(raw)}")
                            val error = IOException("音源脚本执行失败：${SourceResolutionPolicy.safeDiagnostic(raw)}")
                            if (initialization?.isCompleted == false) initialization?.completeExceptionally(error)
                            else pending.values.forEach { it.completeExceptionally(error) }
                        }
                    }
                }
            }

            @JavascriptInterface
            fun md5(data: String): String = runCatching {
                LxProtocol.md5Encoded(data)
            }.getOrDefault("")

            @JavascriptInterface
            fun aesEncrypt(input: String, mode: String, key: String, iv: String): String = runCatching {
                val algorithm = when (mode) {
                    "aes-128-cbc" -> "AES/CBC/PKCS5Padding"
                    "aes-128-ecb" -> "AES/ECB/NoPadding"
                    else -> throw IOException("不支持的 AES 模式")
                }
                val bytes = Base64.getDecoder().decode(input)
                val secret = Base64.getDecoder().decode(key)
                if (bytes.size > 1_000_000 || secret.size != 16) throw IOException("AES 参数无效")
                val cipher = Cipher.getInstance(algorithm)
                if (mode == "aes-128-cbc") cipher.init(Cipher.ENCRYPT_MODE,
                    SecretKeySpec(secret, "AES"), IvParameterSpec(Base64.getDecoder().decode(iv)))
                else cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret, "AES"))
                Base64.getEncoder().encodeToString(cipher.doFinal(bytes))
            }.getOrDefault("")

            @JavascriptInterface
            fun rsaEncrypt(input: String, publicKey: String): String = runCatching {
                val bytes = Base64.getDecoder().decode(input)
                val clean = publicKey.replace(Regex("-----[^-]+-----|\\s"), "")
                val rsa = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(clean)))
                val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, rsa)
                Base64.getEncoder().encodeToString(cipher.doFinal(bytes))
            }.getOrDefault("")
        }

    }

    /** Source requests follow LX UserApi v2: public HTTP(S), JSON/form/multipart and bounded binary responses. */
    private fun fetchScriptRequest(request: JSONObject, control: ScriptRequestControl, sourceId: String, deadline: Long, httpId: String, attemptId: String): JSONObject {
        val result = JSONObject()
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            control.check()
            val url = SafeNet.normalizeAudio(request.optString("url"))
                ?: throw IOException("音源请求必须使用有效公网 HTTP/HTTPS（地址格式或安全策略拒绝）")
            val options = request.optJSONObject("options") ?: JSONObject()
            val verb = options.optString("method", "GET").uppercase(java.util.Locale.ROOT)
            RuntimeLog.event("source.http", "id=$sourceId attemptId=$attemptId httpId=$httpId method=${if (verb in LxHttpPolicy.METHODS) verb else "unsupported"} start")
            if (verb !in LxHttpPolicy.METHODS) throw IOException("HTTP_METHOD_UNSUPPORTED")
            val headerJson = options.optJSONObject("headers") ?: JSONObject()
            val headers = mutableMapOf(
                "user-agent" to "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36",
                "accept" to "application/json",
            )
            headerJson.keys().forEach { name ->
                val key = name.lowercase(java.util.Locale.ROOT)
                if (name.matches(Regex("[A-Za-z0-9-]{1,60}")) &&
                    key !in setOf("host", "connection", "content-length", "proxy-authorization", "proxy-connection", "transfer-encoding", "upgrade"))
                    headers[key] = headerJson.optString(name).take(4096)
            }
            var body: ByteArray? = null
            if (verb !in setOf("GET", "HEAD")) {
                val form = options.optJSONObject("form")
                val formData = options.optJSONObject("formData")
                if (formData != null) {
                    // LX supports multipart formData. A source script's field values are
                    // capped as text; no arbitrary local file paths can be referenced.
                    val boundary = "NailongMusic" + System.nanoTime().toString(16)
                    val stream = java.io.ByteArrayOutputStream()
                    formData.keys().forEach { field ->
                        if (!field.matches(Regex("[A-Za-z0-9_.-]{1,80}")))
                            throw IOException("音源 multipart 字段名非法")
                        val value = formData.opt(field)
                        if (value !is String && value !is Number && value !is Boolean)
                            throw IOException("音源 multipart 只支持文本字段")
                        val part = "--$boundary\r\nContent-Disposition: form-data; name=\"$field\"\r\n\r\n$value\r\n"
                        stream.write(part.toByteArray(Charsets.UTF_8))
                    }
                    stream.write("--$boundary--\r\n".toByteArray(Charsets.UTF_8))
                    body = stream.toByteArray()
                    headers["content-type"] = "multipart/form-data; boundary=$boundary"
                } else if (form != null) {
                    val encoded = form.keys().asSequence().joinToString("&") { key ->
                        "${LxProtocol.encodeFormComponent(key)}=${LxProtocol.encodeFormComponent(form.optString(key))}"
                    }
                    body = encoded.toByteArray(Charsets.UTF_8)
                    headers.putIfAbsent("content-type", "application/x-www-form-urlencoded")
                } else if (options.has("body") && !options.isNull("body")) {
                    val obj = options.get("body")
                    body = (if (obj is String) obj else obj.toString()).toByteArray(Charsets.UTF_8)
                    headers.putIfAbsent("content-type", "application/json")
                }
            }
            if ((body?.size ?: 0) > 256 * 1024) throw IOException("音源请求体超限")
            var target = url
            var currentMethod = verb
            var currentBody = body
            var activeCall: Call? = null
            var response: Response? = null
            try {
                for (redirect in 0..4) {
                    control.check()
                    if (!SafeNet.validAudio(target)) throw IOException("音源请求重定向到了无效地址")
                    val remaining = (deadline - android.os.SystemClock.elapsedRealtime()).toInt()
                    if (remaining <= 0) throw java.net.SocketTimeoutException("音源 HTTP 请求超时")
                    val requestBuilder = Request.Builder().url(target)
                    headers.forEach { (name, value) -> requestBuilder.header(name, value) }
                    requestBuilder.method(currentMethod, if (currentMethod !in setOf("GET", "HEAD") &&
                        (currentBody != null || currentMethod in setOf("POST", "PUT", "PATCH")))
                        (currentBody ?: byteArrayOf()).toRequestBody(null) else null)
                    val call = SourceTransport.client(minOf(remaining, 10_000), remaining).newBuilder()
                        .callTimeout(remaining.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
                        .build().newCall(requestBuilder.build())
                    activeCall = call
                    control.attach(call)
                    val c = call.execute()
                    response = c
                    val code = c.code
                    if (code in setOf(301, 302, 303, 307, 308)) {
                        if (redirect == 4) throw IOException("重定向次数过多")
                        val redirectLocation = c.header("Location") ?: throw IOException("音源请求重定向缺少 Location")
                        val destination = URL(URL(target), redirectLocation).toString()
                        if (!SafeNet.validAudio(destination)) throw IOException("音源请求重定向到无效地址")
                        if ((code == 303 && currentMethod != "HEAD") || (code in setOf(301, 302) && currentMethod == "POST")) {
                            currentMethod = "GET"; currentBody = null
                            headers.keys.removeAll { it.equals("Content-Type", true) }
                        }
                        val from = URL(target); val to = URL(destination)
                        if (from.protocol == "https" && to.protocol != "https") throw IOException("拒绝 HTTPS 降级")
                        if (from.host != to.host || from.port != to.port || from.protocol != to.protocol)
                            headers.keys.removeAll { it.equals("Authorization", true) || it.equals("Cookie", true) || it.equals("Proxy-Authorization", true) }
                        target = destination
                        c.close(); response = null
                        control.detach(call); activeCall = null
                    } else break
                }
                val c = response ?: throw IOException("重定向次数过多")
                result.put("statusCode", c.code)
                result.put("statusMessage", c.message)
                result.put("ok", c.isSuccessful)
                result.put("failureCode", LxHttpPolicy.status(c.code))
                result.put("url", c.request.url.toString())
                val bytes = c.body?.byteStream()?.use {
                    InteractionNetworkGate.readLimited(it, 2 * 1024 * 1024, false)
                } ?: byteArrayOf()
                if (bytes.size > 2 * 1024 * 1024) throw IOException("音源响应过大")
                if (options.optBoolean("binary", false) || options.optString("responseType") in setOf("arraybuffer", "buffer")) {
                    // JSON cannot encode Uint8Array. JS rebuilds its byte array from
                    // the bounded base64 field before invoking the LX callback.
                    result.put("binaryBase64", Base64.getEncoder().encodeToString(bytes))
                } else {
                    val text = bytes.toString(Charsets.UTF_8)
                    // The LX response wrapper accepts JSON objects, arrays, primitives or text.
                    val json = if (text.isBlank() || options.optString("responseType") == "text" ||
                        c.header("Content-Type").orEmpty().startsWith("text/plain", true)) text else runCatching {
                        val tokener = org.json.JSONTokener(text)
                        val value = tokener.nextValue()
                        if (tokener.nextClean() == '\u0000') value else text
                    }.getOrDefault(text)
                    result.put("body", json)
                }
                val responseHeaders = JSONObject()
                c.headers.toMultimap().forEach { (name, values) ->
                    if (name != null && values != null && name.length <= 80 && values.isNotEmpty())
                        responseHeaders.put(name.lowercase(), values.first().take(1024))
                }
                result.put("headers", responseHeaders)
                RuntimeLog.event("source.http", "id=$sourceId attemptId=$attemptId httpId=$httpId HTTP=${c.code} code=${LxHttpPolicy.status(c.code)} bytes=${bytes.size} binary=${options.optBoolean("binary", false)} elapsedMs=${android.os.SystemClock.elapsedRealtime() - started}")
            } finally { response?.close(); activeCall?.let(control::detach) }
        } catch (e: Exception) {
            val code = LxHttpPolicy.failure(e)
            if (!control.isCancelled()) RuntimeLog.error("source.http", "id=$sourceId attemptId=$attemptId httpId=$httpId code=$code elapsedMs=${android.os.SystemClock.elapsedRealtime() - started}", e)
            result.put("error", "$code: ${SourceResolutionPolicy.safeDiagnostic(e.message).take(120)}")
        }
        return result
    }
}

/** Metadata keeps LX protocol fields, including kg hash/tx songmid, not only a display name. */
private fun MusicTrack.toLxInfo(): JSONObject {
    val fields = runCatching { JSONObject(extra) }.getOrDefault(JSONObject())
    val storedMid = fields.optString("songmid").takeUnless { it.isBlank() || it == "null" }
    fields.put("songmid", storedMid ?: id)
    val storedId = fields.optString("songId").takeUnless { it.isBlank() || it == "null" }
    if (platform == Platform.QQ) {
        val mid = LxProtocol.qqMid(storedMid.orEmpty()) ?: LxProtocol.qqMid(id)
        val numeric = LxProtocol.qqNumericId(storedId.orEmpty()) ?: LxProtocol.qqNumericId(id)
        if (mid != null) fields.put("songmid", mid) else fields.remove("songmid")
        if (numeric != null) fields.put("songId", numeric) else fields.remove("songId")
        val types = fields.optJSONArray("types")
        if (types != null) for (i in 0 until types.length()) {
            val type = types.optJSONObject(i) ?: continue
            type.optString("size").toLongOrNull()?.let { type.put("size", LxProtocol.displaySize(it)) }
        }
        val map = fields.optJSONObject("_types")
        map?.let { qualities -> qualities.keys().forEach { key ->
            val type = qualities.optJSONObject(key)
            type?.optString("size")?.toLongOrNull()?.let { bytes -> type.put("size", LxProtocol.displaySize(bytes)) }
        } }
    } else {
        val nativeId = when (platform) {
            Platform.KUGOU -> fields.optString("audioId").takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            Platform.MIGU -> fields.optString("nativeSongId").takeIf { it.isNotBlank() && it != "null" }
            else -> id.takeIf { it.isNotBlank() && it != "null" }
        }
        (storedId ?: nativeId)?.let { fields.put("songId", it) } ?: fields.remove("songId")
    }
    fields.put("name", title)
    fields.put("singer", artist)
    fields.put("source", platform.key)
    fields.put("img", cover)
    fields.put("albumName", fields.optString("albumName", ""))
    // Some LX sources compute signed requests from the LX interval string.
    if (!fields.has("interval") && duration > 0) {
        val totalSeconds = duration / 1000
        fields.put("interval", "%02d:%02d".format(java.util.Locale.ROOT,
            totalSeconds / 60, totalSeconds % 60))
    }
    if (!fields.has("_interval") && duration > 0)
        fields.put("_interval", duration / 1000)
    // Do not erase LX metadata quality entries or per-quality hashes. Some providers
    // require _types[quality].hash instead of the top-level song ID.
    if (!fields.has("types")) fields.put("types", JSONArray())
    if (!fields.has("_types")) fields.put("_types", JSONObject())
    if (!fields.has("typeUrl")) fields.put("typeUrl", JSONObject())
    return fields
}
