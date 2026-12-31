package com.apple.android.music

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.id3.ID3v24Tag
import org.jaudiotagger.tag.images.AndroidArtwork
import org.jaudiotagger.tag.wav.WavTag
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import android.content.SharedPreferences

/**
 * Native Android port of Pride-lee/lx-music-mobile:
 * downloadInfo.ts -> downloader.ts -> utils/download.ts -> localMediaMetadata.ts.
 * No playback cache, cross-platform fallback, account bypass or decryption. Optional
 * descending quality attempts stay within one configured source and the same song.
 * The configured source must lawfully provide the requested downloadable audio.
 */
internal enum class DownloadStatus { WAITING, RUNNING, WRITING, COMPLETED, ERROR, CANCELLED, INTERRUPTED }

internal data class SongDownloadTask(
    val title: String,
    val quality: DownloadQuality,
    val status: DownloadStatus = DownloadStatus.WAITING,
    val written: Long = 0,
    val total: Long? = null,
    val speed: Long = 0,
    val message: String = "等待下载",
) {
    val active: Boolean get() = status in setOf(DownloadStatus.WAITING, DownloadStatus.RUNNING, DownloadStatus.WRITING)
    val progress: Int? get() = total?.takeIf { it > 0 }?.let { (written.toDouble() * 100 / it).toInt().coerceIn(0, 100) }
}

