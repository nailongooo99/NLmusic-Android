package com.apple.android.music

import android.app.usage.StorageStatsManager
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.cache.ContentMetadata
import org.json.JSONObject
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest

/**
 * Keep a bounded 20-GiB *combined* resource budget. The Media3 audio cache
 * automatically retains played/partially buffered audio as well as safe background prefetch.
 * Android may evict cacheDir at any time; no cache entry is a required source of truth.
 */
@OptIn(UnstableApi::class)
internal object MusicResourceCache {
    const val MAX_BYTES: Long = 20L * 1024 * 1024 * 1024
    private const val ARTWORK_BUDGET = 240L * 1024 * 1024
    private const val LYRICS_BUDGET = 16L * 1024 * 1024
    private const val UI_BUDGET = 16L * 1024 * 1024
    private const val CATALOG_BUDGET = 128L * 1024 * 1024
    private const val INDEX_BUDGET = 16L * 1024 * 1024
    private const val AUDIO_BUDGET = MAX_BYTES - ARTWORK_BUDGET - LYRICS_BUDGET - UI_BUDGET - CATALOG_BUDGET - INDEX_BUDGET
    val categories = listOf("audio", "artworks", "lyrics", "catalog", "ui")
    private var audio: SimpleCache? = null
    private val metadataLock = Any()
    private val metadataSizes = mutableMapOf<String, Long>()
    private val indexSizes = mutableMapOf<String, Long>()
    private val metadataBudgets = mapOf("artworks" to ARTWORK_BUDGET, "lyrics" to LYRICS_BUDGET, "catalog" to CATALOG_BUDGET, "ui" to UI_BUDGET)

    @Synchronized fun audioCache(context: Context): SimpleCache {
        audio?.let { return it }
        val folder = File(context.applicationContext.cacheDir, "nailong_resources/audio").apply { mkdirs() }
        return SimpleCache(folder, LeastRecentlyUsedCacheEvictor(AUDIO_BUDGET),
            StandaloneDatabaseProvider(context.applicationContext)).also { audio = it }
    }

    /** LX retry must not re-open a poisoned partial stream from disk cache. */
    fun invalidateAudioUrl(context: Context, url: String) {
        if (!SafeNet.validAudio(url)) return
        runCatching { audioCache(context).removeResource(url) }
    }

    private fun folder(context: Context, category: String) =
        File(context.applicationContext.cacheDir, "nailong_resources/$category").apply { mkdirs() }

    private fun digest(key: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        val name = buildString(hash.size * 2) {
            for (byte in hash) {
                val value = byte.toInt() and 0xff
                append(hex[value ushr 4])
                append(hex[value and 0x0f])
            }
        }
        return name
    }

    private fun file(context: Context, category: String, key: String) = File(folder(context, category), digest(key))

    fun hasArtwork(context: Context, url: String): Boolean = synchronized(metadataLock) {
        val entry = file(context, "artworks", url)
        entry.isFile && entry.length() in 1L..1_500_000L
    }

    fun read(context: Context, category: String, key: String): ByteArray? = synchronized(metadataLock) {
        if (category !in metadataBudgets) return@synchronized null
        val entry = file(context, category, key)
        val limit = if (category == "artworks") 1_500_000L else 2_000_000L
        if (!entry.isFile || entry.length() !in 1L..limit) return@synchronized null
        runCatching {
            entry.readBytes().also {
                val now = System.currentTimeMillis()
                if (now - entry.lastModified() >= 60_000L) entry.setLastModified(now)
            }
        }.getOrNull()
    }

    fun write(context: Context, category: String, key: String, value: ByteArray, label: String = ""): Boolean {
        val budget = metadataBudgets[category] ?: return false
        val limit = if (category == "artworks") 1_500_000 else 2_000_000
        if (value.size !in 1..limit) return false
        return synchronized(metadataLock) {
            val entry = file(context, category, key)
            val directory = entry.parentFile ?: return false
            val previousSize = entry.length()
            val used = metadataSizes.getOrPut(category) { byteSize(directory) }
            val temp = File(directory, "${entry.name}.tmp")
            try {
                temp.outputStream().use { it.write(value) }
                if (!temp.renameTo(entry)) {
                    temp.delete()
                    return@synchronized false
                }
                val estimated = (used - previousSize).coerceAtLeast(0L) + value.size
                metadataSizes[category] = if (estimated > budget) trim(directory, budget) else estimated
                if (label.isNotBlank() && entry.isFile)
                    saveIndex(context, category, key, JSONObject().put("label", label.take(300)).put("key", key))
                true
            } catch (_: Exception) {
                metadataSizes.remove(category)
                temp.delete()
                false
            }
        }
    }

