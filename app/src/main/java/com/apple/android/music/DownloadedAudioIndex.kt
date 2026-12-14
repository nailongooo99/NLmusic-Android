package com.apple.android.music

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Only files committed by NLmusic; do not guess an identity from a file name. */
internal object DownloadedAudioIndex {
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("nlmusic_downloaded_audio_v1", Context.MODE_PRIVATE)
    private fun key(track: MusicTrack, quality: String) =
        "${track.platform.key}:${track.id}:${AudioQualityPolicy.normalize(quality)}"

    fun remember(context: Context, track: MusicTrack, quality: String, uri: Uri, bytes: Long) {
        if (uri.scheme != "content" || bytes <= 0) return
        prefs(context).edit().putString(key(track, quality),
            JSONObject().put("uri", uri.toString()).put("quality", quality).put("bytes", bytes)
                .put("track", track.copy(playableUri = "").toJson())
                .put("completedAt", System.currentTimeMillis()).toString()).apply()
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

    fun copies(context: Context, track: MusicTrack): List<Copy> {
        val prefix = "${track.platform.key}:${track.id}:"
        return prefs(context).all.asSequence().filter { it.key.startsWith(prefix) }.mapNotNull { (key, value) ->
            val json = runCatching { JSONObject(value as String) }.getOrNull() ?: return@mapNotNull null
            val uri = Uri.parse(json.optString("uri"))
            if (!valid(context, uri)) return@mapNotNull null
            Copy(track.copy(playableUri = uri.toString()), json.optString("quality"),
                json.optLong("bytes"))
        }.toList()
    }
}
