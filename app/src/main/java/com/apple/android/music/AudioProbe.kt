package com.apple.android.music

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.Locale

/** Bounded inspection: declared quality is never used as proof of codec/bit depth.
 * Average bitrate uses the media's own duration when FLAC provides it; otherwise
 * catalog duration is an estimate. Container types are not mistaken for codecs.
 */
internal data class AudioEvidence(
    val format: String, val bytes: Long?, val bitrate: Long?, val bitDepth: Int?,
    val sampleRate: Int?, val actual: String?, val estimated: Boolean,
    val codec: String? = null
) {
    val rank: Int get() = when (actual) {
        "flac24bit" -> 5
        "flac" -> 4
        "exhigh" -> 3
        "320k" -> 2
        "128k" -> 1
        else -> 0
    }
}
internal object AudioHeader {
    fun inspect(header: ByteArray, bytes: Long?, catalogMs: Long): AudioEvidence {
        fun u(i: Int) = header[i].toInt() and 255
        fun starts(offset: Int, value: String) = offset >= 0 && offset + value.length <= header.size &&
            value.indices.all { u(offset + it) == value[it].code }
        var offset = 0
        if (header.size >= 10 && starts(0, "ID3")) {
            offset = 10 + (6..9).fold(0) { acc, i -> (acc shl 7) or (u(i) and 127) }
        }
        var format = "未知"
        var bits: Int? = null
        var rate: Int? = null
        var duration: Long? = null
        var lossless = false
        if (starts(offset, "fLaC") && header.size >= offset + 42 && (u(offset + 4) and 127) == 0) {
            format = "FLAC"
            rate = (u(offset + 18) shl 12) or (u(offset + 19) shl 4) or (u(offset + 20) shr 4)
            bits = (((u(offset + 20) and 1) shl 4) or (u(offset + 21) shr 4)) + 1
            val samples = (22..25).fold((u(offset + 21) and 15).toLong()) { acc, i -> (acc shl 8) or u(offset + i).toLong() }
            duration = rate?.takeIf { it > 0 }?.let { samples * 1000L / it }?.takeIf { it > 0 }
            lossless = (bits ?: 0) in 4..32 && (rate ?: 0) > 0
        } else if (starts(offset, "RIFF") && starts(offset + 8, "WAVE")) {
            format = "WAV"
            // RIFF may contain arbitrary chunks. Read a real fmt chunk only.
            var i = offset + 12
            while (i + 8 <= header.size) {
                val length = (0..3).fold(0L) { acc, b -> acc or (u(i + 4 + b).toLong() shl (8 * b)) }
                if (starts(i, "fmt ") && length >= 16 && i + 24 <= header.size) {
                    val code = u(i + 8) or (u(i + 9) shl 8)
                    bits = u(i + 22) or (u(i + 23) shl 8)
                    val hz = (0..3).fold(0L) { acc, b -> acc or (u(i + 12 + b).toLong() shl (8 * b)) }
                    rate = hz.takeIf { it in 1L..768_000L }?.toInt()
                    lossless = code in setOf(1, 3) && (bits ?: 0) in 8..64 && rate != null
                    break
                }
                if (length > header.size || length + i + 8 > header.size) break
                i += (8 + length + (length and 1)).toInt()
            }
        } else if (starts(offset, "OggS")) format = "Ogg"
        else if (starts(offset + 4, "ftyp")) format = "MP4/M4A"
        else if (starts(0, "#EXTM3U") && header.decodeToString().contains("#EXT-X-")) format = "HLS"
        else if (starts(offset, "MAC ")) { format = "APE"; lossless = true }
        else if (offset + 4 <= header.size && u(offset) == 255 && (u(offset + 1) and 0xe0) == 0xe0) {
            val layer = (u(offset + 1) shr 1) and 3
            val bitrateIndex = (u(offset + 2) shr 4) and 15
            val sampleIndex = (u(offset + 2) shr 2) and 3
            if (layer != 0 && bitrateIndex in 1..14 && sampleIndex != 3) format = "MP3"
            else if ((u(offset + 1) and 0xf6) == 0xf0) format = "AAC/ADTS"
        }
        val ms = duration ?: catalogMs.takeIf { it > 0 }
        val kbps = bytes?.takeIf { it > 0 && it <= Long.MAX_VALUE / 8 }
            ?.let { size -> ms?.let { size * 8 / it } }?.takeIf { it > 0 }
        val actual = when {
            lossless && (bits ?: 0) >= 24 -> "flac24bit"
            lossless -> "flac"
            format == "MP3" || format == "AAC/ADTS" -> when {
                kbps == null -> null
                kbps >= 300 -> "320k"
                kbps >= 80 -> "128k"
                else -> null
            }
            else -> null
        }
        return AudioEvidence(format, bytes, kbps, bits, rate, actual, duration == null)
    }
}

