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
    enum class LocalKind { DOWNLOAD, ARCHIVE, CACHE }
    data class LocalCopy(val track: MusicTrack, val quality: String, val downloaded: Boolean,
                         val bytes: Long? = null, val kind: LocalKind = if (downloaded) LocalKind.DOWNLOAD else LocalKind.CACHE)
    fun ordered(copies: List<LocalCopy>, qualities: List<String>): List<LocalCopy> =
        copies.filter { it.kind != LocalKind.CACHE || it.quality in qualities }
            .sortedWith(compareBy<LocalCopy> { it.kind.ordinal }
                .thenBy { qualities.indexOf(it.quality).let { n -> if (n < 0) Int.MAX_VALUE else n } })
    private fun marked(track: MusicTrack, quality: String, source: String): MusicTrack {
        val extra = runCatching { JSONObject(track.extra) }.getOrDefault(JSONObject())
        extra.remove("nlmusicCachedOnly")
        extra.put("nlmusicRequestedQuality", quality).put("nlmusicSource", source)
        if (source == "official" || (track.platform == Platform.NETEASE && MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE) != null))
            extra.put("nlmusicAccountBound", true)
        return track.copy(extra = extra.toString())
    }
    fun isPreview(track: MusicTrack): Boolean = runCatching {
        val extra = JSONObject(track.extra)
        extra.optString("qishuiStreamKind") == "public-preview" || extra.optBoolean("nlmusicPreview")
    }.getOrDefault(false)

    suspend fun local(context: Context, track: MusicTrack): List<LocalCopy> = withContext(Dispatchers.IO) {
        val clean = track.copy(playableUri = "")
        val direct = if (track.playableUri.startsWith("content://") && !PlaybackRecoveryFiles.isUri(track.playableUri) &&
            !ListenSave.isIndexedUri(context, track) && runCatching {
            context.contentResolver.openFileDescriptor(android.net.Uri.parse(track.playableUri), "r")?.use {
                it.statSize != 0L
            } == true
        }.getOrDefault(false)) listOf(LocalCopy(track, "unknown", true)) else emptyList()
        val downloads = DownloadedAudioIndex.copies(context, clean).map {
            LocalCopy(it.track, it.quality, true, it.bytes)
        }
        val archive = listOfNotNull(ListenSave.playbackCopy(context, clean))
        val cached = runCatching { MusicResourceCache.completeCopies(context, clean) }.getOrDefault(emptyList()).map {
            LocalCopy(it.second, it.first, false)
        }
        (downloads + direct + archive + cached).distinctBy { it.track.playableUri }
    }

    // Preserve the existing authorization boundary for private account streams.
    fun allowsScriptPlayback(platform: Platform): Boolean =
        platform !in setOf(Platform.NETEASE, Platform.QISHUI, Platform.BILIBILI)

    suspend fun authorizedNative(track: MusicTrack, quality: String): MusicTrack? =
        official(track, quality) ?: NativeProviderAdapter.fallback(track, listOf(quality), emptySet()) { }

    suspend fun official(track: MusicTrack, quality: String): MusicTrack? {
        return try {
            withTimeoutOrNull(15_000L) {
                if (track.platform == Platform.BILIBILI) return@withTimeoutOrNull kotlinx.coroutines.runInterruptible(Dispatchers.IO) { BilibiliProvider.resolve(track, quality = quality) }
                if (track.platform == Platform.QQ) return@withTimeoutOrNull null
                when (NativeProviderAdapter.primaryRoute(track.platform)) {
                    NativePlaybackRoute.CURRENT -> CurrentMusicServices.resolveNetEase(track, quality,
                        MusicAccountVault.verifiedSession(MusicAccountProvider.NETEASE))
                        .let { marked(it, quality, "Current") }
                    NativePlaybackRoute.ACCOUNT -> {
                        val cookie = MusicAccountVault.qishuiSession() ?: return@withTimeoutOrNull null
                        val result = withContext(Dispatchers.IO) {
                            QishuiProvider.entitledStream(track, cookie, quality)
                        }
                        if (MusicAccountVault.qishuiSession() != cookie) null
                        else result?.let { marked(it, quality, "official") }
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
        val clean = track.copy(playableUri = "", extra = extra.toString())
        suspend fun vetted(candidate: MusicTrack?): MusicTrack? {
            if (candidate == null || candidate.playableUri in rejected ||
                FailedAudioAddresses.contains(candidate.libraryKey, candidate.playableUri)) return null
            when (val validation = SourceMediaCheck.check(context, candidate)) {
                SourceMediaCheck.Result.FULL -> return candidate
                SourceMediaCheck.Result.PREVIEW -> {
                    onPreview(candidate.copy(extra = JSONObject(candidate.extra).put("nlmusicPreview", true).toString()))
                    return null
                }
                else -> FailedAudioAddresses.mark(candidate, kind = validation.quarantineKind())
            }
            return null
        }
        suspend fun nativeFallback(): MusicTrack? {
            for (quality in if (clean.platform == Platform.QISHUI) qualities.take(1) else qualities) {
                val candidate = NativeProviderAdapter.fallback(clean, listOf(quality), rejected, onPreview)
                val ready = vetted(candidate)
                if (ready != null) return ready
            }
            return null
        }
        // Current is the default NetEase route. Qishui only uses authorized official audio.
        if (clean.platform == Platform.BILIBILI) return try {
            vetted(withTimeoutOrNull(15_000L) { kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
                val quality = qualities.firstOrNull() ?: "highest"
                try { BilibiliProvider.resolve(clean, rejected, quality, audioOnly = true) }
                catch (_: java.io.IOException) { BilibiliProvider.resolve(clean, rejected, quality) }
            } })
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
        if (clean.platform == Platform.NETEASE || clean.platform == Platform.QISHUI) {
            for (quality in if (clean.platform == Platform.QISHUI) qualities.take(1) else qualities) {
                val found = official(clean, quality) ?: continue
                if (found.playableUri in rejected || FailedAudioAddresses.contains(found.libraryKey, found.playableUri)) continue
                vetted(found)?.let { return it }
            }
            return nativeFallback()
        }
        if (qualities.isEmpty()) return null
        return try {
            withTimeoutOrNull(SourceResolutionPolicy.LOOKUP_MS) {
                MusicRuntime.sources(context).resolve(clean, qualities.first(), rejected,
                    fallbackQualities = qualities.drop(1))?.let { found ->
                    if (isPreview(found)) { onPreview(found); null } else found
                }
            } ?: nativeFallback()
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            RuntimeLog.error("source.resolve", "platform=${track.platform.key}", error)
            nativeFallback()
        }
    }
}
