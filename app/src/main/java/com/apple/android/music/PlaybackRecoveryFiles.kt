package com.apple.android.music

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File

/** Private, temporary playback only. Never persist this URI as a user's local download. */
internal object PlaybackRecoveryFiles {
    private const val AUTHORITY = "com.apple.android.music.playback-recovery"
    fun isUri(uri: String): Boolean = uri.startsWith("content://$AUTHORITY/")
    fun stable(track: MusicTrack): MusicTrack {
        if (!isUri(track.playableUri)) return track
        val extra = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
        extra.remove("nlmusicPlaybackRecovery")
        extra.remove("nlmusicCachedOnly")
        return track.copy(playableUri = "", extra = extra.toString())
    }
    fun uri(context: Context, file: File): String =
        FileProvider.getUriForFile(context, "${context.packageName}.playback-recovery", file).toString()

    fun clear(context: Context, keepUri: String? = null) {
        File(context.cacheDir, "playback-recovery").listFiles()?.filter {
            it.isFile && it.name.startsWith("recovery-")
        }?.forEach { file ->
            if (runCatching { uri(context, file) }.getOrNull() != keepUri) file.delete()
        }
    }

    fun delete(context: Context, uri: String) {
        if (isUri(uri)) runCatching { context.contentResolver.delete(Uri.parse(uri), null, null) }
    }
}

/** Explicit subclass avoids merging another library's FileProvider declaration. */
class PlaybackRecoveryProvider : FileProvider()