    private fun trim(directory: File, max: Long): Long {
        val files = directory.listFiles()?.filter { it.isFile } ?: return 0L
        var bytes = files.sumOf { it.length() }
        if (bytes <= max) return bytes
        // Reconcile the estimate with Android's own cache evictions only when needed.
        for (entry in files.sortedBy { it.lastModified() }) {
            val length = entry.length()
            if (entry.delete()) bytes -= length
            if (bytes <= max) break
        }
        return bytes
    }

    private fun byteSize(dir: File): Long = if (!dir.exists()) 0L else if (dir.isFile) dir.length()
        else dir.listFiles()?.sumOf { byteSize(it) } ?: 0L

    fun size(context: Context): Long {
        val others = metadataBudgets.keys.sumOf { byteSize(folder(context, it)) } + byteSize(folder(context, "index"))
        return others + runCatching { audioCache(context).cacheSpace }.getOrDefault(0L)
    }

    /** Explicit app-private resource-cache categories only. No SharedPreferences, filesDir,
     * imported content:// audio, database, backup or verified preferred provider is touched. */
    fun clear(context: Context, selected: Set<String>) {
        require(selected.all { it in categories }) { "未知缓存类别" }
        if ("audio" in selected) {
            val cache = audioCache(context)
            cache.keys.toList().forEach { key -> cache.removeResource(key) }
        }
        synchronized(metadataLock) {
            selected.filter { it != "audio" }.forEach { category ->
                folder(context, category).listFiles()?.forEach { if (it.isFile) it.delete() }
                metadataSizes.remove(category)
            }
            selected.forEach { category -> indexDirectory(context, category).listFiles()?.forEach { it.delete() } }
            if ("audio" in selected) indexDirectory(context, "lookup").listFiles()?.forEach { it.delete() }
            indexSizes.clear()
        }
        if ("artworks" in selected) ArtworkCache.clearMemory()
        if ("lyrics" in selected) LyricRepository.clearMemory()
    }

    fun categorySizes(context: Context): Map<String, Long> = mapOf(
        "audio" to runCatching { audioCache(context).cacheSpace }.getOrDefault(0L),
        "artworks" to byteSize(folder(context, "artworks")),
        "lyrics" to byteSize(folder(context, "lyrics")),
        "catalog" to byteSize(folder(context, "catalog")),
        "ui" to byteSize(folder(context, "ui")),
    )

    // CurrentMusicX AudioCache uses one process owner + track metadata index; keep
    // existing URL keys rather than mixing bytes from different CDN encodings.
    data class Entry(val category: String, val id: String, val label: String, val bytes: Long,
                     val resourceIds: Set<String> = setOf(id), val detail: String = "")

    private fun indexDirectory(context: Context, category: String) =
        File(folder(context, "index"), category).apply { mkdirs() }

    private fun indexFile(context: Context, category: String, hash: String) =
        File(indexDirectory(context, category), hash)

    private fun readIndex(context: Context, category: String, hash: String): JSONObject? =
        runCatching {
            val entry = indexFile(context, category, hash)
            if (!entry.isFile || entry.length() !in 1L..64_000L) null
            else JSONObject(entry.readText())
        }.getOrNull()

