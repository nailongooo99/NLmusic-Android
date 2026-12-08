package com.apple.android.music

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.wav.WavTag
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

internal object LocalAudioText {
    private fun strict(bytes: ByteArray, charset: java.nio.charset.Charset): String? =
        try {
            charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) { null }

    /** Recover only reversible Latin-1 / UTF-8 mojibake; never re-encode valid Chinese text. */
    fun tag(value: String, fallback: String): String {
        val clean = value.trim().removePrefix("\uFEFF")
        if (clean.isBlank() || clean == "<unknown>" || clean.contains('\uFFFD')) return fallback
        val recovered = if (clean.all { it.code <= 255 } && clean.any { it.code >= 128 }) {
            strict(clean.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
                ?.takeIf { it.any { char -> char in '\u3400'..'\u9fff' } }
        } else null
        val result = recovered ?: clean
        return result.takeUnless { it.any { c -> c.isISOControl() } } ?: fallback
    }

    fun decode(bytes: ByteArray): String? {
        val text = when {
            bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() -> strict(bytes, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte() -> strict(bytes, Charsets.UTF_16BE)
            else -> strict(bytes, Charsets.UTF_8)
                ?: strict(bytes, java.nio.charset.Charset.forName("GB18030"))
        }
        return text?.removePrefix("\uFEFF")?.takeUnless { it.contains('\u0000') || it.contains('\uFFFD') }
    }

    /** The existing download tag writer uses LX's base64 AWLRC field for aligned extra lyrics. */
    fun parse(raw: String): List<LyricLine> {
        val fields = Regex("""(?m)^\[awlrc:([^\r\n]+)]$""").find(raw)?.groupValues?.get(1)
            ?.split(',')?.mapNotNull { field ->
                val key = field.substringBefore(':')
                if (key !in setOf("lrc", "tlrc", "rlrc", "awlrc")) null
                else runCatching {
                    key to (decode(Base64.getDecoder().decode(field.substringAfter(':'))) ?: "")
                }.getOrNull()
            }?.toMap().orEmpty()
        val main = fields["lrc"]?.let { LyricsParser.parse(it) }.orEmpty()
        if (main.isEmpty()) return LyricsParser.parse(raw.substringBefore("[awlrc:"))
            .distinctBy { it.startMs to it.text }
        val translations = fields["tlrc"]?.let { LyricsParser.parse(it) }.orEmpty().associateBy { it.startMs }
        val roman = fields["rlrc"]?.let { LyricsParser.parse(it) }.orEmpty().associateBy { it.startMs }
        val timed = fields["awlrc"]?.let { LyricsParser.parse(it, LyricFormat.LRCX) }.orEmpty().associateBy { it.startMs }
        return main.map { line ->
            val words = timed[line.startMs]?.takeIf { it.text == line.text }?.words.orEmpty()
            line.copy(words = words, translation = translations[line.startMs]?.text.orEmpty(),
                romanization = roman[line.startMs]?.text.orEmpty())
        }
    }
}

/** Coda-style private offline display metadata keyed by a full content digest.
 * The digest prevents a renamed/reimported file from accidentally using another song's lyrics.
 * Only downloaded audio is indexed; no credentials or remote URLs are stored.
 */
internal object LocalAudioMetadata {
    private const val MAX_LYRIC_BYTES = 2 * 1024 * 1024
    private const val MAX_EMBEDDED_READ_BYTES = 128L * 1024 * 1024
    private fun fingerprint(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (n > 0) digest.update(buffer, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    private fun directory(context: Context) = File(context.noBackupFilesDir, "offline-audio-metadata-v1")
    fun rememberDownload(context: Context, audio: File, song: MusicTrack, lyrics: String) {
        val dir = directory(context)
        check(dir.isDirectory || dir.mkdirs())
        val key = audio.inputStream().use(::fingerprint)
        val payload = JSONObject().put("title", song.title).put("artist", song.artist)
            .put("album", song.albumName).put("lyrics", lyrics).toString().toByteArray(Charsets.UTF_8)
        check(payload.size <= MAX_LYRIC_BYTES)
        val file = AtomicFile(File(dir, "$key.json"))
        val stream = file.startWrite()
        try { stream.write(payload); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }

    private fun cached(context: Context, uri: Uri): JSONObject? = runCatching {
        val dir = directory(context)
        if (!dir.isDirectory || dir.list()?.isNotEmpty() != true) return null
        val key = context.contentResolver.openInputStream(uri)?.use(::fingerprint) ?: return null
        val file = AtomicFile(File(dir, "$key.json"))
        JSONObject(file.readFully().toString(Charsets.UTF_8))
    }.getOrNull()

    fun readTrack(context: Context, uri: Uri, name: String, lyricUri: Uri? = null): MusicTrack {
        val fallback = LocalAudioText.tag(name.substringBeforeLast('.'), "本地音频")
        var title = fallback
        var artist = "本地音乐"
        var album = ""
        var duration = 0L
        val metadata = MediaMetadataRetriever()
        try {
            metadata.setDataSource(context, uri)
            title = LocalAudioText.tag(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty(), fallback)
            artist = LocalAudioText.tag(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(), artist)
            album = LocalAudioText.tag(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(), "")
            duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(0) ?: 0
        } catch (e: SecurityException) { throw e }
        catch (_: RuntimeException) { /* Unsupported or missing tags: use filename. */ }
        finally { runCatching { metadata.release() } }
        if (title == fallback || artist == "本地音乐") {
            val saved = cached(context, uri)
            if (title == fallback) title = LocalAudioText.tag(saved?.optString("title").orEmpty(), title)
            if (artist == "本地音乐") artist = LocalAudioText.tag(saved?.optString("artist").orEmpty(), artist)
            if (album.isBlank()) album = LocalAudioText.tag(saved?.optString("album").orEmpty(), album)
        }
        return MusicTrack(uri.toString(), title, artist, Platform.QQ, cover = uri.toString(),
            playableUri = uri.toString(), duration = duration,
            extra = JSONObject().put("albumName", album).put("lyricUri", lyricUri?.toString().orEmpty()).toString())
    }

    private fun bounded(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            check(out.size() + n <= MAX_LYRIC_BYTES) { "歌词文件过大" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun sidecar(context: Context, uri: Uri, song: MusicTrack): String? {
        val resolver = context.contentResolver
        val known = runCatching { JSONObject(song.extra).optString("lyricUri") }.getOrDefault("")
        if (known.startsWith("content://")) {
            val text = runCatching { resolver.openInputStream(Uri.parse(known))?.use { LocalAudioText.decode(bounded(it)) } }.getOrNull()
            if (!text.isNullOrBlank()) return text
        }
        // When the provider can map the selected document into MediaStore, look up
        // only the matching basename and relative directory in the app-owned downloads.
        return runCatching {
            val media = if (uri.authority == "media") uri else MediaStore.getMediaUri(context, uri) ?: return null
            val location = resolver.query(media, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) to it.getString(1) else null
            } ?: return null
            val lrc = location.first.substringBeforeLast('.') + ".lrc"
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val sibling = resolver.query(collection, arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?",
                arrayOf(lrc, location.second), null)?.use {
                if (it.moveToFirst()) android.content.ContentUris.withAppendedId(collection, it.getLong(0)) else null
            } ?: return null
            resolver.openInputStream(sibling)?.use { LocalAudioText.decode(bounded(it)) }
        }.getOrNull()
    }

    /** SAF supplies a URI, not a path. Stage only bounded files if no sidecar/index is available. */
    private fun embedded(context: Context, uri: Uri): String? = runCatching {
        val resolver = context.contentResolver
        val info = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null)?.use { if (it.moveToFirst()) it.getString(0) to it.getLong(1) else null } ?: return null
        if (info.second !in 1..MAX_EMBEDDED_READ_BYTES) return null
        val ext = info.first.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "ape", "aiff", "aif")) return null
        val stage = File.createTempFile("local-lyric-", ".$ext", context.cacheDir)
        try {
            resolver.openInputStream(uri)?.use { input ->
                stage.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var size = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        size += n
                        check(size <= MAX_EMBEDDED_READ_BYTES)
                        out.write(buffer, 0, n)
                    }
                }
            } ?: return null
            TagOptionSingleton.getInstance().isAndroid = true
            val tag = AudioFileIO.read(stage).tag
            val rich = (tag as? WavTag)?.getID3Tag() ?: tag
            rich?.getFirst(FieldKey.LYRICS)
        } finally { stage.delete() }
    }.getOrNull()

    suspend fun lyrics(context: Context, song: MusicTrack): List<LyricLine> = withContext(Dispatchers.IO) {
        val uri = Uri.parse(song.playableUri)
        // Prefer the user's chosen sibling file, then the richer app-owned metadata.
        val local = sidecar(context, uri, song)
        val stored = cached(context, uri)?.optString("lyrics")
        val rich = stored?.takeIf { it.isNotBlank() } ?: if (local.isNullOrBlank()) embedded(context, uri) else null
        val richLines = rich?.let(LocalAudioText::parse).orEmpty()
        if (richLines.isNotEmpty()) richLines
        else local?.let(LocalAudioText::parse).orEmpty()
    }
}
