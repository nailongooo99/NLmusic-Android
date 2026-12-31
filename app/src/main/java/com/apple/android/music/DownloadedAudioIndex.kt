package com.apple.android.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Only files committed by NLmusic; do not guess an identity from a file name. */
internal object DownloadedAudioIndex {
    var revision by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    private val rowRevisions = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    fun revisionFor(identity: String): Int = rowRevisions[identity] ?: 0
    @Synchronized private fun changed(identities: Iterable<String>) {
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            revision++
            identities.forEach { rowRevisions[it] = revision }
            if (rowRevisions.size > 4096) {
                rowRevisions.entries.sortedBy { it.value }.take(rowRevisions.size - 3072)
                    .map { it.key }.forEach { rowRevisions.remove(it) }
            }
        }
    }

    data class DeleteResult(val removed: List<MusicTrack>, val skipped: Int, val failed: Int)
    private val indexWriteLock = Any()

    /** Delete only indexed copies. A single revision invalidates the UI for the whole batch. */
    suspend fun deleteBatch(context: Context, tracks: List<MusicTrack>,
                            inUse: (MusicTrack) -> Boolean): DeleteResult = withContext(Dispatchers.IO) {
        val removed = mutableListOf<MusicTrack>()
        var skipped = 0
        var failed = 0
        try {
            for (track in tracks.distinctBy { it.libraryKey to it.playableUri }) {
                // Player state is main-looper owned. Recheck immediately before each provider operation.
                if (withContext(Dispatchers.Main.immediate) { inUse(track) }) {
                    skipped++
                    continue
                }
                try {
                    if (deleteExact(context, track)) removed.add(track) else failed++
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (_: Exception) { failed++ }
            }
            DeleteResult(removed.toList(), skipped, failed)
        } finally {
            if (removed.isNotEmpty()) changed(removed.map { it.libraryKey })
        }
    }
    private fun deleteExact(context: Context, track: MusicTrack): Boolean {
        val uri = Uri.parse(track.playableUri)
        val store = prefs(context)
        fun matches(raw: Any?): Boolean = runCatching {
            JSONObject(raw as String).optString("uri") == uri.toString()
        }.getOrDefault(false)
        val keys = store.all.filter { (key, raw) ->
            key.substringBeforeLast(':') == track.libraryKey && matches(raw)
        }.keys
        if (uri.scheme != "content" || keys.isEmpty()) return false
        val removed = runCatching {
            if (android.provider.DocumentsContract.isDocumentUri(context, uri))
                android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri)
            else context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
        if (!removed) return false
        // If a parallel download replaced an index entry, never erase that new record.
        synchronized(indexWriteLock) {
            val current = store.all
            store.edit().apply { keys.filter { matches(current[it]) }.forEach { remove(it) } }.apply()
        }
        return true
    }
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("nlmusic_downloaded_audio_v1", Context.MODE_PRIVATE)
    private fun key(track: MusicTrack, quality: String) =
        "${track.platform.key}:${track.id}:${AudioQualityPolicy.normalize(quality)}"

    fun remember(context: Context, track: MusicTrack, quality: String, uri: Uri, bytes: Long) {
        if (uri.scheme != "content" || bytes <= 0) return
        synchronized(indexWriteLock) {
            prefs(context).edit().putString(key(track, quality),
                JSONObject().put("uri", uri.toString()).put("quality", quality).put("bytes", bytes)
                    .put("track", track.copy(playableUri = "").toJson())
                    .put("completedAt", System.currentTimeMillis()).toString()).apply()
        }
        changed(listOf(track.libraryKey))
    }
    data class Copy(val track: MusicTrack, val quality: String, val bytes: Long)
    private fun valid(context: Context, uri: Uri): Boolean =
        uri.scheme == "content" && runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize != 0L } == true
        }.getOrDefault(false)

    /** One entry per original platform/track identity; multiple quality copies remain indexed. */
    suspend fun all(context: Context, knownTracks: List<MusicTrack>): List<MusicTrack> =
        withContext(Dispatchers.IO) {
            val known = knownTracks.associateBy { "${it.platform.key}:${it.id}" }
            val records = prefs(context).all.entries.mapNotNull { (key, raw) ->
                val json = runCatching { JSONObject(raw as String) }.getOrNull() ?: return@mapNotNull null
                val uri = Uri.parse(json.optString("uri"))
                if (!valid(context, uri)) {
                    // A revoked directory grant may be restored later. Do not discard its metadata.
                    return@mapNotNull null
                }
                val identity = key.substringBeforeLast(':')
                val platform = Platform.entries.firstOrNull { it.key == identity.substringBefore(':') }
                    ?: return@mapNotNull null
                val id = identity.substringAfter(':', "")
                if (id.isBlank()) return@mapNotNull null
                val stored = json.optJSONObject("track")?.let { MusicTrack.fromJson(it) }
                    ?.takeIf { it.id == id && it.platform == platform }
                val track = stored ?: known[identity] ?: run {
                    val name = runCatching {
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                            null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }
                    }.getOrNull()?.substringBeforeLast('.').orEmpty()
                    MusicTrack(id, name.ifBlank { "已下载歌曲 $id" }, "", platform)
                }
                json.optLong("completedAt") to track.copy(playableUri = uri.toString())
            }
            records.sortedByDescending { it.first }.map { it.second }.distinctBy { it.libraryKey }
        }

    suspend fun completedTimes(context: Context): Map<String, Long> = withContext(Dispatchers.IO) {
        prefs(context).all.mapNotNull { (key, value) ->
            val data = runCatching { JSONObject(value as String) }.getOrNull() ?: return@mapNotNull null
            key.substringBeforeLast(':') to data.optLong("completedAt")
        }.groupBy({ it.first }, { it.second }).mapValues { (_, times) -> times.maxOrNull() ?: 0L }
    }

    fun copies(context: Context, track: MusicTrack): List<Copy> {
        val store = prefs(context)
        val qualities = (DownloadQuality.entries.map { it.id } + AudioQualityPolicy.labels.keys + "unknown")
            .map(AudioQualityPolicy::normalize).distinct()
        return qualities.mapNotNull { quality ->
            val json = runCatching { JSONObject(store.getString(key(track, quality), null) ?: return@mapNotNull null) }
                .getOrNull() ?: return@mapNotNull null
            val uri = Uri.parse(json.optString("uri"))
            if (!valid(context, uri)) return@mapNotNull null
            Copy(track.copy(playableUri = uri.toString()), json.optString("quality"),
                json.optLong("bytes"))
        }
    }
}