    private fun saveIndex(context: Context, category: String, key: String, data: JSONObject) {
        val dir = indexDirectory(context, category)
        val target = File(dir, digest(key))
        val temp = File(dir, "${target.name}.tmp")
        val bytes = data.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size !in 1..64_000) return
        try {
            if (target.isFile && target.length() == bytes.size.toLong() &&
                target.readBytes().contentEquals(bytes)) {
                target.setLastModified(System.currentTimeMillis())
                return
            }
            val previous = target.length()
            val used = indexSizes.getOrPut(category) { byteSize(dir) }
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) { temp.delete(); return }
            val estimated = (used - previous).coerceAtLeast(0L) + bytes.size
            indexSizes[category] = if (estimated > INDEX_BUDGET / 7)
                trim(dir, INDEX_BUDGET / 7) else estimated
        } catch (_: Exception) { temp.delete(); indexSizes.remove(category) }
    }

    fun label(context: Context, category: String, key: String, label: String) {
        if (category !in metadataBudgets || label.isBlank()) return
        synchronized(metadataLock) {
            if (file(context, category, key).isFile)
                saveIndex(context, category, key, JSONObject().put("label", label.take(300)).put("key", key))
        }
    }

    private fun accountScope(track: MusicTrack): String {
        val provider = when (track.platform) {
            Platform.NETEASE -> MusicAccountProvider.NETEASE
            Platform.QQ -> MusicAccountProvider.QQ
            Platform.KUGOU -> MusicAccountProvider.KUGOU
            Platform.QISHUI -> MusicAccountProvider.QISHUI
            else -> null
        }
        return provider?.let { MusicAccountVault.verifiedSession(it) }?.let { digest(it) } ?: "public"
    }

    private fun lookupKey(track: MusicTrack, quality: String, source: String) =
        "v2:${track.platform.key}:${track.id}:$quality:$source:${accountScope(track)}"

    fun canCacheAudio(track: MusicTrack): Boolean = SafeNet.validAudio(track.playableUri) &&
        !track.playableUri.substringBefore('?').endsWith(".m3u8", true) &&
        track.platform != Platform.BILIBILI && accountScope(track) == "public" && !PlaybackSources.isPreview(track) &&
        !runCatching { JSONObject(track.extra).optBoolean("nlmusicAccountBound") }.getOrDefault(false)

    fun registerAudio(context: Context, track: MusicTrack, quality: String, source: String,
                      reusable: Boolean = true) {
        val url = track.playableUri
        if (!canCacheAudio(track)) return
        synchronized(metadataLock) {
            val label = "${track.title} · ${track.artist} · ${track.platform.title}"
            val descriptor = JSONObject().put("key", url).put("label", label.take(300))
                .put("trackKey", track.libraryKey)
            saveIndex(context, "audio", url, descriptor)
            if (reusable && track.platform != Platform.QISHUI)
                saveIndex(context, "lookup", lookupKey(track, quality, source),
                    JSONObject().put("track", track.toJson()).put("url", url).put("quality", quality)
                        .put("scope", accountScope(track)).put("source", source))
        }
    }

    /** Reuse an old CDN URL ONLY when the entire resource is already cached. A
     * partial/expired stream still goes through the original LX resolver. */
    fun cachedTrack(context: Context, track: MusicTrack, quality: String, source: String): MusicTrack? {
        val stored = synchronized(metadataLock) {
            readIndex(context, "lookup", digest(lookupKey(track, quality, source)))
        } ?: return null
        return runCatching {
            val cached = MusicTrack.fromJson(stored.getJSONObject("track"))
            val url = cached.playableUri
            if (stored.optString("scope") != accountScope(track) || !canCacheAudio(cached) ||
                cached.platform != track.platform || cached.id != track.id ||
                !SafeNet.validAudio(url) || url.substringBefore('?').endsWith(".m3u8", true)) return@runCatching null
            val cache = audioCache(context)
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(url))
            if (length > 0 && cache.isCached(url, 0, length)) {
                val meta = JSONObject(cached.extra).put("nlmusicCachedOnly", true)
                cached.copy(extra = meta.toString())
            } else null
        }.getOrNull()
    }

    /** Exact, account-scoped lookup; old v2 records already use these hashed keys. */
    internal fun completeCopies(context: Context, track: MusicTrack): List<Pair<String, MusicTrack>> {
        if (track.platform == Platform.QISHUI) return emptyList()
        val source = MusicRuntime.user(context).settings.musicSource
        return (AudioQualityPolicy.labels.keys + listOf("hires", "unknown")).mapNotNull { quality ->
            cachedTrack(context, track, quality, source)?.let { quality to it }
        }.distinctBy { it.second.playableUri }
    }

    // Never open upstream when copying a complete, legally downloadable cache resource.
    internal fun completeLength(context: Context, url: String): Long? {
        if (!SafeNet.validAudio(url) || url.substringBefore('?').endsWith(".m3u8", true)) return null
        val cache = audioCache(context)
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(url))
        return length.takeIf { it > 0 && cache.isCached(url, 0, it) }
    }

    internal suspend fun copyCompleteAudio(context: Context, url: String, destination: File): Boolean =
        withContext(Dispatchers.IO) {
            val length = completeLength(context, url) ?: return@withContext false
            val data = CacheDataSource.Factory().setCache(audioCache(context)).createDataSource()
            try {
                data.open(DataSpec.Builder().setUri(android.net.Uri.parse(url)).setLength(length).build())
                destination.outputStream().buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
                    while (written < length) {
                        currentCoroutineContext().ensureActive()
                        val count = data.read(buffer, 0, minOf(buffer.size.toLong(), length - written).toInt())
                        if (count <= 0) return@withContext false
                        out.write(buffer, 0, count)
                        written += count
                    }
                }
                destination.length() == length
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { false }
            finally { runCatching { data.close() } }
        }

    internal fun allCompleteTracks(context: Context): List<MusicTrack> {
        val index = synchronized(metadataLock) {
            indexDirectory(context, "lookup").listFiles().orEmpty().mapNotNull { readIndex(context, "lookup", it.name) }
        }
        val cache = audioCache(context)
        return index.mapNotNull { stored -> runCatching {
            val track = MusicTrack.fromJson(stored.getJSONObject("track"))
            val url = track.playableUri
            if (stored.optString("scope") != accountScope(track) || !canCacheAudio(track) ||
                stored.optString("source") != MusicRuntime.user(context).settings.musicSource ||
                track.platform == Platform.QISHUI || !SafeNet.validAudio(url) || url.substringBefore('?').endsWith(".m3u8", true)) return@runCatching null
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(url))
            if (length <= 0 || !cache.isCached(url, 0, length)) return@runCatching null
            val meta = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject()).put("nlmusicCachedOnly", true)
            track.copy(extra=meta.toString())
        }.getOrNull() }.distinctBy { it.libraryKey }
    }

    fun entries(context: Context): List<Entry> {
        val cache = audioCache(context)
        // Recover old entries when a validated lookup descriptor still exists.
        // Completely unidentifiable historical bytes remain labeled as such.
        val rawKeys = cache.keys.toSet()
        val audioEntries = synchronized(metadataLock) {
            val reverse = mutableMapOf<String, MusicTrack>()
            indexDirectory(context, "lookup").listFiles().orEmpty().forEach { entry ->
                val stored = readIndex(context, "lookup", entry.name) ?: return@forEach
                val url = stored.optString("url")
                if (url in rawKeys) runCatching {
                    MusicTrack.fromJson(stored.getJSONObject("track")).takeIf { it.id.isNotBlank() }
                }.getOrNull()?.let { reverse[url] = it }
            }
            data class Segment(val group: String, val url: String, val label: String, val bytes: Long, val complete: Boolean)
            rawKeys.mapNotNull { url ->
                val bytes = cache.getCachedSpans(url).sumOf { it.length }
                if (bytes <= 0) return@mapNotNull null
                val descriptor = readIndex(context, "audio", digest(url))
                val track = reverse[url]
                val label = descriptor?.optString("label")?.takeIf { it.isNotBlank() }
                    ?: track?.let { "${it.title} · ${it.artist} · ${it.platform.title}" }
                val trackKey = descriptor?.optString("trackKey")?.takeIf { it.isNotBlank() } ?: track?.libraryKey
                val group = trackKey?.let { "song:$it" } ?: label?.let { "label:${digest(it)}" } ?: "legacy"
                val length = ContentMetadata.getContentLength(cache.getContentMetadata(url))
                Segment(group, url, label ?: "历史未识别音频缓存", bytes,
                    length > 0 && cache.isCached(url, 0, length))
            }.groupBy { it.group }.map { (group, segments) ->
                val complete = segments.count { it.complete }
                Entry("audio", group, segments.first().label, segments.sumOf { it.bytes },
                    segments.map { it.url }.toSet(),
                    "${segments.size} 个缓存资源 · $complete 个完整 · ${segments.size - complete} 个片段")
            }
        }
        val metadata = synchronized(metadataLock) {
            metadataBudgets.keys.flatMap { category ->
                folder(context, category).listFiles().orEmpty().filter {
                    it.isFile && it.name.matches(Regex("[0-9a-f]{64}"))
                }.map { entry ->
                    val label = readIndex(context, category, entry.name)?.optString("label")
                    Entry(category, entry.name, label?.takeIf { it.isNotBlank() }
                        ?: "旧缓存 · ${entry.name.take(10)}", entry.length())
                }
            }
        }
        return (audioEntries + metadata).sortedWith(compareBy<Entry> { categories.indexOf(it.category) }.thenBy { it.label })
    }

    /** Only exact IDs chosen from the snapshot are deleted. Never use a path from the UI. */
    fun clearEntries(context: Context, selected: Set<Entry>) {
        val cache = audioCache(context)
        val removedUrls = selected.filter { it.category == "audio" }.flatMap { it.resourceIds }.toSet()
        removedUrls.forEach { url ->
            if (url in cache.keys) cache.removeResource(url)
            synchronized(metadataLock) { indexFile(context, "audio", digest(url)).delete() }
        }
        synchronized(metadataLock) {
            if (removedUrls.isNotEmpty()) {
                indexDirectory(context, "lookup").listFiles().orEmpty().forEach { entry ->
                    if (readIndex(context, "lookup", entry.name)?.optString("url") in removedUrls) entry.delete()
                }
            }
            indexSizes.clear()
            selected.filter { it.category in metadataBudgets }.forEach { item ->
                require(item.id.matches(Regex("[0-9a-f]{64}")))
                val entry = File(folder(context, item.category), item.id)
                if (entry.exists() && !entry.delete()) error("无法清除选中的缓存")
                indexFile(context, item.category, item.id).delete()
                metadataSizes.remove(item.category)
            }
        }
        // Memory is a derivative cache; disk entries not selected remain untouched.
        if (selected.any { it.category == "artworks" }) ArtworkCache.clearMemory()
        if (selected.any { it.category == "lyrics" }) LyricRepository.clearMemory()
    }

    /** Explicit playlist refresh invalidates its pages together, preventing mixed revisions. */
    fun invalidateCatalog(context: Context, prefix: String, keepPage: Int? = null) = synchronized(metadataLock) {
        for (page in 1..100) {
            if (page == keepPage) continue
            val key = "$prefix$page"
            file(context, "catalog", key).delete()
            indexFile(context, "catalog", digest(key)).delete()
        }
        metadataSizes.remove("catalog")
        indexSizes.remove("catalog")
    }

    /** Background Wi-Fi prefetch uses the EXACT same Media3 SimpleCache as playback.
     * Bound data length, single request, and respect cancellation/storage/network limitations.
     * Streaming playlists (m3u8) and user content:// files must not be prefetched. */
    suspend fun prefetch(context: Context, httpsUrl: String,
                         allowMetered: Boolean = false) = withContext(Dispatchers.IO) {
        if (!SafeNet.validHttps(httpsUrl) || httpsUrl.length > 2048 ||
            httpsUrl.substringBefore('?').endsWith(".m3u8", true)) return@withContext
        InteractionNetworkGate.awaitIdle()
        if (!NextTrackPolicy.canPreload(context, allowMetered)) return@withContext
        val fs = StatFs(context.cacheDir.absolutePath)
        if (fs.availableBytes < 256L * 1024 * 1024) return@withContext
        val upstream = SourceTransport.mediaFactory(5000, 8000)
        val source = CacheDataSource.Factory().setCache(audioCache(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .createDataSource()
        try {
            val data = DataSpec.Builder().setUri(httpsUrl).setLength(12L * 1024 * 1024).build()
            source.open(data)
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (total < 12L * 1024 * 1024) {
                currentCoroutineContext().ensureActive()
                // Exit promptly during interaction instead of parking with a live cache socket.
                if (InteractionNetworkGate.isBusy()) break
                // The transport can change from Wi-Fi to mobile data in mid-request.
                // Never keep consuming a metered plan without the user's opt-in.
                if (!NextTrackPolicy.canPreload(context, allowMetered)) break
                val length = source.read(buffer, 0, minOf(buffer.size.toLong(),
                    12L * 1024 * 1024 - total).toInt())
                if (length < 0) break
                total += length
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { /* Many CDN servers do not support a bounded range; playback still works. */ }
        finally { runCatching { source.close() } }
    }

    data class StorageSnapshot(val deviceTotal: Long, val deviceUsed: Long,
                               val appUsed: Long, val resources: Long,
                               val resourceCategories: Map<String, Long>)

    fun storage(context: Context): StorageSnapshot {
        val fs = StatFs(Environment.getDataDirectory().absolutePath)
        val total = fs.totalBytes
        val deviceUsed = (total - fs.availableBytes).coerceAtLeast(0L)
        val resources = size(context)
        val app = runCatching {
            val service = context.getSystemService(StorageStatsManager::class.java)
            val stats = service.queryStatsForPackage(StorageManager.UUID_DEFAULT, context.packageName,
                Process.myUserHandle())
            stats.appBytes + stats.dataBytes + stats.cacheBytes
        }.getOrElse {
            // Some OEMs deny StorageStatsManager even to the same package.
            byteSize(context.applicationInfo.dataDir?.let(::File) ?: context.filesDir.parentFile!!)
        }.coerceAtLeast(resources)
        // App storage stats may omit owned shared Downloads rows.
        val archive = ListenSave.archiveBytes(context)
        return StorageSnapshot(total, deviceUsed, (app + archive).coerceAtMost(deviceUsed), resources,
            categorySizes(context))
    }
}
