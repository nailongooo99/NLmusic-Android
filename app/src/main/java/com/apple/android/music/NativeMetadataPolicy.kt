package com.apple.android.music

/** Separate LX, myMusic and canonical library identifiers; never substitute a numeric
 * audio ID for a Kugou file hash or a Migu song ID for its content ID. */
internal data class NativeTrackIds(val libraryId: String, val songMid: String, val hash: String,
    val audioId: String, val contentId: String, val copyrightId: String, val albumAudioId: String) {
    val kugouHash: String? get() = hash.takeIf { it.matches(Regex("[0-9a-fA-F]{32}")) }
        ?: libraryId.takeIf { it.matches(Regex("[0-9a-fA-F]{32}")) }
    val kugouAudioId: String? get() = audioId.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        ?: libraryId.takeIf { it.isNotEmpty() && it.all(Char::isDigit) && it.length < 32 }
    val miguContentId: String? get() = contentId.takeIf { it.isNotBlank() }
    fun miguNativeId(resourceType: String, formatType: String): String? =
        miguContentId?.takeIf { '|' !in it && resourceType.matches(Regex("[0-9]+")) &&
            formatType.matches(Regex("[A-Z0-9]+")) }?.let { "$it|$resourceType|$formatType" }
}
internal fun formatPlayCount(value: Long): String = when {
    value >= 100_000_000 -> String.format(java.util.Locale.ROOT, "%.1f亿", value / 100_000_000.0)
    value >= 10_000 -> String.format(java.util.Locale.ROOT, "%.1f万", value / 10_000.0)
    else -> value.toString()
}
