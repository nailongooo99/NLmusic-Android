package com.apple.android.music

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** The same authorized resolver is used for playback, prefetch and download.
 * No preview is advertised as a full track, and no protected stream is unlocked.
 */
internal object PlaybackSources {
    data class LocalCopy(val track: MusicTrack, val quality: String, val downloaded: Boolean, val bytes: Long? = null)
    private fun marked(track: MusicTrack, quality: String, source: String): MusicTrack {
        val extra = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
        extra.remove("nlmusicCachedOnly")
        extra.put("nlmusicRequestedQuality", quality).put("nlmusicSource", source)
        return track.copy(extra = extra.toString())
    }
    fun isPreview(track: MusicTrack): Boolean = runCatching {
        val extra = JSONObject(track.extra)
        extra.optString("qishuiStreamKind") == "public-preview" || extra.optBoolean("nlmusicPreview")
    }.getOrDefault(false)

    suspend fun local(context: Context, track: MusicTrack): List<LocalCopy> = withContext(Dispatchers.IO) {
        val clean = track.copy(playableUri = "")
        val direct = if (track.playableUri.startsWith("content://") && runCatching {
            context.contentResolver.openFileDescriptor(android.net.Uri.parse(track.playableUri), "r")?.use {
                it.statSize != 0L
            } == true
        }.getOrDefault(false)) listOf(LocalCopy(track, "unknown", true)) else emptyList()
        val downloads = DownloadedAudioIndex.copies(context, clean).map {
            LocalCopy(it.track, it.quality, true, it.bytes)
        }
        val cached = runCatching { MusicResourceCache.completeCopies(context, clean) }.getOrDefault(emptyList()).map {
            LocalCopy(it.second, it.first, false)
        }
        (direct + downloads + cached).distinctBy { it.track.playableUri }
    }

    suspend fun official(track: MusicTrack, quality: String): MusicTrack? {
        return try {
            withTimeoutOrNull(15_000L) {
                if (track.platform == Platform.BILIBILI) return@withTimeoutOrNull kotlinx.coroutines.runInterruptible(Dispatchers.IO) { BilibiliProvider.resolve(track, quality = quality) }
                if (track.platform == Platform.QQ) {
                    return@withTimeoutOrNull CurrentQqSession.resolve(track, quality)?.let { marked(it, quality, "Current") }
                }
                when (NativeProviderAdapter.primaryRoute(track.platform)) {
                    NativePlaybackRoute.CURRENT -> CurrentMusicServices.resolveNetEase(track, quality)
                        .let { marked(it, quality, "Current") }
                    NativePlaybackRoute.ACCOUNT -> {
                        val cookie = MusicAccountVault.qishuiSession() ?: run {
                            RuntimeLog.event("qishui.play", "official lookup skipped: no verified account")
                            return@withTimeoutOrNull null
                        }
                        val result = withContext(Dispatchers.IO) {
                            QishuiProvider.entitledStream(track, cookie, quality)
                        }
                        if (MusicAccountVault.qishuiSession() != cookie) null
                        else result?.let { marked(it, quality, "official") }.also {
                            RuntimeLog.event("qishui.play", "official result full=${it != null}")
                        }
                    }
                    // These catalog adapters do not expose a documented authorized playback endpoint.
                    else -> null
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            RuntimeLog.error("source.official", "platform=${track.platform.key} quality=$quality", error)
            null
        }
    }

    suspend fun preview(track: MusicTrack): MusicTrack? = try {
        if (track.platform == Platform.QISHUI) withContext(Dispatchers.IO) {
            QishuiProvider.publicPreview(track)
        } else null
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { null }

    suspend fun online(context: Context, track: MusicTrack, qualities: List<String>,
                       rejected: Set<String>, onPreview: (MusicTrack) -> Unit = {}): MusicTrack? {
        // Clear prior cache-only markers and expired addresses before calling a provider.
        val extra = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
        extra.remove("nlmusicCachedOnly")
        extra.remove("nlmusicPreview")
        // A previous preview is not the entitlement of the next request.
        if (track.platform == Platform.QISHUI) {
            extra.remove("qishuiStreamKind")
            extra.remove("qishuiPreviewStartMs")
            extra.remove("qishuiPreviewLengthMs")
        }
        val clean = track.copy(playableUri = "", extra = extra.toString())
        // Current is the default NetEase route. Qishui only uses authorized official audio.
        if (clean.platform == Platform.BILIBILI) return try {
            withTimeoutOrNull(15_000L) { kotlinx.coroutines.runInterruptible(Dispatchers.IO) { BilibiliProvider.resolve(clean, rejected, qualities.firstOrNull() ?: "highest") } }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
        if (clean.platform == Platform.NETEASE || clean.platform == Platform.QISHUI) {
            for (quality in if (clean.platform == Platform.QISHUI) qualities.take(1) else qualities) {
                val found = official(clean, quality) ?: continue
                if (found.playableUri in rejected) continue
                if (isPreview(found)) { onPreview(found); continue }
                return found
            }
            return NativeProviderAdapter.fallback(clean, qualities, rejected, onPreview)
        }
        if (clean.platform == Platform.QQ && CurrentQqSession.linked()) {
            // The existing script/native fallback remains available after the explicitly linked server.
            val current = withTimeoutOrNull(15_000L) {
                for (quality in qualities.distinct()) {
                    val found = official(clean, quality) ?: continue
                    if (found.playableUri in rejected) continue
                    if (isPreview(found)) { onPreview(found); continue }
                    return@withTimeoutOrNull found
                }
                null
            }
            if (current != null) return current
        }
        if (qualities.isEmpty()) return null
        return try {
            withTimeoutOrNull(SourceResolutionPolicy.LOOKUP_MS) {
                MusicRuntime.sources(context).resolve(clean, qualities.first(), rejected,
                    fallbackQualities = qualities.drop(1))?.let { found ->
                    if (isPreview(found)) { onPreview(found); null } else found
                }
            } ?: NativeProviderAdapter.fallback(clean, qualities, rejected, onPreview)
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            RuntimeLog.error("source.resolve", "platform=${track.platform.key}", error)
            NativeProviderAdapter.fallback(clean, qualities, rejected, onPreview)
        }
    }
}
