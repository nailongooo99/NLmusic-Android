package com.apple.android.music

import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal enum class NativePlaybackRoute { CURRENT, SCRIPT, ACCOUNT }

/** Contract for an explicitly authorized provider implementation. The adapter does not
 * implement private stream signing or elevate the user's playback entitlement. */
internal interface NativeProvider {
    val platform: Platform
    suspend fun resolve(track: MusicTrack, ids: NativeTrackIds, quality: String): NativeStream?
}
internal data class NativeStream(val uri: String, val preview: Boolean, val actualQuality: String)
internal object NativeProviderAdapter {
    private val providers by lazy {
        java.util.concurrent.ConcurrentHashMap<Platform, NativeProvider>().apply {
            AuthorizedNativeProviders.all().forEach { put(it.platform, it) }
        }
    }
    fun register(provider: NativeProvider) { providers[provider.platform] = provider }
    fun primaryRoute(platform: Platform): NativePlaybackRoute = when (platform) {
        Platform.NETEASE -> NativePlaybackRoute.CURRENT
        Platform.QISHUI, Platform.BILIBILI -> NativePlaybackRoute.ACCOUNT
        else -> NativePlaybackRoute.SCRIPT
    }
    fun ids(track: MusicTrack): NativeTrackIds {
        val extra = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
        fun value(vararg keys: String) = keys.firstNotNullOfOrNull { key ->
            extra.optString(key).takeIf { it.isNotBlank() && it != "null" }
        }.orEmpty()
        return NativeTrackIds(track.id, value("songmid", "songMid", "song_mid"), value("hash"),
            value("audioId", "audio_id"), value("contentId", "content_id"),
            value("copyrightId", "copyright_id"), value("albumAudioId", "album_audio_id"))
    }
    suspend fun fallback(track: MusicTrack, qualities: List<String>, rejected: Set<String>, onPreview: (MusicTrack) -> Unit): MusicTrack? {
        val provider = providers[track.platform] ?: return null
        for (quality in if (track.platform == Platform.QISHUI) qualities.distinct().take(1) else qualities.distinct()) {
            val stream = try { withTimeoutOrNull(15_000L) { provider.resolve(track, ids(track), quality) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null } ?: continue
            if (!SafeNet.validAudio(stream.uri) || !SafeNet.validHttps(stream.uri) || stream.uri in rejected || FailedAudioAddresses.contains(track.libraryKey, stream.uri)) continue
            val metadata = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
            metadata.put("nlmusicSource", "NativeProvider").put("nlmusicRequestedQuality", quality)
                .put("nlmusicDeclaredQuality", stream.actualQuality).put("nlmusicActualQuality", "unknown")
                .put("nlmusicPreview", stream.preview)
                .put("nlmusicAccountBound", track.platform in setOf(Platform.NETEASE, Platform.QQ, Platform.KUGOU, Platform.QISHUI))
            val result = track.copy(playableUri = stream.uri, extra = metadata.toString())
            if (stream.preview) onPreview(result) else if (AudioQualityPolicy.attempts(quality).contains(AudioQualityPolicy.normalize(stream.actualQuality)) ||
                AudioQualityPolicy.normalize(stream.actualQuality) == AudioQualityPolicy.normalize(quality)) return result
        }
        return null
    }
}

/** Read actual nonnegative counters only. A missing field is not zero. */
internal fun JSONObject.nonnegativeCount(vararg keys: String): Long? = keys.firstNotNullOfOrNull { key ->
    if (!has(key) || isNull(key)) null else optString(key).toLongOrNull()?.takeIf { it >= 0 }
}

internal fun nativeArtistRefs(rows: JSONArray?): JSONArray = JSONArray().apply {
    if (rows != null) for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i) ?: continue
        val name = listOf("name", "author_name", "singerName", "singername", "simple_display_name", "artistName").firstNotNullOfOrNull { key ->
            row.optString(key).takeIf { it.isNotBlank() && it != "null" }
        } ?: continue
        val id = listOf("mid", "id", "author_id", "singerId", "singerid", "artistId", "artistid").firstNotNullOfOrNull { key ->
            row.optString(key).takeIf { it.isNotBlank() && it != "null" }
        }.orEmpty()
        put(JSONObject().put("name", name).put("id", id))
    }
}
