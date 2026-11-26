package com.apple.android.music
import java.io.InputStream
import java.net.URI
object SafeNet {
    // Minimal test substitute for SafeNet.validHttps. In the app the real URL
    // validation comes from UpdateManager.kt and is checked independently.
    fun validHttps(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme == "https" && !uri.host.isNullOrBlank() &&
            uri.host != "localhost" && !uri.host.endsWith(".local") &&
            uri.userInfo == null && value.length < 4096
    }.getOrDefault(false)
}
object InteractionNetworkGate {
    suspend fun awaitIdle() {}
    fun readLimited(source: InputStream, cap: Int): ByteArray = source.readNBytes(cap + 1)
}
