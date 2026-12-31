package com.apple.android.music

/** Short, bounded isolation. Transient network/decoder errors never blacklist a source. */
internal object FailedAudioAddresses {
    enum class Kind(val ttlMs: Long) { TEMP_NETWORK(15_000L), INVALID_MEDIA(120_000L), AUTH(30_000L), FORMAT(120_000L), UNKNOWN(45_000L) }
    private data class Key(val trackKey: String, val address: String, val network: Long, val account: Long)
    private const val LIMIT = 384
    private val invalid = LinkedHashMap<Key, Long>(32, .75f, true)
    private fun key(trackKey: String, address: String) = Key(trackKey, address, SourceNetworkEpoch.current(), MusicAccountVault.sessionRevision)
    @Synchronized fun mark(song: MusicTrack, address: String = song.playableUri, kind: Kind = Kind.UNKNOWN) {
        if (!SafeNet.validAudio(address)) return
        val now = android.os.SystemClock.elapsedRealtime()
        invalid.entries.removeAll { it.value <= now }
        invalid[key(song.libraryKey, address)] = now + kind.ttlMs
        while (invalid.size > LIMIT) invalid.remove(invalid.keys.first())
    }
    @Synchronized fun clear() { invalid.clear() }
    @Synchronized fun contains(trackKey: String, address: String): Boolean {
        val k = key(trackKey, address)
        val until = invalid[k] ?: return false
        if (until > android.os.SystemClock.elapsedRealtime()) return true
        invalid.remove(k)
        return false
    }
}
