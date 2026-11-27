package com.apple.android.music

import java.util.Base64
import java.util.Locale

/** Adapted from Pride-lee/lx-music-mobile src/utils/download.ts and src/utils/lrcTools.ts (Apache-2.0). */
internal enum class DownloadQuality(val id: String, val label: String) {
    STANDARD("128k", "标准·128kbps"),
    HIGH("320k", "高品·320kbps"),
    LOSSLESS("flac", "无损·flac"),
    HIRES("flac24bit", "hires·21bit"),
    ATMOS("atmos", "臻品音质"),
    ATMOS_PLUS("atmos_plus", "臻品音质2.0"),
    MASTER("master", "臻品母带");

    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id } ?: HIGH
    }
}

internal data class DownloadPreferences(
    val path: String = DownloadRules.DEFAULT_PATH,
    val quality: DownloadQuality = DownloadQuality.HIGH,
    val template: String = "歌名-歌手",
    val writeTags: Boolean = true,
    val embedPicture: Boolean = true,
    val embedLyrics: Boolean = true,
    val embedTranslation: Boolean = true,
    val embedRomanization: Boolean = true,
    val embedEnhanced: Boolean = true,
)

internal object DownloadRules {
    const val DEFAULT_PATH = "/storage/emulated/0/Download/NLmusic"
    private const val PUBLIC_ROOT = "/storage/emulated/0/Download"
    private val invalid = Regex("""[\\/:*?#"<>|\p{Cntrl}]""")
    private val templateTokens = Regex("""\{(name|singer|album|source|id|quality)\}|歌曲ID|歌名|歌手|专辑|音源|音质""")
    // Both braces must be escaped for Android ICU, unlike java.util.regex on desktop.
    private val extensionSuffix = Regex("""\.(mp3|flac|m4a|aac|ogg|wav|ape)$""", RegexOption.IGNORE_CASE)
    private val reservedName = Regex("""^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)""", RegexOption.IGNORE_CASE)
    private val aliases = mapOf("歌名" to "name", "歌手" to "singer", "专辑" to "album",
        "音源" to "source", "歌曲ID" to "id", "音质" to "quality")
    private val audioExtensions = setOf("mp3", "flac", "m4a", "aac", "ogg", "wav", "ape")
    private val mimeExtensions = mapOf("audio/mpeg" to "mp3", "audio/mp3" to "mp3",
        "audio/flac" to "flac", "audio/x-flac" to "flac", "audio/mp4" to "m4a",
        "audio/x-m4a" to "m4a", "audio/aac" to "aac", "audio/ogg" to "ogg",
        "application/ogg" to "ogg", "audio/wav" to "wav", "audio/x-wav" to "wav",
        "audio/ape" to "ape", "audio/x-ape" to "ape")

    // Android 13+ MediaStore.Downloads accepts public Download and its descendants only.
    // Do not attempt broad filesystem access or silently redirect an unsupported path.
    fun normalizedPath(input: String): String? {
        val path = input.trim().trimEnd('/').let { if (it.startsWith("storage/")) "/$it" else it }
        if (path == PUBLIC_ROOT) return PUBLIC_ROOT
        if (!path.startsWith("$PUBLIC_ROOT/")) return null
        val segments = path.removePrefix("$PUBLIC_ROOT/").split('/')
        if (segments.any { it.isBlank() || it == "." || it == ".." || invalid.containsMatchIn(it) ||
                it.trim() != it || it.startsWith('.') || it.toByteArray(Charsets.UTF_8).size > 180 }) return null
        return path.takeIf { it.length <= 512 }
    }
    fun relativePath(path: String): String =
        requireNotNull(normalizedPath(path)) { "请选择 Download 目录下的合法路径" }
            .removePrefix("/storage/emulated/0/") + "/"

    fun validTemplate(template: String): Boolean = template.isNotBlank() && template.length <= 160 &&
        ("歌名" in template || "{name}" in template) && !invalid.containsMatchIn(template) &&
        !extensionSuffix.containsMatchIn(template.trim()) &&
        templateTokens.replace(template, "").none { it == '{' || it == '}' }

