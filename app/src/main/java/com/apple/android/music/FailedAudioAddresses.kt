package com.apple.android.music

/** Short, bounded quarantine for a single song/address, not an entire provider. */
internal object FailedAudioAddresses {
    private const val TTL_MS = 120_000L
    private const val LIMIT = 384
    private val invalid = LinkedHashMap<Pair<String, String>, Long>(32, .75f, true)
    @Synchronized fun mark(song: MusicTrack, address: String = song.playableUri) {
        if (!SafeNet.validAudio(address)) return
        val now = android.os.SystemClock.elapsedRealtime()
        invalid.entries.removeAll { it.value <= now }
        invalid[song.libraryKey to address] = now + TTL_MS
        while (invalid.size > LIMIT) invalid.remove(invalid.keys.first())
    }
    @Synchronized fun contains(trackKey: String, address: String): Boolean {
        val key = trackKey to address
        val until = invalid[key] ?: return false
        if (until > android.os.SystemClock.elapsedRealtime()) return true
        invalid.remove(key)
        return false
    }
}