/** Process-owned jobs survive screen changes/rotation; never retain an Activity. */
internal object SongDownloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val slots = Semaphore(2)
    private val recoveryMutex = Mutex()
    private val jobs = mutableMapOf<String, Job>()
    private val states = mutableStateMapOf<String, SongDownloadTask>()
    private data class Request(val track: MusicTrack, val settings: DownloadPreferences)
    private val requests = mutableMapOf<String, Request>()
    private var store: SharedPreferences? = null
    private val lastPersist = mutableMapOf<String, Long>()
    val tasks: Map<String, SongDownloadTask> get() = states
    fun key(song: MusicTrack) = "${song.platform.key}:${song.id}"
    fun task(song: MusicTrack) = states[key(song)]

    fun canDownload(song: MusicTrack): Boolean =
        song.id.isNotBlank() && !song.playableUri.startsWith("content://") &&
            !song.playableUri.startsWith("file://")

    // Same durable task-list principle as LX Mobile/Pride-lee's downloadInfo store.
    // A killed process does not own its former coroutines or partial MediaStore writes:
    // keep history and require an explicit retry, resolving a fresh authorized URL.
    fun restore(context: Context) {
        if (store != null) return
        val prefs = context.applicationContext.getSharedPreferences("nailong_download_tasks_v1", Context.MODE_PRIVATE)
        store = prefs
        prefs.all.forEach { (id, value) ->
            if (value !is String) return@forEach
            runCatching {
                val json = JSONObject(value)
                val song = MusicTrack.fromJson(json.getJSONObject("track")).copy(playableUri = "")
                if (key(song) != id || !canDownload(song)) return@runCatching
                val config = json.getJSONObject("settings")
                val settings = DownloadPreferences(
                    path = DownloadRules.normalizedPath(config.optString("path")) ?: DownloadRules.DEFAULT_PATH,
                    quality = DownloadQuality.fromId(config.optString("quality")),
                    template = config.optString("template").takeIf(DownloadRules::validTemplate) ?: "歌名-歌手",
                    writeTags = config.optBoolean("tags", true),
                    embedPicture = config.optBoolean("picture", true),
                    embedLyrics = config.optBoolean("lyrics", true),
                    embedTranslation = config.optBoolean("translation", true),
                    embedRomanization = config.optBoolean("romanization", true),
                    embedEnhanced = config.optBoolean("enhanced", true),
                    allowLowerQuality = config.optBoolean("lower", true),
                )
                val old = runCatching { DownloadStatus.valueOf(json.optString("status")) }
                    .getOrDefault(DownloadStatus.INTERRUPTED)
                val interrupted = old in setOf(DownloadStatus.WAITING, DownloadStatus.RUNNING, DownloadStatus.WRITING)
                requests[id] = Request(song, settings)
                states[id] = SongDownloadTask(song.title, DownloadQuality.fromId(json.optString("quality")),
                    status = if (interrupted) DownloadStatus.INTERRUPTED else old,
                    written = json.optLong("written").coerceAtLeast(0),
                    total = json.optLong("total", -1).takeIf { it >= 0 },
                    message = if (interrupted) "上次进程已结束；请检查下载目录后重试（重新获取音源）"
                        else json.optString("message"))
                if (interrupted) persist(id)
            }
        }
    }

    private fun persist(id: String, progressOnly: Boolean = false) {
        val prefs = store ?: return
        val task = states[id] ?: return
        val request = requests[id] ?: return
        val now = SystemClock.elapsedRealtime()
        if (progressOnly && now - (lastPersist[id] ?: 0L) < 2_000L) return
        lastPersist[id] = now
        val config = request.settings
        val json = JSONObject().put("track", request.track.copy(playableUri = "").toJson())
            .put("settings", JSONObject().put("path", config.path).put("quality", config.quality.id)
                .put("template", config.template).put("tags", config.writeTags)
                .put("picture", config.embedPicture).put("lyrics", config.embedLyrics)
                .put("translation", config.embedTranslation).put("romanization", config.embedRomanization)
                .put("enhanced", config.embedEnhanced).put("lower", config.allowLowerQuality))
            .put("quality", task.quality.id).put("status", task.status.name)
            .put("written", task.written).put("total", task.total ?: -1L).put("message", task.message)
        prefs.edit().putString(id, json.toString()).apply()
    }

    fun startBatch(context: Context, songs: List<MusicTrack>, settings: DownloadPreferences): Int {
        restore(context)
        val eligible = songs.distinctBy(::key).filter { canDownload(it) &&
            key(it) !in jobs && states[key(it)]?.status != DownloadStatus.COMPLETED }
        eligible.forEach { start(context, it, settings, announce = false) }
        Toast.makeText(context.applicationContext, "已加入 ${eligible.size} 首下载任务", Toast.LENGTH_SHORT).show()
        return eligible.size
    }

    fun retry(context: Context, id: String) {
        restore(context)
        val request = requests[id] ?: return
        if (states[id]?.status !in setOf(DownloadStatus.INTERRUPTED, DownloadStatus.ERROR, DownloadStatus.CANCELLED)) return
        start(context, request.track, request.settings)
    }

    fun start(context: Context, song: MusicTrack, settings: DownloadPreferences, announce: Boolean = true) {
        val app = context.applicationContext
        restore(app)
        if (!canDownload(song)) return
        val id = key(song)
        if (id in jobs) return
        val captured = settings.copy()
        RuntimeLog.event("download", "platform=${song.platform.key} quality=${captured.quality} queued")
        requests[id] = Request(song.copy(playableUri = ""), captured)
        states[id] = SongDownloadTask(song.title, captured.quality)
        persist(id)
        val published = AtomicReference<Pair<String, List<String>>?>(null)
        fun finish(saved: Pair<String, List<String>>) {
            RuntimeLog.event("download", "platform=${song.platform.key} completed warnings=${saved.second.size}")
            val result = "已保存：${saved.first}" + saved.second.takeIf { it.isNotEmpty() }
                ?.joinToString(prefix = "\n", separator = "；").orEmpty()
            states[id]?.let { states[id] = it.copy(status = DownloadStatus.COMPLETED, message = result, speed = 0) }
            persist(id)
            if (announce) Toast.makeText(app, result, Toast.LENGTH_LONG).show()
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                finish(slots.withPermit { runTask(app, song, captured, id, published) })
            } catch (cancel: CancellationException) {
                // A cancellation delivered after MediaStore publication must not claim
                // that the already committed file was cancelled or delete that file.
                val committed = published.get()
                if (committed != null) finish(committed)
                else states[id]?.let { states[id] = it.copy(status = DownloadStatus.CANCELLED, message = "已取消", speed = 0) }
                persist(id)
                throw cancel
            } catch (error: Exception) {
                RuntimeLog.error("download", "platform=${song.platform.key} failed", error)
                val message = (error.localizedMessage ?: "下载失败").take(200)
                states[id]?.let { states[id] = it.copy(status = DownloadStatus.ERROR, message = message, speed = 0) }
                persist(id)
                if (announce) Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            } finally {
                jobs.remove(id)
            }
        }
        jobs[id] = job
        job.start()
        if (announce) Toast.makeText(app, "已加入下载任务：${song.title}", Toast.LENGTH_SHORT).show()
    }

    fun cancel(id: String) { jobs[id]?.cancel() }
    fun dismiss(id: String) {
        if (states[id]?.active == true) return
        states.remove(id)
        requests.remove(id)
        lastPersist.remove(id)
        store?.edit()?.remove(id)?.apply()
    }

    private suspend fun update(id: String, block: (SongDownloadTask) -> SongDownloadTask) =
        withContext(Dispatchers.Main.immediate) {
            states[id]?.let { previous ->
                val next = block(previous)
                states[id] = next
                persist(id, progressOnly = previous.status == next.status &&
                    previous.quality == next.quality && previous.message == next.message)
            }
        }

    private data class Selection(val url: String, val size: Long?, val ext: String, val actualQuality: String,
                                 val cacheEligible: Boolean = false)

    private suspend fun resolve(context: Context, song: MusicTrack, quality: DownloadQuality,
                                source: String?, listenSave: Boolean = false, rejected: Set<String> = emptySet(), playbackRecovery: Boolean = false): Selection {
        if (song.platform != Platform.BILIBILI && !PlaybackSources.allowsScriptPlayback(song.platform))
            throw DownloadQualityUnavailable("DOWNLOAD_AUTHORIZATION_REQUIRED：该平台未提供经过验证的下载权限")
        val resolved = try {
            withTimeoutOrNull(SourceResolutionPolicy.LOOKUP_MS) {
                if (song.platform == Platform.BILIBILI) runInterruptible(Dispatchers.IO) {
                    BilibiliProvider.resolve(song, rejected = rejected, quality = quality.id, exact = !listenSave, audioOnly = true)
                } else MusicRuntime.sources(context).resolve(song.copy(playableUri = ""), quality.id,
                    rejectedUrls = rejected, downloadOnly = true, downloadSource = source)
            }
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw DownloadQualityUnavailable("音源未返回${quality.label}下载地址", error)
        } ?: throw DownloadQualityUnavailable("音源未返回${quality.label}下载地址；请检查音源与网络")
        check(resolved.sameSong(song)) { "下载音源返回了不同歌曲" }
        if ((playbackRecovery || listenSave) && PlaybackSources.isPreview(resolved))
            throw DownloadQualityUnavailable("Preview is not a full downloadable track")
        val url = resolved.playableUri
        require(SafeNet.validAudio(url)) { "无效的音频地址" }
        if (url in rejected || FailedAudioAddresses.contains(song.libraryKey, url))
            throw DownloadQualityUnavailable("音源返回已确认失败的地址")
        // Only the explicitly downloadable resolver result can authorize reuse.
        // In particular, an account-bound playback stream is not a download grant.
        val cacheEligible = listenSave && MusicResourceCache.canCacheAudio(resolved)
        if (cacheEligible) {
            val cachedSize = withContext(Dispatchers.IO) { MusicResourceCache.completeLength(context, url) }
            if (cachedSize != null) return Selection(url, cachedSize,
                DownloadRules.extension(url, quality.id, ""), "unknown", true)
        }
        // As in Pride-lee, HEAD is optional. Never download an audio body just to measure size.
        return withContext(Dispatchers.IO) {
            var size: Long? = null
            var type = ""
            try {
                val head = connect(url, song.platform, "HEAD", 5_000, listenSave)
                try {
                    if (head.code in 200..299) {
                        size = DownloadRules.contentLength(head.header("Content-Range"), head.header("Content-Length"))
                        type = head.header("Content-Type").orEmpty()
                    }
                } finally { head.close() }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: IOException) { /* some CDNs refuse HEAD */ }
            if (DownloadRules.badType(type)) type = "" // GET is authoritative; some CDNs return a synthetic HEAD response.
            Selection(url, size, DownloadRules.extension(url, quality.id, type),
                runCatching { JSONObject(resolved.extra).optString("nlmusicActualQuality").ifBlank { "unknown" } }.getOrDefault("unknown"),
                cacheEligible)
        }
    }

    // Provider-specific headers are the same as Pride-lee downloadInfo.ts; public
    // host validation and bounded redirects reuse Nailong's existing SafeNet guard.
    private fun connect(url: String, platform: Platform, method: String, timeout: Int, listenSave: Boolean = false): okhttp3.Response {
        val request = SourceTransport.mediaRequest(url, platform, method,
            if (platform == Platform.BILIBILI && method == "GET") "bytes=0-" else null)
        val call = SourceTransport.client(timeout, timeout, redirects = true).newBuilder()
            .callTimeout(if (method == "HEAD") timeout.toLong() else 300_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
            .build().newCall(request)
        if (listenSave) ListenSave.registerCall(call)
        return call.execute()
    }

    internal suspend fun saveWhileListening(context: Context, song: MusicTrack, settings: DownloadPreferences) {
        slots.withPermit {
            runTask(context, song, settings, "listen:${key(song)}",
                AtomicReference<Pair<String, List<String>>?>(null), listenSave = true)
        }
    }

    /** A last-resort same-song download. No public file, task, tags or playlist entry is created. */
    internal suspend fun recoverPlayback(context: Context, song: MusicTrack, qualities: List<String>,
                                         rejectedUrls: Set<String> = emptySet()): MusicTrack? {
        val app = context.applicationContext
        if (!canDownload(song)) return null
        val candidates = qualities.mapNotNull { DownloadQuality.fromIdOrNull(it) }.distinct()
        return recoveryMutex.withLock {
            val activeUri = withContext(Dispatchers.Main.immediate) { MusicRuntime.player(app).track?.playableUri }
            withContext(Dispatchers.IO) { PlaybackRecoveryFiles.clear(app, activeUri) }
            val user = MusicRuntime.user(app)
            val remote = MusicRuntime.remote(app)
            if (song.platform != Platform.BILIBILI && user.customScriptUrls.isEmpty() && remote.sourceUrls.isEmpty() &&
                user.allowsCloudAudioSources) {
                withTimeoutOrNull(20_000L) { remote.refresh() }
            }
            // Foreground recovery has its own serialized lane, not the background download slots.
            val rejected = rejectedUrls.toMutableSet()
            var attempts = 0
            for (quality in candidates) {
                for (pass in 0 until 3) {
                if (attempts >= 8) return@withLock null
                currentCoroutineContext().ensureActive()
                var selection: Selection? = null
                try {
                    val settings = DownloadPreferences(quality = quality, writeTags = false,
                        embedPicture = false, embedLyrics = false, allowLowerQuality = false)
                    attempts++
                    RuntimeLog.count("downloadRecoveries")
                    RuntimeLog.event("playback.downloadFallback", "task=recovery attempt=$attempts stage=resolve platform=${song.platform.key} quality=${quality.id}")
                    val selected = resolve(app, song, quality, null, rejected = rejected, playbackRecovery = true)
                    selection = selected
                    RuntimeLog.event("playback.downloadFallback", "task=recovery attempt=$attempts stage=transfer address=${RuntimeLog.sourceId(selected.url)}")
                    val saved = transferQuality(app, song, settings, quality, "recovery:${key(song)}",
                        AtomicReference<Pair<String, List<String>>?>(null), false, selected, playbackRecovery = true)
                    val extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject())
                    extra.remove("nlmusicCachedOnly")
                    extra.remove("nlmusicPreview")
                    extra.put("nlmusicRequestedQuality", quality.id)
                    extra.put("nlmusicActualQuality", "unknown")
                    extra.put("nlmusicPlaybackRecovery", true)
                    val candidate = song.copy(playableUri = saved.first, extra = extra.toString())
                    var usable = false
                    try {
                        usable = SourceMediaCheck.ready(app, candidate)
                        currentCoroutineContext().ensureActive()
                        if (usable) {
                            val evidence = AudioProbe.inspect(app, candidate)
                            return@withLock candidate.copy(extra = JSONObject(candidate.extra)
                                .put("nlmusicActualQuality", evidence?.actual ?: "unknown").toString())
                        }
                        rejected += selected.url
                        FailedAudioAddresses.mark(song, selected.url)
                    } finally {
                        if (!usable || !currentCoroutineContext().isActive) {
                            withContext(NonCancellable + Dispatchers.IO) { PlaybackRecoveryFiles.delete(app, saved.first) }
                        }
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) {
                    RuntimeLog.error("playback.downloadFallback", "task=recovery attempt=$attempts stage=${if (selection == null) "resolve" else "transfer_or_verify"} code=${LxHttpPolicy.failure(error)} platform=${song.platform.key} quality=${quality.id}", error)
                    val failed = selection
                    if (LxHttpPolicy.failure(error) == "HTTP_RATE_LIMITED") return@withLock null
                    if (failed == null) break
                    rejected += failed.url
                    FailedAudioAddresses.mark(song, failed.url)
                    withContext(Dispatchers.IO) { MusicResourceCache.invalidateAudioUrl(app, failed.url) }
                }
                }
            }
            null
        }
    }

    private suspend fun runTask(context: Context, song: MusicTrack, settings: DownloadPreferences,
                                id: String, published: AtomicReference<Pair<String, List<String>>?>,
                                listenSave: Boolean = false): Pair<String, List<String>> {
        val user = MusicRuntime.user(context)
        val remote = MusicRuntime.remote(context)
        if (song.platform != Platform.BILIBILI && user.customScriptUrls.isEmpty() && remote.sourceUrls.isEmpty()) {
            withTimeoutOrNull(20_000L) { remote.refresh() }
        }
        // Exact quality selection shares the source/quality ledger with playback and prefetch.
        val source: String? = null
        return settings.tryQualities { quality, attempt ->
            currentCoroutineContext().ensureActive()
            update(id) { it.copy(quality = quality, status = DownloadStatus.RUNNING,
                written = 0, total = null, speed = 0,
                message = if (attempt == 0) "正在获取${quality.label}下载地址"
                else "正在降档尝试：${quality.label}") }
            runQuality(context, song, settings.copy(quality = quality), settings.quality, source, id, published, listenSave)
        }
    }

    private suspend fun runQuality(context: Context, song: MusicTrack, settings: DownloadPreferences,
                                   requestedQuality: DownloadQuality, source: String?, id: String,
                                   published: AtomicReference<Pair<String, List<String>>?>, listenSave: Boolean = false): Pair<String, List<String>> {
        val rejected = mutableSetOf<String>()
        var lastFailure: DownloadQualityUnavailable? = null
        repeat(3) {
            val selected = resolve(context, song, settings.quality, source, listenSave, rejected)
            try {
                return transferQuality(context, song, settings, requestedQuality, id, published, listenSave, selected)
            } catch (failure: DownloadQualityUnavailable) {
                lastFailure = failure
                rejected += selected.url
                FailedAudioAddresses.mark(song, selected.url)
            }
        }
        throw lastFailure ?: DownloadQualityUnavailable("音源不可用")
    }

    private suspend fun transferQuality(context: Context, song: MusicTrack, settings: DownloadPreferences,
                                    requestedQuality: DownloadQuality, id: String,
                                    published: AtomicReference<Pair<String, List<String>>?>, listenSave: Boolean,
                                    selected: Selection, playbackRecovery: Boolean = false): Pair<String, List<String>> {
        return withContext(Dispatchers.IO) {
            val cacheDir = File(context.noBackupFilesDir, "song-download-staging")
            check(cacheDir.isDirectory || cacheDir.mkdirs()) { "无法创建下载临时目录" }
            // Crash leftovers are private and never published. Clean stale stages only.
            cacheDir.listFiles()?.filter { it.isFile && it.name.startsWith("nlm-") &&
                System.currentTimeMillis() - it.lastModified() > 24 * 60 * 60 * 1000L }?.forEach { it.delete() }
            var raw: File? = null
            var tagged: File? = null
            try {
                if (listenSave) ListenSave.reserve(context, selected.size ?: 64L * 1024 * 1024)
                var ext = selected.ext
                var downloaded = 0L
                if (listenSave && selected.cacheEligible) {
                    val cachedLength = MusicResourceCache.completeLength(context, selected.url)
                    if (cachedLength != null) {
                        ListenSave.reserve(context, cachedLength)
                        val stage = File.createTempFile("nlm-cache-", ".stage", cacheDir)
                        try {
                            if (MusicResourceCache.copyCompleteAudio(context, selected.url, stage)) {
                                val prefix = stage.inputStream().use { it.readNBytes(64) }
                                val actual = DownloadRules.detectedExtension(prefix)
                                if (actual != null) {
                                    val detected = if (actual == "mp3" && prefix.size >= 3 &&
                                        prefix.copyOfRange(0, 3).contentEquals("ID3".toByteArray()) &&
                                        ext in setOf("flac", "aac")) ext else actual
                                    val matches = when (settings.quality) {
                                        DownloadQuality.LOSSLESS, DownloadQuality.HIRES -> detected == "flac"
                                        DownloadQuality.ATMOS, DownloadQuality.ATMOS_PLUS, DownloadQuality.MASTER -> detected != "mp3"
                                        else -> true
                                    }
                                    if (matches) {
                                        ext = detected
                                        val renamed = File.createTempFile("nlm-raw-", ".$ext", cacheDir)
                                        raw = renamed
                                        check(renamed.delete() && stage.renameTo(renamed)) { "缓存暂存文件移动失败" }
                                        downloaded = renamed.length()
                                        verifyAudio(renamed, song, settings.quality)
                                        RuntimeLog.event("listen.save", "task=archive cache=complete bytes=$downloaded")
                                    }
                                }
                            }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { raw?.delete(); raw = null; downloaded = 0L; ext = selected.ext }
                        finally { stage.delete() }
                    }
                }
                if (raw == null) {
                val connection = try { connect(selected.url, song.platform, "GET", 30_000, listenSave) }
                catch (error: IOException) {
                    currentCoroutineContext().ensureActive()
                    throw DownloadQualityUnavailable("音频连接失败", error)
                }
                try {
                    RuntimeLog.event("download.audio", "task=" + if (listenSave) "archive HTTP=" + connection.code else "download HTTP=" + connection.code)
                    // Rate limiting applies to the source, not to a particular quality.
                    if (connection.code == 429) throw LxHttpPolicy.RateLimited()
                    if (!MediaTransferPolicy.completeResponse(connection.code, connection.header("Content-Range"), connection.header("Content-Length")))
                        throw DownloadQualityUnavailable("DOWNLOAD_HTTP_${connection.code}_INCOMPLETE")
                    val type = connection.header("Content-Type").orEmpty()
                    if (DownloadRules.badType(type) || MediaTransferPolicy.errorType(type)) throw DownloadQualityUnavailable("DOWNLOAD_NON_AUDIO_RESPONSE")
                    val length = DownloadRules.contentLength(connection.header("Content-Range"), connection.header("Content-Length"))
                        ?: selected.size
                    if (playbackRecovery && length != null && length > 256L * 1024 * 1024)
                        throw DownloadQualityUnavailable("Recovery audio exceeds 256 MiB")
                    if (length != null && length > cacheDir.usableSpace) throw IOException("本机存储空间不足")
                    if (listenSave) ListenSave.reserve(context, length ?: 64L * 1024 * 1024)
                    (connection.body?.byteStream() ?: throw DownloadQualityUnavailable("音频响应为空")).buffered().use { input ->
                        val prefix = ByteArray(64)
                        var prefixSize = 0
                        while (prefixSize < prefix.size) {
                            val n = readAudio(input, prefix, prefixSize, prefix.size - prefixSize)
                            if (n <= 0) break
                            prefixSize += n
                        }
                        val first = prefix.copyOf(prefixSize)
                        val actual = DownloadRules.detectedExtension(first) ?: throw DownloadQualityUnavailable("响应不是受支持的完整音频文件")
                        val declared = DownloadRules.extension(selected.url, settings.quality.id, type)
                        // ID3 may appear before AAC/FLAC; use the declared format only for
                        // an ID3-prefixed stream with a credible declared audio container.
                        ext = if (actual == "mp3" && first.size >= 3 && first.copyOfRange(0, 3).contentEquals("ID3".toByteArray()) &&
                            declared in setOf("flac", "aac")) declared else actual
                        if (song.platform != Platform.BILIBILI && settings.quality in setOf(DownloadQuality.LOSSLESS, DownloadQuality.HIRES) && ext != "flac")
                            throw DownloadQualityUnavailable("音源没有返回所选 FLAC 音质")
                        if (song.platform != Platform.BILIBILI && settings.quality in setOf(DownloadQuality.ATMOS, DownloadQuality.ATMOS_PLUS, DownloadQuality.MASTER) &&
                            ext == "mp3") throw DownloadQualityUnavailable("音源未返回所选高阶音质")
                        raw = File.createTempFile("nlm-raw-", ".$ext", cacheDir)
                        update(id) { it.copy(status = DownloadStatus.RUNNING, total = length, message = "下载中") }
                        requireNotNull(raw).outputStream().buffered().use { output ->
                            output.write(first)
                            downloaded = first.size.toLong()
                            val buffer = ByteArray(64 * 1024)
                            var last = SystemClock.elapsedRealtime()
                            var lastBytes = downloaded
                            var checkedBytes = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = readAudio(input, buffer, 0, buffer.size)
                                if (n < 0) break
                                if (n == 0) continue
                                val nextBytes = downloaded + n
                                if (playbackRecovery && nextBytes > 256L * 1024 * 1024)
                                    throw DownloadQualityUnavailable("Recovery audio exceeds 256 MiB")
                                if (listenSave && (nextBytes - checkedBytes >= 1024 * 1024 || nextBytes > (length ?: 64L * 1024 * 1024))) {
                                    ListenSave.reserve(context, maxOf(length ?: 64L * 1024 * 1024, nextBytes),
                                        (length ?: nextBytes).minus(downloaded).coerceAtLeast(n.toLong()))
                                    checkedBytes = nextBytes
                                }
                                output.write(buffer, 0, n)
                                downloaded = nextBytes
                                val now = SystemClock.elapsedRealtime()
                                if (now - last >= 500L) {
                                    val speed = (downloaded - lastBytes) * 1000 / (now - last).coerceAtLeast(1)
                                    update(id) { it.copy(written = downloaded, speed = speed) }
                                    last = now; lastBytes = downloaded
                                }
                            }
                        }
                    }
                    val expected = DownloadRules.contentLength(connection.header("Content-Range"), connection.header("Content-Length"))
                    if (!MediaTransferPolicy.completeBytes(downloaded, expected))
                        throw DownloadQualityUnavailable("音频文件下载不完整")
                } finally { connection.close() }
                }
                currentCoroutineContext().ensureActive()
                val original = requireNotNull(raw)
                RuntimeLog.event("download.audio", "task=${if (playbackRecovery) "recovery" else if (listenSave) "archive" else "download"} phase=verify bytes=$downloaded format=$ext")
                val verifiedEvidence = verifyAudio(original, song, settings.quality)
                if(song.platform == Platform.BILIBILI || ext == "m4a") verifyBilibiliAudio(original, if (song.platform == Platform.BILIBILI) settings.quality.id else "")
                if (playbackRecovery) {
                    val directory = File(context.cacheDir, "playback-recovery")
                    check(directory.isDirectory || directory.mkdirs())
                    val file = File.createTempFile("recovery-", ".$ext", directory)
                    try {
                        original.copyTo(file, overwrite = true)
                        currentCoroutineContext().ensureActive()
                        val uri = PlaybackRecoveryFiles.uri(context, file)
                        return@withContext uri to emptyList<String>()
                    } catch (error: Throwable) { file.delete(); throw error }
                }
                update(id) { it.copy(status = DownloadStatus.WRITING, written = downloaded,
                    total = downloaded, speed = 0, message = "写入歌曲信息") }
                val warnings = mutableListOf<String>()
                if (song.platform == Platform.BILIBILI) warnings += "实际音质："+AudioQualityPolicy.label(selected.actualQuality)
                else if (settings.quality != requestedQuality)
                    warnings += "原选音质 ${requestedQuality.label} 不可用，已按 ${settings.quality.label} 下载"
                var lyricLines = emptyList<LyricLine>()
                var lyrics = ""
                if (settings.embedLyrics) {
                    lyricLines = optional(warnings, "歌词读取失败") {
                        LyricRepository.get(context, song)
                    }.orEmpty()
                    lyrics = DownloadRules.lyrics(lyricLines, settings)
                    if (lyrics.isBlank()) warnings += "当前音源未提供可用歌词"
                }
                // Write a staging copy: if the tag library fails, keep the original audio.
                if (settings.writeTags || settings.embedPicture || settings.embedLyrics) {
                    val cover = if (settings.embedPicture) optional(warnings, "封面读取失败") {
                        val known = song.cover.takeIf { it.startsWith("https://") }
                        val image = known?.let { ArtworkCache.load(it) }
                            ?: ArtworkCache.coverFor(song).takeIf { it.startsWith("https://") }?.let { ArtworkCache.load(it) }
                        image
                    } else null
                    if (settings.writeTags || cover != null || lyrics.isNotBlank()) {
                        optional(warnings, "标签写入失败，已保留原始音频") {
                            val copy = File.createTempFile("nlm-tag-", ".$ext", cacheDir)
                            tagged = copy
                            original.copyTo(copy, overwrite = true)
                            SongDownloadTags.write(copy, song, settings.writeTags, cover, lyrics, warnings)
                            verifyAudio(copy, song, settings.quality)
                        } ?: run { tagged?.delete(); tagged = null }
                    }
                }
                currentCoroutineContext().ensureActive()
                val actualArchiveQuality = verifiedEvidence.actual ?: "unknown"
                val baseName = DownloadRules.fileBase(settings.template, song.title, song.artist, song.albumName,
                    song.platform.key, song.id, actualArchiveQuality)
                val file = tagged ?: original
                if (listenSave) ListenSave.reserve(context, file.length(), 0L)
                val savedName = publish(context, file, baseName, if (listenSave) ListenSave.AUDIO_EXTENSION else ext, settings.path,
                    reserveLyrics = lyrics.isNotBlank() || listenSave, requireIndex = listenSave,
                    onCommitted = { uri ->
                         if (listenSave) ListenSave.remember(context, song.copy(extra = runCatching { JSONObject(song.extra) }.getOrDefault(JSONObject()).put("nlmusicActualQuality", actualArchiveQuality).put("nlmusicArchiveFormat", ext).toString()), uri, file.length())
                         else DownloadedAudioIndex.remember(context, song, actualArchiveQuality, uri, file.length())
                     })
                // The audio is committed: cancellation/fallback failures must not turn it into a failed download.
                published.set(savedName to (warnings.toList() +
                    if (lyrics.isNotBlank()) listOf("附加歌词尚未全部保存") else emptyList()))
                if (settings.writeTags || lyrics.isNotBlank()) {
                    optional(warnings, "本地歌曲信息索引写入失败") {
                        LocalAudioMetadata.rememberDownload(context, file, song,
                            if (lyrics.isNotBlank()) DownloadRules.lyrics(
                                if (settings.embedEnhanced) lyricLines else lyricLines.map { it.copy(words = emptyList()) },
                                settings.copy(embedEnhanced = true)) else "")
                    }
                }
                if (lyrics.isNotBlank()) {
                    optional(warnings, "独立歌词文件写入失败") {
                        val plain = DownloadRules.lyrics(lyricLines, settings.copy(
                            embedTranslation = false, embedRomanization = false, embedEnhanced = false))
                        val lrc = File.createTempFile("nlm-lyric-", ".lrc", cacheDir)
                        try {
                            lrc.writeText(plain, Charsets.UTF_8)
                            val stem = savedName.substringAfterLast('/').substringBeforeLast('.')
                            val side = publish(context, lrc, stem, "lrc", settings.path)
                            if (side.substringAfterLast('/') != "$stem.lrc")
                                warnings += "歌词文件存在重名，已另存：${side.substringAfterLast('/')}"
                        } finally { lrc.delete() }
                    }
                }
                (savedName to warnings.toList()).also { published.set(it) }
            } finally {
                tagged?.delete()
                raw?.delete()
            }
        }
    }

    private suspend fun readAudio(input: java.io.InputStream, buffer: ByteArray, offset: Int, length: Int): Int =
        try {
            currentCoroutineContext().ensureActive()
            input.read(buffer, offset, length)
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw DownloadQualityUnavailable("音频读取失败", error)
        }

    private suspend fun <T> optional(warnings: MutableList<String>, message: String, block: suspend () -> T): T? =
        try { block() } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { warnings += message; null }

    /**
     * Guard against previews or mislabeled/lower-tier audio when Android can read metadata.
     * Bit depth/Atmos/master cannot be universally authenticated from a URL, and are not fabricated.
     */
    private fun verifyBilibiliAudio(file: File, tier: String) {
        val extractor=android.media.MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val formats=(0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            val mimes=formats.map { it.getString(android.media.MediaFormat.KEY_MIME).orEmpty() }
            if(mimes.none { it.startsWith("audio/") } || mimes.any { it.startsWith("video/") })
                throw DownloadQualityUnavailable("哔哩哔哩返回的不是独立音轨")
            if(tier == "flac" && mimes.none { it.contains("flac",true) })
                throw DownloadQualityUnavailable("无损音轨编码验证失败")
        } catch(e: DownloadQualityUnavailable) { throw e }
        catch(e: Exception) { throw DownloadQualityUnavailable("设备无法验证独立音轨",e) }
        finally { extractor.release() }
    }

    private fun verifyAudio(file: File, song: MusicTrack, quality: DownloadQuality): AudioEvidence {
        // ID3 by itself is not evidence of FLAC/AAC. Read the real stream header
        // after the tag before accepting an opaque URL as a higher-quality file.
        if (file.extension in setOf("flac", "aac")) java.io.RandomAccessFile(file, "r").use { input ->
            val header = ByteArray(10)
            if (input.length() >= header.size.toLong()) input.readFully(header)
            if (header.copyOfRange(0, 3).contentEquals("ID3".toByteArray())) {
                val offset = DownloadRules.id3AudioOffset(header)
                    ?: throw DownloadQualityUnavailable("音频 ID3 标签无效")
                if (offset >= input.length()) throw DownloadQualityUnavailable("音频文件缺少实际音频数据")
                input.seek(offset)
                val bytes = ByteArray(minOf(64L, input.length() - offset).toInt())
                input.readFully(bytes)
                if (DownloadRules.detectedExtension(bytes) != file.extension)
                    throw DownloadQualityUnavailable("实际音频格式与所选音质不一致")
            }
        }
        val extractor = android.media.MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            if ((0 until extractor.trackCount).none { extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") })
                throw DownloadQualityUnavailable("DOWNLOAD_NO_AUDIO_TRACK")
        } catch (e: DownloadQualityUnavailable) { throw e }
        catch (e: Exception) { throw DownloadQualityUnavailable("DOWNLOAD_CONTAINER_UNVERIFIED", e) }
        finally { extractor.release() }
        val retriever = android.media.MediaMetadataRetriever()
        try {
            val metadata = try {
                retriever.setDataSource(file.absolutePath)
                val duration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                val bitrate = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                duration to bitrate
            } catch (e: Exception) { throw DownloadQualityUnavailable("DOWNLOAD_METADATA_UNVERIFIED", e) }
            val duration = metadata.first
            if (duration == null || duration <= 0L) throw DownloadQualityUnavailable("DOWNLOAD_DURATION_UNVERIFIED")
            if (PreviewDurationPolicy.isPreview(duration, song.duration) || (song.duration >= 30_000 && duration < song.duration * 0.80))
                throw DownloadQualityUnavailable("音源返回的音频明显短于完整歌曲，未保存试听片段")
            val bitrate = metadata.second
            val evidence = AudioHeader.inspect(file.inputStream().use { it.readNBytes(64 * 1024) }, file.length(), duration)
            if (quality == DownloadQuality.HIRES && (evidence.bitDepth ?: 0) < 24)
                throw DownloadQualityUnavailable("DOWNLOAD_HIRES_UNVERIFIED")
            if (quality == DownloadQuality.HIGH && file.extension == "mp3" && bitrate != null && bitrate < 256_000)
                throw DownloadQualityUnavailable("音源返回的码率低于所选高品音质")
            return evidence.copy(estimated = false)
        } finally { runCatching { retriever.release() } }
    }

    private val publishLock = kotlinx.coroutines.sync.Mutex()

    /** Scoped storage: MediaStore creates an owned pending row, then atomically publishes it. */
    internal suspend fun publishArchiveAsset(context: Context, file: File, base: String, ext: String,
                                               onCommitted: (android.net.Uri) -> Unit): String =
        publish(context, file, base, ext, ListenSave.PATH, requireIndex = true, onCommitted = onCommitted)

    private suspend fun publish(context: Context, file: File, base: String, ext: String, path: String,
                                reserveLyrics: Boolean = false, requireIndex: Boolean = false, onCommitted: ((android.net.Uri) -> Unit)? = null): String {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relative = DownloadRules.relativePath(path)
        // Serialize allocation in this process; MediaStore also makes names unique against
        // other applications' invisible files. No file is opened with overwrite semantics.
        val uri = publishLock.withLockCompat {
            val taken = mutableSetOf<String>()
            // Other applications' rows may be hidden by scoped storage. MediaStore
            // itself still allocates a non-overwriting name on insertion.
            try {
                resolver.query(collection, arrayOf(MediaStore.Downloads.DISPLAY_NAME),
                    "${MediaStore.Downloads.RELATIVE_PATH} = ?", arrayOf(relative), null)?.use { cursor ->
                    while (cursor.moveToNext()) taken += cursor.getString(0).lowercase(Locale.ROOT)
                }
            } catch (_: SecurityException) { }
            var index = 0
            var name = "$base.$ext"
            val occupiedStems = if (reserveLyrics) taken.map { it.substringBeforeLast('.') }.toSet() else emptySet()
            while (name.lowercase(Locale.ROOT) in taken ||
                reserveLyrics && name.substringBeforeLast('.').lowercase(Locale.ROOT) in occupiedStems) {
                index++
                name = "$base ($index).$ext"
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, when (ext) {
                    "lrc" -> "text/plain"
                    ListenSave.COVER_EXTENSION, ListenSave.AUDIO_EXTENSION -> "application/octet-stream"
                    "jpg" -> "image/jpeg"
                    else -> DownloadRules.mime(ext)
                })
                put(MediaStore.Downloads.RELATIVE_PATH, relative)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            requireNotNull(resolver.insert(collection, values)) { "无法创建下载文件" }
        }
        try {
            requireNotNull(resolver.openOutputStream(uri, "w")) { "无法打开下载文件" }.use { output ->
                file.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            val realName = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "$base.$ext"
            if (ext == ListenSave.COVER_EXTENSION) check(Release32FeaturePolicy.isArchiveCoverName(realName)) {
                "系统未保留封面专用扩展名"
            }
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null, null) > 0) { "无法发布下载文件" }
            if (ext == ListenSave.AUDIO_EXTENSION) {
                val validAudioName = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.MIME_TYPE), null, null, null)
                    ?.use { it.moveToFirst() && it.getString(0).endsWith(".${ListenSave.AUDIO_EXTENSION}", true) &&
                        it.getString(1).equals("application/octet-stream", true) } == true
                check(validAudioName) { "系统未保留音频专用扩展名" }
            }
            if (ext == ListenSave.COVER_EXTENSION) {
                val validCover = resolver.query(uri,
                    arrayOf(MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.MIME_TYPE), null, null, null)
                    ?.use { it.moveToFirst() && Release32FeaturePolicy.isArchiveCoverName(it.getString(0)) &&
                        it.getString(1).equals("application/octet-stream", ignoreCase = true) } == true
                check(validCover) { "系统重新分类了封面文件，已取消保存以避免相册污染" }
            }
            // Indexing is best-effort; never delete an already published audio file.
            if (requireIndex) onCommitted?.invoke(uri) else runCatching { onCommitted?.invoke(uri) }
            return "$path/$realName"
        } catch (failure: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw failure
        }
    }

    private suspend inline fun <T> kotlinx.coroutines.sync.Mutex.withLockCompat(block: () -> T): T {
        lock()
        try { return block() } finally { unlock() }
    }
}