    fun fileBase(template: String, title: String, artist: String, album: String,
                 source: String, id: String, quality: String): String {
        val values = mapOf("name" to title, "singer" to artist.ifBlank { "未知歌手" },
            "album" to album.ifBlank { "未知专辑" }, "source" to source, "id" to id, "quality" to quality)
        val expanded = templateTokens.replace(template) { token ->
            values[token.groupValues[1].ifEmpty { aliases[token.value].orEmpty() }].orEmpty()
        }.replace(invalid, "").trim { it.isWhitespace() || it == '.' }
        var offset = 0
        var size = 0
        val safe = buildString {
            while (offset < expanded.length) {
                val count = Character.charCount(Character.codePointAt(expanded, offset))
                val char = expanded.substring(offset, offset + count)
                val bytes = char.toByteArray(Charsets.UTF_8).size
                if (size + bytes > 180) break
                append(char)
                size += bytes
                offset += count
            }
        }.trimEnd { it.isWhitespace() || it == '.' }.ifBlank { "music" }
        return if (reservedName.containsMatchIn(safe)) "_$safe" else safe
    }
    fun extension(url: String, quality: String, contentType: String): String {
        mimeExtensions[contentType.substringBefore(';').trim().lowercase(Locale.ROOT)]?.let { return it }
        val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase(Locale.ROOT)
        return if (ext in audioExtensions) ext else if (quality in setOf("128k", "192k", "320k")) "mp3" else "flac"
    }
    fun mime(ext: String): String = when (ext) {
        "mp3" -> "audio/mpeg"; "flac" -> "audio/flac"; "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"; "ogg" -> "audio/ogg"; "wav" -> "audio/wav"; "ape" -> "audio/x-ape"
        else -> error("不支持的音频格式")
    }
    fun badType(contentType: String): Boolean {
        val mime = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
        return mime.startsWith("text/") || mime.startsWith("image/") || mime in
            setOf("application/json", "application/xml", "application/xhtml+xml",
                "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/x-mpegurl")
    }
    fun contentLength(range: String?, length: String?): Long? =
        (range?.substringAfterLast('/')?.toLongOrNull() ?: length?.toLongOrNull())?.takeIf { it > 0 }

    /** Refuse error pages/playlist documents, even if the response was mislabeled audio. */
    fun detectedExtension(bytes: ByteArray): String? {
        fun starts(text: String, offset: Int = 0) = bytes.size >= offset + text.length &&
            text.indices.all { (bytes[offset + it].toInt() and 255) == text[it].code }
        if (starts("fLaC")) return "flac"
        if (starts("OggS")) return "ogg"
        if (starts("RIFF") && starts("WAVE", 8)) return "wav"
        if (starts("MAC ")) return "ape"
        if (starts("ftyp", 4)) return "m4a"
        if (starts("ID3")) return "mp3"
        if (bytes.size >= 2 && (bytes[0].toInt() and 255) == 255) {
            val second = bytes[1].toInt() and 255
            if ((second and 0xf6) == 0xf0) return "aac"
            if ((second and 0xe0) == 0xe0 && (second and 0x06) != 0) return "mp3"
        }
        return null
    }

    /** LX's AWLRC container: base LRC, aligned translation/romanization and relative word times. */
    fun lyrics(lines: List<LyricLine>, settings: DownloadPreferences): String {
        val sorted = lines.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
        if (sorted.isEmpty()) return ""
        fun stamp(ms: Long): String {
            val t = ms.coerceAtLeast(0)
            return String.format(Locale.ROOT, "[%02d:%02d.%03d]", t / 60000, t / 1000 % 60, t % 1000)
        }
        fun clean(s: String) = s.replace('\r', ' ').replace('\n', ' ')
        val lrc = sorted.joinToString("\n") { stamp(it.startMs) + clean(it.text) }
        val tlrc = if (settings.embedTranslation) sorted.filter { it.translation.isNotBlank() }
            .joinToString("\n") { stamp(it.startMs) + clean(it.translation) } else ""
        val rlrc = if (settings.embedRomanization) sorted.filter { it.romanization.isNotBlank() }
            .joinToString("\n") { stamp(it.startMs) + clean(it.romanization) } else ""
        val enhanced = if (settings.embedEnhanced && sorted.any { it.hasTimedWords }) sorted.joinToString("\n") { line ->
            stamp(line.startMs) + if (line.hasTimedWords) line.words.joinToString("") { word ->
                "<${word.startMs - line.startMs},${word.durationMs.coerceAtLeast(0)}>${clean(word.text)}"
            } else clean(line.text)
        } else ""
        val result = mutableListOf(lrc)
        if (tlrc.isNotBlank()) result += tlrc
        if (rlrc.isNotBlank()) result += rlrc
        if (settings.embedEnhanced && (tlrc.isNotBlank() || rlrc.isNotBlank() || enhanced.isNotBlank())) {
            val fields = listOf("lrc" to lrc, "tlrc" to tlrc, "rlrc" to rlrc, "awlrc" to enhanced)
                .filter { it.second.isNotBlank() }.joinToString(",") {
                    "${it.first}:${Base64.getEncoder().encodeToString(it.second.toByteArray(Charsets.UTF_8))}"
                }
            result += "[awlrc:$fields]"
        }
        return result.joinToString("\n\n")
    }
}
