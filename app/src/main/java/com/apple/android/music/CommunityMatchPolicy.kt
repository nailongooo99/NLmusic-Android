package com.apple.android.music

import java.util.Locale
import kotlin.math.abs

/** Conservative recording matching for public metadata, never for authorization or audio URLs. */
internal object CommunityMatchPolicy {
    private fun norm(value: String) = value.lowercase(Locale.ROOT)
        .replace(Regex("[\\s\\p{Punct}，。！？…·・、：；“”‘’（）【】《》〈〉—]+"), "")
    private fun artists(value: String) = value
        .split(Regex("(?i)\\s*(?:、|,|，|/|&|\\+|;|；|\\||\\bfeat\\.?\\b|\\bft\\.?\\b)\\s*"))
        .map(::norm).filter(String::isNotBlank).distinct().sorted()
    private val versions = listOf("live", "现场", "伴奏", "instrumental", "karaoke", "remix",
        "重制", "remaster", "acoustic", "纯音乐", "demo", "翻唱")
    private fun tags(title: String, album: String) =
        versions.filter { it in (title + " " + album).lowercase(Locale.ROOT) }.toSet()

    /** Lower is better; a null score means wrong version or insufficient identity information. */
    fun score(title: String, artist: String, album: String, duration: Long,
              otherTitle: String, otherArtist: String, otherAlbum: String, otherDuration: Long): Long? {
        val titleKey = norm(title)
        val artistKey = artists(artist)
        if (titleKey.isBlank() || artistKey.isEmpty() || titleKey != norm(otherTitle) ||
            artistKey != artists(otherArtist)) return null
        if (duration <= 0 || otherDuration <= 0 || duration > 86_400_000L || otherDuration > 86_400_000L) return null
        val gap = abs(duration - otherDuration)
        if (gap > maxOf(2500L, (duration * .03).toLong())) return null
        if (tags(title, album) != tags(otherTitle, otherAlbum)) return null
        val albumPenalty = if (album.isNotBlank() && otherAlbum.isNotBlank() &&
            norm(album) != norm(otherAlbum)) 10_000L else 0L
        return gap + albumPenalty
    }
}
