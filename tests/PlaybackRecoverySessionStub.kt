package com.apple.android.music

/** Standalone test-only types: production tests use the real MusicTrack/Platform objects. */
internal enum class StubPlatform(val key: String) { QQ("tx"), NETEASE("wy") }
internal data class MusicTrack(val id: String, val platform: StubPlatform)
