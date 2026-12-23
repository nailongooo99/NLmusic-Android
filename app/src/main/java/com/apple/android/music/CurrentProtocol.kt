package com.apple.android.music

import java.util.Locale

/** Small pure protocol policy, independently testable and shared by playback/reporting. */
internal object CurrentProtocol {
    private val hash = Regex("[a-fA-F0-9]{32}")
    private val record = Regex("[a-fA-F0-9]{32}-[1-9][0-9]{0,14}")
    private val audio = Regex("[1-9][0-9]{0,14}")
    fun kugouId(rawHash: String, albumAudioId: String, fallback: String): String? {
        val h = rawHash.trim().takeIf(hash::matches)?.lowercase(Locale.ROOT)
        val a = albumAudioId.trim().takeIf(audio::matches)
        if (h != null) return if (a != null) "$h-$a" else h
        val id = fallback.trim()
        return when {
            record.matches(id) || hash.matches(id) -> id.lowercase(Locale.ROOT)
            a != null -> a
            audio.matches(id) -> id
            else -> null
        }
    }
    fun kugouLevel(quality: String) = when (quality.lowercase(Locale.ROOT)) {
        "128k", "standard" -> "standard"
        "320k", "exhigh" -> "exhigh"
        "flac", "lossless" -> "lossless"
        else -> "auto"
    }
    fun platform(key: String) = when (key) {
        "wy" -> "netease"; "tx" -> "qqmusic"; "kg" -> "kugou"; "qs" -> "qishui"
        "bili" -> "bilibili"; "kw" -> "kuwo"; "mg" -> "migu"; else -> "other"
    }
}
