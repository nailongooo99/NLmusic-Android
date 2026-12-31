package com.apple.android.music

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * CurrentMusicX/Folia metadata score adapted to NLmusic's millisecond model.
 * This is used ONLY to find lyric metadata, never to authorize or reroute audio.
 * Keep version tags equal and require both title and artist evidence.
 */
internal object LyricRecordingMatch {
    private val versions = listOf("live", "现场", "伴奏", "instrumental", "karaoke",
        "remix", "重制", "remaster", "acoustic", "纯音乐", "demo", "翻唱", "cover", "edit")
    private fun norm(value: String) = Normalizer.normalize(value.take(512), Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[\\p{P}\\p{S}\\s]"), "")
    private fun artistTokens(value: String) = value.split(Regex("(?i)\\s*(?:、|,|，|/|&|\\+|;|；|\\||\\bfeat\\.?\\b|\\bft\\.?\\b)\\s*"))
        .map(::norm).filter(String::isNotBlank).toSet()
    private fun versionTags(title: String, album: String) =
        versions.filter { it in (title + " " + album).lowercase(Locale.ROOT) }.toSet()
    private fun titleKey(value: String) = norm(value.replace(Regex("""[(\[（【]\s*(?:feat|ft|featuring)\.?\s+[^)\]）】]+[)\]）】]""",
        RegexOption.IGNORE_CASE), ""))
    private fun similarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0
        if (a.contains(b) || b.contains(a)) return minOf(a.length, b.length).toDouble() / maxOf(a.length, b.length)
        val x = a.codePoints().toArray().toSet()
        val y = b.codePoints().toArray().toSet()
        return x.intersect(y).size.toDouble() / x.union(y).size
    }
    fun score(title: String, artist: String, album: String, duration: Long,
              candidateTitle: String, candidateArtist: String, candidateAlbum: String, candidateDuration: Long): Int? {
        if (versionTags(title, album) != versionTags(candidateTitle, candidateAlbum)) return null
        val titleMatch = similarity(titleKey(title), titleKey(candidateTitle))
        val a = artistTokens(artist); val b = artistTokens(candidateArtist)
        val artistMatch = if (a.isEmpty() || b.isEmpty()) 0.0 else a.intersect(b).size.toDouble() / maxOf(a.size, b.size)
        if (titleMatch < .85 || artistMatch < .5) return null
        val albumMatch = if (album.isBlank()) 1.0 else similarity(norm(album), norm(candidateAlbum))
        val difference = if (duration > 0 && candidateDuration > 0) abs(duration - candidateDuration) else -1L
        val factor = when {
            difference < 0 -> .9
            difference <= 1000 -> 1.0
            difference <= 3000 -> .95
            difference <= 5000 -> .75
            else -> return null
        }
        // Do not accept a weak identity on an unknown timeline.
        if (difference < 0 && (titleMatch != 1.0 || artistMatch != 1.0 || albumMatch < .9)) return null
        return ((titleMatch * 45 + artistMatch * 25 + albumMatch * 30) * factor)
            .roundToInt().takeIf { it >= 75 }
    }
}