/** Based on CurrentMusicX's choice of Jaudiotagger/AndroidArtwork, not React Native bridge code. */
private object SongDownloadTags {
    @Synchronized fun write(file: File, song: MusicTrack, tags: Boolean, picture: Bitmap?,
                            lyrics: String, warnings: MutableList<String>) {
        TagOptionSingleton.getInstance().isAndroid = true
        val audio = AudioFileIO.read(file)
        val tag = audio.tagOrCreateAndSetDefault
        val rich: Tag = (tag as? WavTag)?.let { wav -> wav.getID3Tag() ?: ID3v24Tag().also(wav::setID3Tag) } ?: tag
        if (tags) {
            try {
                for ((key, value) in listOf(FieldKey.TITLE to song.title, FieldKey.ARTIST to song.artist,
                    FieldKey.ALBUM to song.albumName)) {
                    if (value.isNotBlank()) {
                        tag.setField(key, value)
                        if (rich !== tag) rich.setField(key, value)
                    }
                }
            } catch (_: Exception) { warnings += "部分歌曲标签未写入" }
        }
        if (picture != null) try {
            val bytes = ByteArrayOutputStream().use { out ->
                check(picture.compress(Bitmap.CompressFormat.JPEG, 92, out))
                out.toByteArray()
            }
            val artwork = object : AndroidArtwork() {
                override fun setImageFromData() = width > 0 && height > 0 && binaryData.isNotEmpty()
            }.apply {
                binaryData = bytes
                mimeType = "image/jpeg"
                pictureType = 3
                description = "Front cover"
                width = picture.width
                height = picture.height
            }
            rich.deleteArtworkField()
            rich.setField(artwork)
        } catch (_: Exception) { warnings += "专辑封面未写入" }
        if (lyrics.isNotBlank()) try { rich.setField(FieldKey.LYRICS, lyrics) }
        catch (_: Exception) { warnings += "歌词未写入" }
        audio.commit()
        val saved = AudioFileIO.read(file).tag
        val savedRich = (saved as? WavTag)?.getID3Tag() ?: saved
        if (tags && (listOf(FieldKey.TITLE to song.title, FieldKey.ARTIST to song.artist, FieldKey.ALBUM to song.albumName)
                .any { (key, value) -> value.isNotBlank() && savedRich.getFirst(key) != value })) warnings += "部分歌曲标签校验未通过"
        if (lyrics.isNotBlank() && savedRich.getFirst(FieldKey.LYRICS) != lyrics) warnings += "歌词校验未通过"
        if (picture != null && savedRich.firstArtwork == null) warnings += "封面校验未通过"
    }
}
