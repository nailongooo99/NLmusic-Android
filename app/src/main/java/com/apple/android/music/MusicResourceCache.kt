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
    private const val AUDIO_BUDGET = MAX_BYTES - ARTWORK_BUDGET - LYRICS_BUDGET - UI_BUDGET
    val categories = listOf("audio", "artworks", "lyrics", "ui")
    private var audio: SimpleCache? = null
    private val metadataLock = Any()
    private val metadataSizes = mutableMapOf<String, Long>()
    private val metadataBudgets = mapOf("artworks" to ARTWORK_BUDGET, "lyrics" to LYRICS_BUDGET, "ui" to UI_BUDGET)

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

    private fun file(context: Context, category: String, key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        val name = buildString(hash.size * 2) {
            for (byte in hash) {
                val value = byte.toInt() and 0xff
                append(hex[value ushr 4])
                append(hex[value and 0x0f])
            }
        }
        return File(folder(context, category), name)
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

    fun write(context: Context, category: String, key: String, value: ByteArray) {
        val budget = metadataBudgets[category] ?: return
        val limit = if (category == "artworks") 1_500_000 else 2_000_000
        if (value.size !in 1..limit) return
        synchronized(metadataLock) {
            val entry = file(context, category, key)
            val directory = entry.parentFile ?: return
            val previousSize = entry.length()
            val used = metadataSizes.getOrPut(category) { byteSize(directory) }
            val temp = File(directory, "${entry.name}.tmp")
            try {
                temp.outputStream().use { it.write(value) }
                if (!temp.renameTo(entry)) {
                    temp.copyTo(entry, overwrite = true)
                    temp.delete()
                }
                val estimated = (used - previousSize).coerceAtLeast(0L) + value.size
                metadataSizes[category] = if (estimated > budget) trim(directory, budget) else estimated
            } catch (_: Exception) {
                metadataSizes.remove(category)
                temp.delete()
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
        val others = byteSize(folder(context, "artworks")) + byteSize(folder(context, "lyrics")) +
            byteSize(folder(context, "ui"))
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
        }
        if ("artworks" in selected) ArtworkCache.clearMemory()
        if ("lyrics" in selected) LyricRepository.clearMemory()
    }

    fun categorySizes(context: Context): Map<String, Long> = mapOf(
        "audio" to runCatching { audioCache(context).cacheSpace }.getOrDefault(0L),
        "artworks" to byteSize(folder(context, "artworks")),
        "lyrics" to byteSize(folder(context, "lyrics")),
        "ui" to byteSize(folder(context, "ui")),
    )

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
        val upstream = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(5000).setReadTimeoutMs(8000)
            .setAllowCrossProtocolRedirects(false)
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
                InteractionNetworkGate.awaitIdle()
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
        return StorageSnapshot(total, deviceUsed, app.coerceAtMost(total), resources,
            categorySizes(context))
    }
}
