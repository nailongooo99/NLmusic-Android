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

/**
 * Native Android port of Pride-lee/lx-music-mobile:
 * downloadInfo.ts -> downloader.ts -> utils/download.ts -> localMediaMetadata.ts.
 * No playback cache, cross-platform/quality fallback, account bypass or decryption.
 * The configured source must lawfully provide the requested downloadable audio.
 */
internal enum class DownloadStatus { WAITING, RUNNING, WRITING, COMPLETED, ERROR, CANCELLED }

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
    private val jobs = mutableMapOf<String, Job>()
    private val states = mutableStateMapOf<String, SongDownloadTask>()
    val tasks: Map<String, SongDownloadTask> get() = states
    fun key(song: MusicTrack) = "${song.platform.key}:${song.id}"
    fun task(song: MusicTrack) = states[key(song)]

    fun start(context: Context, song: MusicTrack, settings: DownloadPreferences) {
        val app = context.applicationContext
        if (song.playableUri.startsWith("content://") || song.playableUri.startsWith("file://")) return
        val id = key(song)
        if (id in jobs) return
        val captured = settings.copy()
        states[id] = SongDownloadTask(song.title, captured.quality)
        val published = AtomicReference<Pair<String, List<String>>?>(null)
        fun finish(saved: Pair<String, List<String>>) {
            val result = "已保存：${saved.first}" + saved.second.takeIf { it.isNotEmpty() }
                ?.joinToString(prefix = "\n", separator = "；").orEmpty()
            states[id]?.let { states[id] = it.copy(status = DownloadStatus.COMPLETED, message = result, speed = 0) }
            Toast.makeText(app, result, Toast.LENGTH_LONG).show()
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
                throw cancel
            } catch (error: Exception) {
                val message = (error.localizedMessage ?: "下载失败").take(200)
                states[id]?.let { states[id] = it.copy(status = DownloadStatus.ERROR, message = message, speed = 0) }
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            } finally {
                jobs.remove(id)
            }
        }
        jobs[id] = job
        job.start()
        Toast.makeText(app, "已加入下载任务：${song.title}", Toast.LENGTH_SHORT).show()
    }

    fun cancel(id: String) { jobs[id]?.cancel() }
    fun dismiss(id: String) { if (states[id]?.active != true) states.remove(id) }

    private suspend fun update(id: String, block: (SongDownloadTask) -> SongDownloadTask) =
        withContext(Dispatchers.Main.immediate) { states[id]?.let { states[id] = block(it) } }

    private data class Selection(val url: String, val size: Long?, val ext: String)

    private suspend fun resolve(context: Context, song: MusicTrack, quality: DownloadQuality): Selection {
        val user = MusicRuntime.user(context)
        val remote = MusicRuntime.remote(context)
        if (user.customScriptUrls.isEmpty() && remote.sourceUrls.isEmpty()) {
            withTimeoutOrNull(20_000L) { remote.refresh() }
        }
        val resolved = withTimeoutOrNull(45_000L) {
            MusicRuntime.sources(context).resolve(song.copy(playableUri = ""), quality.id, downloadOnly = true)
        } ?: throw IOException("音源未返回所选音质的下载地址；请检查音源与网络")
        check(resolved.sameSong(song)) { "下载音源返回了不同歌曲" }
        val url = resolved.playableUri
        require(SafeNet.validAudio(url)) { "无效的音频地址" }
        // As in Pride-lee, HEAD is optional. Never download an audio body just to measure size.
        return withContext(Dispatchers.IO) {
            var size: Long? = null
            var type = ""
            try {
                val head = connect(url, song.platform, "HEAD", 5_000)
                try {
                    if (head.responseCode in 200..299) {
                        size = DownloadRules.contentLength(head.getHeaderField("Content-Range"), head.getHeaderField("Content-Length"))
                        type = head.contentType.orEmpty()
                    }
                } finally { head.disconnect() }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: IOException) { /* some CDNs refuse HEAD */ }
            if (DownloadRules.badType(type)) throw IOException("音源返回了非音频响应")
            Selection(url, size, DownloadRules.extension(url, quality.id, type))
        }
    }

    // Provider-specific headers are the same as Pride-lee downloadInfo.ts; public
    // host validation and bounded redirects reuse Nailong's existing SafeNet guard.
    private fun connect(url: String, platform: Platform, method: String, timeout: Int): HttpURLConnection {
        val referer = when (platform) {
            Platform.NETEASE -> "https://music.163.com/"
            Platform.KUGOU -> "https://www.kugou.com/"
            Platform.KUWO -> "https://www.kuwo.cn/"
            Platform.QQ -> "https://y.qq.com/portal/player.html"
            Platform.MIGU -> "https://music.migu.cn/v3"
        }
        var target = url
        repeat(5) {
            SafeNet.requirePublicHost(target)
            val connection = (URL(target).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = timeout
                readTimeout = timeout
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; Pixel 3) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/79.0.3945.79 Mobile Safari/537.36")
                setRequestProperty("Referer", referer)
                setRequestProperty("Accept-Encoding", "identity")
            }
            val code = try { connection.responseCode }
            catch (e: Exception) { connection.disconnect(); throw e }
            if (code !in setOf(301, 302, 303, 307, 308)) return connection
            try {
                val location = connection.getHeaderField("Location") ?: throw IOException("下载重定向缺少地址")
                val next = URL(URL(target), location).toString()
                if (target.startsWith("https://") && !next.startsWith("https://"))
                    throw IOException("拒绝 HTTPS 降级跳转")
                target = next
            } finally { connection.disconnect() }
        }
        throw IOException("下载重定向次数过多")
    }

    private suspend fun runTask(context: Context, song: MusicTrack, settings: DownloadPreferences,
                                id: String, published: AtomicReference<Pair<String, List<String>>?>): Pair<String, List<String>> {
        val selected = resolve(context, song, settings.quality)
        return withContext(Dispatchers.IO) {
            val cacheDir = File(context.noBackupFilesDir, "song-download-staging")
            check(cacheDir.isDirectory || cacheDir.mkdirs()) { "无法创建下载临时目录" }
            // Crash leftovers are private and never published. Clean stale stages only.
            cacheDir.listFiles()?.filter { it.isFile && it.name.startsWith("nlm-") &&
                System.currentTimeMillis() - it.lastModified() > 24 * 60 * 60 * 1000L }?.forEach { it.delete() }
            var raw: File? = null
            var tagged: File? = null
            try {
                val connection = connect(selected.url, song.platform, "GET", 30_000)
                var ext = selected.ext
                var downloaded = 0L
                try {
                    if (connection.responseCode != 200) throw IOException("音频下载 HTTP ${connection.responseCode}")
                    val type = connection.contentType.orEmpty()
                    if (DownloadRules.badType(type)) throw IOException("音源返回了非音频文件")
                    val length = DownloadRules.contentLength(null, connection.getHeaderField("Content-Length"))
                        ?: selected.size
                    if (length != null && length > cacheDir.usableSpace) throw IOException("本机存储空间不足")
                    connection.inputStream.buffered().use { input ->
                        val prefix = ByteArray(64)
                        var prefixSize = 0
                        while (prefixSize < prefix.size) {
                            val n = input.read(prefix, prefixSize, prefix.size - prefixSize)
                            if (n <= 0) break
                            prefixSize += n
                        }
                        val first = prefix.copyOf(prefixSize)
                        val actual = DownloadRules.detectedExtension(first) ?: throw IOException("响应不是受支持的完整音频文件")
                        val declared = DownloadRules.extension(selected.url, settings.quality.id, type)
                        // ID3 may appear before AAC/FLAC; use the declared format only for
                        // an ID3-prefixed stream with a credible declared audio container.
                        ext = if (actual == "mp3" && first.size >= 3 && first.copyOfRange(0, 3).contentEquals("ID3".toByteArray()) &&
                            declared in setOf("flac", "aac")) declared else actual
                        if (settings.quality in setOf(DownloadQuality.LOSSLESS, DownloadQuality.HIRES) && ext != "flac")
                            throw IOException("音源没有返回所选 FLAC 音质；未自动降低音质")
                        if (settings.quality in setOf(DownloadQuality.ATMOS, DownloadQuality.ATMOS_PLUS, DownloadQuality.MASTER) &&
                            ext == "mp3") throw IOException("音源未返回所选高阶音质；未自动降低音质")
                        raw = File.createTempFile("nlm-raw-", ".$ext", cacheDir)
                        update(id) { it.copy(status = DownloadStatus.RUNNING, total = length, message = "下载中") }
                        requireNotNull(raw).outputStream().buffered().use { output ->
                            output.write(first)
                            downloaded = first.size.toLong()
                            val buffer = ByteArray(64 * 1024)
                            var last = SystemClock.elapsedRealtime()
                            var lastBytes = downloaded
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                if (n == 0) continue
                                output.write(buffer, 0, n)
                                downloaded += n
                                val now = SystemClock.elapsedRealtime()
                                if (now - last >= 500L) {
                                    val speed = (downloaded - lastBytes) * 1000 / (now - last).coerceAtLeast(1)
                                    update(id) { it.copy(written = downloaded, speed = speed) }
                                    last = now; lastBytes = downloaded
                                }
                            }
                        }
                    }
                    val expected = connection.getHeaderField("Content-Length")?.toLongOrNull()
                    if (downloaded <= 0 || expected != null && expected >= 0 && downloaded != expected)
                        throw IOException("音频文件下载不完整")
                } finally { connection.disconnect() }
                currentCoroutineContext().ensureActive()
                val original = requireNotNull(raw)
                verifyAudio(original, song, settings.quality)
                update(id) { it.copy(status = DownloadStatus.WRITING, written = downloaded,
                    total = downloaded, speed = 0, message = "写入歌曲信息") }
                val warnings = mutableListOf<String>()
                // Write a staging copy: if the tag library fails, keep the original audio.
                if (settings.writeTags || settings.embedPicture || settings.embedLyrics) {
                    val cover = if (settings.embedPicture) optional(warnings, "封面读取失败") {
                        val known = song.cover.takeIf { it.startsWith("https://") }
                        val image = known?.let { ArtworkCache.load(it) }
                            ?: ArtworkCache.coverFor(song).takeIf { it.startsWith("https://") }?.let { ArtworkCache.load(it) }
                        image
                    } else null
                    val lyrics = if (settings.embedLyrics) optional(warnings, "歌词读取失败") {
                        DownloadRules.lyrics(LyricRepository.get(context, song), settings)
                    }.orEmpty() else ""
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
                val baseName = DownloadRules.fileBase(settings.template, song.title, song.artist, song.albumName,
                    song.platform.key, song.id, settings.quality.id)
                val file = tagged ?: original
                val savedName = publish(context, file, baseName, ext, settings.path)
                (savedName to warnings.toList()).also { published.set(it) }
            } finally {
                tagged?.delete()
                raw?.delete()
            }
        }
    }

    private suspend fun <T> optional(warnings: MutableList<String>, message: String, block: suspend () -> T): T? =
        try { block() } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { warnings += message; null }

    /**
     * Guard against previews or mislabeled/lower-tier audio when Android can read metadata.
     * Bit depth/Atmos/master cannot be universally authenticated from a URL, and are not fabricated.
     */
    private fun verifyAudio(file: File, song: MusicTrack, quality: DownloadQuality) {
        val retriever = android.media.MediaMetadataRetriever()
        try {
            val metadata = try {
                retriever.setDataSource(file.absolutePath)
                val duration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                val bitrate = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                duration to bitrate
            } catch (_: Exception) { null } // Android may not decode APE or other valid formats.
            val duration = metadata?.first
            if (duration != null && song.duration >= 30_000 && duration < song.duration * 0.80)
                throw IOException("音源返回的音频明显短于完整歌曲，未保存试听片段")
            val bitrate = metadata?.second
            if (quality == DownloadQuality.HIGH && file.extension == "mp3" && bitrate != null && bitrate < 256_000)
                throw IOException("音源返回的码率低于所选高品音质")
        } finally { runCatching { retriever.release() } }
    }

    private val publishLock = kotlinx.coroutines.sync.Mutex()

    /** Scoped storage: MediaStore creates an owned pending row, then atomically publishes it. */
    private suspend fun publish(context: Context, file: File, base: String, ext: String, path: String): String {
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
            while (name.lowercase(Locale.ROOT) in taken) {
                index++
                name = "$base ($index).$ext"
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, DownloadRules.mime(ext))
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
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null, null) > 0) { "无法发布下载文件" }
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