@OptIn(UnstableApi::class)
internal object AudioProbe {
    private const val LIMIT = 64 * 1024
    private fun readHeader(input: java.io.InputStream): ByteArray {
        val data = ByteArray(LIMIT)
        var count = 0
        while (count < data.size) {
            val n = input.read(data, count, data.size - count)
            if (n <= 0) break
            count += n
        }
        return data.copyOf(count)
    }
    suspend fun inspect(context: Context, track: MusicTrack): AudioEvidence? = withContext(Dispatchers.IO) {
        try {
            val uri = track.playableUri
            if (uri.startsWith("content://")) {
                val parsed = Uri.parse(uri)
                val size = context.contentResolver.openFileDescriptor(parsed, "r")?.use { it.statSize.takeIf { n -> n > 0 } }
                val header = context.contentResolver.openInputStream(parsed)?.use { readHeader(it) }
                    ?: return@withContext null
                // Local quality is based on the file, not a possibly stale catalog duration.
                val metadata = android.media.MediaMetadataRetriever()
                val duration = try {
                    context.contentResolver.openFileDescriptor(parsed, "r")?.use { fd ->
                        metadata.setDataSource(fd.fileDescriptor)
                        metadata.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    }
                } catch (_: Exception) { null } finally { runCatching { metadata.release() } }
                val evidence = AudioHeader.inspect(header, size, duration ?: 0L)
                val extractor = android.media.MediaExtractor()
                val codec = try {
                    context.contentResolver.openFileDescriptor(parsed, "r")?.use { fd ->
                        extractor.setDataSource(fd.fileDescriptor)
                        (0 until extractor.trackCount).asSequence()
                            .map { extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME) }
                            .firstOrNull { it?.startsWith("audio/") == true }
                    }
                } catch (_: Exception) { null } finally { runCatching { extractor.release() } }
                val inferred = when (codec) {
                    "audio/mpeg" -> "MP3"
                    "audio/mp4a-latm" -> if (evidence.format == "未知") "MP4/M4A" else evidence.format
                    "audio/flac" -> "FLAC"
                    "audio/vorbis", "audio/opus" -> "Ogg"
                    else -> evidence.format
                }
                val actual = evidence.actual ?: when {
                    codec == "audio/flac" -> "flac"
                    codec in setOf("audio/mpeg", "audio/mp4a-latm") && evidence.bitrate != null ->
                        when { evidence.bitrate >= 300 -> "320k"; evidence.bitrate >= 80 -> "128k"; else -> null }
                    else -> null
                }
                return@withContext evidence.copy(format = inferred, actual = actual,
                    estimated = duration == null && evidence.estimated, codec = codec)
            }
            val cached = runCatching { org.json.JSONObject(track.extra).optBoolean("nlmusicCachedOnly") }.getOrDefault(false)
            if (cached) {
                val cache = MusicResourceCache.audioCache(context)
                val size = ContentMetadata.getContentLength(cache.getContentMetadata(uri))
                if (size <= 0 || !cache.isCached(uri, 0, size)) return@withContext null
                val length = minOf(LIMIT.toLong(), size).toInt()
                val data = CacheDataSource.Factory().setCache(cache).createDataSource()
                val buffer = ByteArray(length)
                var count = 0
                try {
                    data.open(DataSpec.Builder().setUri(Uri.parse(uri)).setLength(length.toLong()).build())
                    while (count < length) {
                        val n = data.read(buffer, count, length - count)
                        if (n <= 0) break
                        count += n
                    }
                } finally { data.close() }
                return@withContext AudioHeader.inspect(buffer.copyOf(count), size, track.duration)
            }
            if (!SafeNet.validAudio(uri)) return@withContext null
            // No account cookies or signer credentials are ever sent to an arbitrary script CDN.
            val request = SourceTransport.mediaRequest(uri, track.platform, range = "bytes=0-${LIMIT - 1}")
            SourceTransport.client(5_000, 8_000, redirects = true).newBuilder()
                .callTimeout(10, java.util.concurrent.TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
                if (!response.isSuccessful || MediaResponsePolicy.isErrorType(response.header("Content-Type"))) return@withContext null
                val size = if (response.code == 206) response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                    else response.header("Content-Length")?.toLongOrNull()
                val header = response.body?.byteStream()?.use { readHeader(it) } ?: return@withContext null
                AudioHeader.inspect(header, size?.takeIf { it > 0 }, track.duration)
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
    }
}
