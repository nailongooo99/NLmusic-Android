package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.os.StatFs
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

/** Only this archive's indexed MediaStore rows are managed here; manual downloads are never pruned. */
internal object ListenSave {
    const val PATH = "/storage/emulated/0/Download/NLmusic/边听边存"
    const val AUDIO_EXTENSION = "NLmusicYinyue"
    const val COVER_EXTENSION = Release32FeaturePolicy.COVER_EXTENSION

    /** All archived covers use JPEG bytes. Restore the .jpg extension only in private
     * cache, never in shared storage. Bound file size and decoded dimensions. */
    fun decodeCover(context: Context, uri: Uri, thumbnailPx: Int = 720): android.graphics.Bitmap? = runCatching {
        val temp = File.createTempFile("nlmusic-cover-", ".jpg", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
            input.use { stream ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= 16L * 1024 * 1024) { "封面文件过大" }
                        out.write(buffer, 0, count)
                    }
                }
            }
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(temp.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outMimeType != "image/jpeg")
                return@runCatching null
            val target = thumbnailPx.coerceIn(64, 2048)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > target * 2) sample *= 2
            android.graphics.BitmapFactory.decodeFile(temp.path,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        } finally { temp.delete() }
    }.getOrNull()

    private fun privateCover(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { it.moveToFirst() && Release32FeaturePolicy.isArchiveCoverName(it.getString(0)) } == true
    }.getOrDefault(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val indexLock = Any()
    private val activeCall = AtomicReference<okhttp3.Call?>(null)
    private var owner: UserData? = null
    private var app: Context? = null
    private var worker: Job? = null
    private var foregroundPaused = false
    private var requeueOnCancel = false
    fun pauseForPlayback() {
        foregroundPaused = true
        if (worker?.isActive == true) requeueOnCancel = true
        activeCall.getAndSet(null)?.cancel()
        worker?.cancel()
    }
    fun resumeAfterPlayback() {
        foregroundPaused = false
        drain()
    }
    @Volatile private var enabled = false
    @Volatile private var limitGb = 20
    @Volatile private var protectedUri = ""
    @Volatile private var activeKey: String? = null
    private var reservation = 0L
    private val attempted = mutableMapOf<String, Long>()
    val revision = mutableIntStateOf(0)
    private val indexedRevisions = mutableStateMapOf<String, Int>()
    fun revisionFor(key: String): Int = indexedRevisions[key] ?: 0
    private val externalRevision = mutableIntStateOf(0)
    fun externalRevision(): Int = externalRevision.intValue
    private fun changed(key: String) {
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            revision.intValue++
            indexedRevisions[key] = revision.intValue
            if (indexedRevisions.size > 4096) {
                indexedRevisions.entries.sortedBy { it.value }.take(1024).map { it.key }
                    .forEach { indexedRevisions.remove(it) }
            }
        }
    }
    enum class State { WAITING, RUNNING, COMPLETED, ERROR, CANCELLED }
    data class Task(val track: MusicTrack, val state: State, val queuedAt: Long, val note: String = "")
    private val tasks = mutableStateMapOf<String, Task>()
    val taskStates: Map<String, Task> get() = tasks
    private fun prefs(context: Context) = context.getSharedPreferences("nlmusic_listen_save_v1", Context.MODE_PRIVATE)
    private fun taskPrefs(context: Context) = context.getSharedPreferences("nlmusic_listen_save_tasks_v2", Context.MODE_PRIVATE)
    private data class Asset(val uri: Uri, val bytes: Long)
    private data class Entry(val key: String, val uri: Uri, val track: MusicTrack, val bytes: Long,
                             val created: Long, val cover: Asset?, val lyric: Asset?) {
        val size: Long get() = bytes + (cover?.bytes ?: 0L) + (lyric?.bytes ?: 0L)
    }
    private fun parseEntry(key: String, raw: String?): Entry? = runCatching {
            val obj = JSONObject(requireNotNull(raw))
            val uri = Uri.parse(obj.getString("uri"))
            val track = MusicTrack.fromJson(obj.getJSONObject("track"))
            require(uri.scheme == "content" && track.id.isNotBlank() && key == track.libraryKey)
            fun asset(name: String): Asset? = obj.optJSONObject(name)?.let {
                val u = Uri.parse(it.getString("uri"))
                require(u.scheme == "content")
                Asset(u, it.getLong("bytes").coerceAtLeast(0L))
            }
            Entry(key, uri, track, obj.getLong("bytes").coerceAtLeast(0L),
                obj.getLong("created"), asset("cover"), asset("lyric"))
    }.getOrNull()

    private fun record(context: Context, key: String): Entry? =
        runCatching { parseEntry(key, prefs(context).getString(key, null)) }.getOrNull()

    private fun records(context: Context): List<Entry> = prefs(context).all.mapNotNull { (key, raw) ->
        parseEntry(key, raw as? String)
    }

    // Historical archives have the same key and JSON shape. Do not migrate or
    // infer a match from the title, filename, artist or another platform.
    fun hasAudio(context: Context, song: MusicTrack): Boolean {
        val entry = record(context, song.libraryKey) ?: return false
        return entry.bytes > 0 && runCatching {
            context.contentResolver.openFileDescriptor(entry.uri, "r")?.use { fd ->
                fd.statSize < 0 || fd.statSize == entry.bytes
            } == true
        }.getOrDefault(false)
    }

    fun isIndexedUri(context: Context, song: MusicTrack): Boolean =
        record(context, song.libraryKey)?.uri?.toString() == song.playableUri

    suspend fun playbackCopy(context: Context, song: MusicTrack): PlaybackSources.LocalCopy? =
        withContext(Dispatchers.IO) {
            val entry = record(context, song.libraryKey) ?: return@withContext null
            if (entry.bytes <= 0 || !readable(context, entry.uri)) return@withContext null
            val archived = entry.track.copy(playableUri = entry.uri.toString())
            val evidence = AudioProbe.inspect(context, archived) ?: return@withContext null
            val meta = runCatching { JSONObject(archived.extra) }.getOrDefault(JSONObject())
                .removeArchiveClaims()
            meta.put("nlmusicActualQuality", evidence.actual ?: "unknown")
                .put("nlmusicArchiveFormat", when (evidence.format) {
                    "FLAC" -> "flac"; "MP3" -> "mp3"; "AAC/ADTS" -> "aac"
                    "MP4/M4A" -> "m4a"; "WAV" -> "wav"; "APE" -> "ape"; "Ogg" -> "ogg"
                    else -> ""
                }).put("nlmusicSource", "listenSave")
            evidence.codec?.let { meta.put("nlmusicArchiveCodec", it) }
            if (evidence.format == "未知" || evidence.bytes?.let { it != entry.bytes } == true)
                return@withContext null
            PlaybackSources.LocalCopy(archived.copy(extra = meta.toString()),
                evidence.actual ?: "unknown", false, evidence.bytes, PlaybackSources.LocalKind.ARCHIVE)
        }

    private fun JSONObject.removeArchiveClaims(): JSONObject = apply {
        remove("nlmusicCachedOnly"); remove("nlmusicRequestedQuality"); remove("nlmusicActualQuality")
    }
    private fun store(context: Context, entry: Entry) {
        fun asset(a: Asset?) = a?.let { JSONObject().put("uri", it.uri.toString()).put("bytes", it.bytes) }
        val json = JSONObject().put("uri", entry.uri.toString()).put("bytes", entry.bytes)
            .put("created", entry.created).put("track", entry.track.copy(playableUri = "").toJson())
            .put("cover", asset(entry.cover)).put("lyric", asset(entry.lyric))
        check(prefs(context).edit().putString(entry.key, json.toString()).commit()) { "保存边听边存索引失败" }
        changed(entry.key)
    }
    private fun readable(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize != 0L } == true
    }.getOrDefault(false)
    private fun removeAsset(context: Context, uri: Uri): Boolean {
        // Access failure is not proof of deletion; retain index if a provider denies delete.
        return runCatching {
            context.contentResolver.delete(uri, null, null) > 0 ||
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)
                    ?.use { !it.moveToFirst() } == true
        }.getOrDefault(false)
    }
    private fun removeEntry(context: Context, entry: Entry, allowProtected: Boolean = false): Boolean {
        if (entry.key == activeKey || (!allowProtected && entry.uri.toString() == protectedUri)) return false
        val cover = entry.cover?.takeUnless { removeAsset(context, it.uri) }
        val lyric = entry.lyric?.takeUnless { removeAsset(context, it.uri) }
        val audioRemoved = removeAsset(context, entry.uri)
        if (audioRemoved && cover == null && lyric == null) {
            check(prefs(context).edit().remove(entry.key).commit())
            changed(entry.key)
            return true
        }
        // Keep failed sidecar deletions indexed for the next cleanup.
        store(context, entry.copy(bytes = if (audioRemoved) 0L else entry.bytes, cover = cover, lyric = lyric))
        return false
    }
    private fun bytesLimit() = limitGb.coerceIn(1, 200).toLong() * 1024 * 1024 * 1024

    /** Serialized worker: reserve before download, grow for unknown-length streams. */
    private fun pruneTo(context: Context, additional: Long) {
        if (additional > bytesLimit()) throw IOException("单个下载超过边听边存容量上限")
        val entries = records(context).sortedWith(compareBy<Entry> { it.created }.thenBy { it.key })
        var total = entries.sumOf { it.size }
        for (entry in entries) {
            if (total + additional <= bytesLimit()) break
            if (removeEntry(context, entry)) total -= entry.size
            else total = records(context).sumOf { it.size }
        }
        if (total + additional > bytesLimit()) throw IOException("边听边存空间不足，无法预留本次下载")
    }
    fun reserve(context: Context, required: Long, remainingWrite: Long = required) = synchronized(indexLock) {
        if (!enabled) throw CancellationException("边听边存已关闭")
        require(required >= 0 && remainingWrite >= 0)
        if (required > reservation) {
            pruneTo(context, required)
            reservation = required
        } else if (records(context).sumOf { it.size } + reservation > bytesLimit()) {
            pruneTo(context, reservation)
        }
        // Staged audio and its MediaStore copy may temporarily coexist on the same volume.
        val available = StatFs(context.noBackupFilesDir.absolutePath).availableBytes
        val shared = StatFs(android.os.Environment.getExternalStorageDirectory().absolutePath).availableBytes
        val needed = remainingWrite + required + 8L * 1024 * 1024
        if (minOf(available, shared) < needed) throw IOException("设备可用空间不足")
    }
    fun registerCall(call: okhttp3.Call) {
        activeCall.set(call)
        if (!enabled) call.cancel()
    }
    fun unregisterCall(call: okhttp3.Call) { activeCall.compareAndSet(call, null) }

    private fun persistTask(context: Context, task: Task) {
        val saved = task.track.copy(playableUri = "")
        val json = JSONObject().put("track", saved.toJson()).put("state", task.state.name)
            .put("queuedAt", task.queuedAt).put("note", task.note)
        // Task UI state is asynchronous; the published audio index still commits
        // synchronously on IO before the public file is exposed.
        taskPrefs(context).edit().putString(saved.libraryKey, json.toString()).apply()
        tasks[saved.libraryKey] = task.copy(track = saved)
        revision.intValue++
    }
    fun start(context: Context, user: UserData) {
        if (owner != null) return
        app = context.applicationContext
        // Provider deletions outside this app invalidate visible row badges too.
        runCatching {
            context.applicationContext.contentResolver.registerContentObserver(
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), true,
                object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        externalRevision.intValue++
                        revision.intValue++
                    }
                })
        }
        owner = user
        enabled = user.settings.listenSaveEnabled
        limitGb = user.settings.listenSaveLimitGb
        val c = context.applicationContext
        taskPrefs(c).all.forEach { (key, raw) ->
            runCatching {
                val obj = JSONObject(raw as String)
                val track = MusicTrack.fromJson(obj.getJSONObject("track")).copy(playableUri = "")
                require(track.libraryKey == key && SongDownloads.canDownload(track))
                val old = State.valueOf(obj.getString("state"))
                val state = if (old in setOf(State.WAITING, State.RUNNING)) {
                    if (enabled) State.WAITING else State.CANCELLED
                } else old
                val task = Task(track, state, obj.optLong("queuedAt"), obj.optString("note"))
                if (state != old) persistTask(c, task) else tasks[key] = task
            }
        }
        drain()
    }
    fun onSettingsChanged(context: Context, settings: Preferences) {
        enabled = settings.listenSaveEnabled
        limitGb = settings.listenSaveLimitGb
        val c = context.applicationContext
        if (!enabled) {
            // Cancel the live HTTP call as well as the coroutine, before changing task states.
            activeCall.getAndSet(null)?.cancel()
            worker?.cancel()
            tasks.values.toList().filter { it.state == State.WAITING || it.state == State.RUNNING }.forEach {
                runCatching { persistTask(c, it.copy(state = State.CANCELLED, note = "功能已关闭")) }
            }
        }
        scope.launch {
            try { withContext(Dispatchers.IO) { synchronized(indexLock) { pruneTo(c, 0L) } } }
            catch (c: CancellationException) { throw c }
            catch (e: Exception) { RuntimeLog.error("listen.save", "capacity cleanup", e) }
            revision.intValue++
            if (enabled) drain()
        }
    }
    fun onPlaying(context: Context, song: MusicTrack, user: UserData) {
        start(context, user)
        protectedUri = song.playableUri
        if (!enabled || PlaybackSources.isPreview(song)) return
        val c = context.applicationContext
        val local = song.playableUri.startsWith("content://")
        if (!local && (!SongDownloads.canDownload(song) || !SafeNet.validAudio(song.playableUri))) return
        val key = song.libraryKey
        val now = android.os.SystemClock.elapsedRealtime()
        if (tasks[key]?.state in setOf(State.WAITING, State.RUNNING) ||
            attempted[key]?.let { now - it < 60_000L } == true) return
        // Committed tracks with complete assets need not be queued. Check on IO.
        scope.launch {
            val record = withContext(Dispatchers.IO) { synchronized(indexLock) {
                record(c, key)
            } }
            if (!enabled || tasks[key]?.state in setOf(State.WAITING, State.RUNNING)) return@launch
            if (local && record?.uri?.toString() != song.playableUri) return@launch
            val complete = withContext(Dispatchers.IO) {
                record != null && playbackCopy(c, song) != null &&
                    record.cover?.let { readable(c, it.uri) && privateCover(c, it.uri) } == true &&
                    record.lyric?.let { readable(c, it.uri) } == true
            }
            if (complete || !enabled || tasks[key]?.state in setOf(State.WAITING, State.RUNNING)) return@launch
            attempted[key] = now
            if (attempted.size > 512) attempted.entries.removeAll { now - it.value >= 60_000L }
            try {
                persistTask(c, Task(record?.track ?: song, State.WAITING, System.currentTimeMillis()))
                drain()
            } catch (e: Exception) { RuntimeLog.error("listen.save", "enqueue", e) }
        }
    }
    private fun drain() {
        val c = app ?: return
        val user = owner ?: return
        if (!enabled || foregroundPaused || worker?.isActive == true || worker?.isCompleted == false || tasks.values.none { it.state == State.WAITING }) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                while (enabled && !foregroundPaused) {
                    val task = tasks.values.filter { it.state == State.WAITING }.minByOrNull { it.queuedAt } ?: break
                    val key = task.track.libraryKey
                    activeKey = key
                    try {
                        persistTask(c, task.copy(state = State.RUNNING))
                        val hasAudio = playbackCopy(c, task.track) != null
                        if (!hasAudio) {
                            // Avoid racing the player for the same bytes. Wait while the
                            // current song is buffering/playing; the complete-cache check
                            // below still requires an explicitly downloadable URL.
                            val deadline = android.os.SystemClock.elapsedRealtime() + 600_000L
                            while (!foregroundPaused && android.os.SystemClock.elapsedRealtime() < deadline) {
                                val player = MusicRuntime.player(c)
                                val active = player.track?.takeIf { it.libraryKey == key }
                                if (active == null || (!player.playing && !player.buffering) ||
                                    !MusicResourceCache.canCacheAudio(active)) break
                                val complete = withContext(Dispatchers.IO) {
                                    MusicResourceCache.completeLength(c, active.playableUri) != null
                                }
                                if (complete) break
                                delay(750L)
                            }
                            currentCoroutineContext().ensureActive()
                            val config = user.downloadSettings.copy(path = PATH, writeTags = false,
                                embedPicture = false, embedLyrics = false, embedTranslation = false,
                                embedRomanization = false, embedEnhanced = false)
                            SongDownloads.saveWhileListening(c, task.track, config)
                        }
                        currentCoroutineContext().ensureActive()
                        synchronized(indexLock) { reservation = 0L }
                        val complete = enrich(c, task.track, user)
                        persistTask(c, task.copy(state = State.COMPLETED,
                            note = if (complete) "音频、封面和歌词已保存" else "音频已保存，缺失附属资源将在下次播放时补全"))
                    } catch (cancel: CancellationException) {
                        if (tasks[key]?.state == State.RUNNING) runCatching {
                            persistTask(c, task.copy(state = if (enabled && requeueOnCancel) State.WAITING else State.CANCELLED, note = if (enabled && requeueOnCancel) "等待前台播放完成" else "任务已取消"))
                        }
                        throw cancel
                    } catch (error: Exception) {
                        if (enabled && tasks[key]?.state == State.RUNNING) runCatching {
                            persistTask(c, task.copy(state = State.ERROR, note = error.message.orEmpty().take(160)))
                        }
                        RuntimeLog.error("listen.save", "archive download", error)
                    } finally {
                        activeCall.getAndSet(null)?.cancel()
                        synchronized(indexLock) { reservation = 0L }
                        activeKey = null
                        revision.intValue++
                    }
                }
            } finally {
                worker = null
                requeueOnCancel = false
                if (enabled) drain()
            }
        }
        worker = job
        job.start()
    }
    /** Called only after the audio is validated and published. Failure rolls back the publication. */
    fun remember(context: Context, track: MusicTrack, uri: Uri, bytes: Long) = synchronized(indexLock) {
        if (!enabled) throw CancellationException("边听边存已关闭")
        require(uri.scheme == "content" && bytes > 0)
        pruneTo(context, bytes)
        val old = record(context, track.libraryKey)
        store(context, Entry(track.libraryKey, uri, track.copy(playableUri = ""), bytes,
            old?.created ?: System.currentTimeMillis(), old?.cover, old?.lyric))
        reservation = 0L
    }
    private suspend fun enrich(context: Context, song: MusicTrack, user: UserData): Boolean {
        val entry = withContext(Dispatchers.IO) { synchronized(indexLock) {
            record(context, song.libraryKey)
        } } ?: return false
        val stem = withContext(Dispatchers.IO) {
            context.contentResolver.query(entry.uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null }
        } ?: return false
        suspend fun saveAsset(type: String, ext: String, bytes: ByteArray): Unit = withContext(Dispatchers.IO) {
            if (bytes.isEmpty()) return@withContext
            currentCoroutineContext().ensureActive()
            synchronized(indexLock) { reservation = 0L }
            reserve(context, bytes.size.toLong())
            val tmp = File.createTempFile("nlm-listen-", ".$ext", context.cacheDir)
            try {
                tmp.writeBytes(bytes)
                SongDownloads.publishArchiveAsset(context, tmp, stem, ext) { uri ->
                    synchronized(indexLock) {
                        if (!enabled) throw CancellationException("边听边存已关闭")
                        val current = requireNotNull(record(context, song.libraryKey)?.takeIf { it.uri == entry.uri })
                        val asset = Asset(uri, bytes.size.toLong())
                        val old = if (type == "cover") current.cover else current.lyric
                        store(context, if (type == "cover") current.copy(cover = asset) else current.copy(lyric = asset))
                        if (old != null && old.uri != uri) removeAsset(context, old.uri)
                        reservation = 0L
                    }
                }
            } finally { tmp.delete() }
            Unit
        }
        suspend fun optional(block: suspend () -> Unit) {
            try { block() } catch (c: CancellationException) { throw c }
            catch (e: Exception) { RuntimeLog.error("listen.save", "asset", e) }
        }
        if (entry.cover == null || !withContext(Dispatchers.IO) {
                readable(context, entry.cover.uri) && privateCover(context, entry.cover.uri)
            }) optional {
            // Migrate a previously indexed .jpg on the next archive visit, even offline.
            // Publish new data and commit its index before the old image is deleted.
            val old = entry.cover?.let { withContext(Dispatchers.IO) { decodeCover(context, it.uri) } }
            val bitmap = old ?: ArtworkCache.load(song.cover, song.title, 720)
                ?: ArtworkCache.load(ArtworkCache.coverFor(song), song.title, 720)
                ?: if (user.settings.playerLyrics.publicMetadata)
                    ArtworkCache.load(ArtworkCache.coverForRow(song, true), song.title, 720) else null
            if (bitmap != null) {
                val data = withContext(Dispatchers.IO) {
                    java.io.ByteArrayOutputStream().use { out ->
                        check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out))
                        out.toByteArray()
                    }
                }
                saveAsset("cover", COVER_EXTENSION, data)
            }
        }
        if (entry.lyric == null || !withContext(Dispatchers.IO) { readable(context, entry.lyric.uri) }) optional {
            val lines = LyricRepository.get(context, song)
            val text = DownloadRules.lyrics(lines, user.downloadSettings.copy(embedEnhanced = false,
                embedTranslation = true, embedRomanization = true))
            if (text.isNotBlank()) saveAsset("lyric", "lrc", text.toByteArray(Charsets.UTF_8))
        }
        return withContext(Dispatchers.IO) { synchronized(indexLock) {
            record(context, song.libraryKey)?.let {
                it.cover?.let { a -> readable(context, a.uri) && privateCover(context, a.uri) } == true &&
                    it.lyric?.let { a -> readable(context, a.uri) } == true
            } == true
        } }
    }
    suspend fun all(context: Context): List<MusicTrack> = withContext(Dispatchers.IO) { synchronized(indexLock) {
        records(context).filter { readable(context, it.uri) }.sortedByDescending { it.created }
            .map { it.track.copy(playableUri = it.uri.toString()) }
    } }
    fun entries(context: Context): List<MusicResourceCache.Entry> = synchronized(indexLock) {
        records(context).map { MusicResourceCache.Entry("listenSave", it.key, "${it.track.title} · ${it.track.artist}",
            it.size, detail = "自动保存 · " + listOfNotNull(
                "音频".takeIf { _ -> it.bytes > 0 }, "封面".takeIf { _ -> it.cover != null },
                "歌词".takeIf { _ -> it.lyric != null }).joinToString(" / ")) }
    }
    fun clearEntries(context: Context, ids: Set<String>, allowProtected: Boolean = false) = synchronized(indexLock) {
        val selected = records(context).filter { it.key in ids }
        check(selected.all { it.key != activeKey && (allowProtected || it.uri.toString() != protectedUri) }) { "请停止正在使用的自动保存歌曲后重试" }
        val failures = selected.count { !removeEntry(context, it, allowProtected) }
        if (failures > 0) error("$failures 项未完全删除，索引已保留")
    }
    data class CleanupResult(val removed: Int, val skipped: Int, val failed: Int, val bytes: Long)

    /** Calendar months, archive creation time; never touch manual downloads or active audio. */
    suspend fun clearOlderThan(context: Context, months: Int): CleanupResult {
        require(months in setOf(1, 3, 6, 12))
        val cutoff = java.time.ZonedDateTime.now().minusMonths(months.toLong()).toInstant().toEpochMilli()
        val result = withContext(Dispatchers.IO) { synchronized(indexLock) {
            var removed = 0
            var skipped = 0
            var failed = 0
            var bytes = 0L
            for (entry in records(context).filter { it.created > 0L && it.created < cutoff }) {
                if (entry.key == activeKey || entry.uri.toString() == protectedUri) { skipped++; continue }
                if (runCatching { removeEntry(context, entry) }.getOrDefault(false)) {
                    removed++
                    bytes += entry.size
                } else failed++
            }
            CleanupResult(removed, skipped, failed, bytes)
        } }
        withContext(Dispatchers.Main.immediate) { revision.intValue++ }
        return result
    }

    fun archiveBytes(context: Context): Long = synchronized(indexLock) { records(context).sumOf { it.size } }
    fun assetUri(context: Context, song: MusicTrack, type: String): Uri? = synchronized(indexLock) {
        record(context, song.libraryKey)?.takeIf { it.uri.toString() == song.playableUri }
            ?.let { if (type == "cover") it.cover?.uri else it.lyric?.uri }
    }
}
