package com.apple.android.music

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

/** Accept valid LX HTTP(S) URL forms without rewriting signed paths or weakening
 * the source transport's optional connection-time DNS protection. */
internal object SourceUrlPolicy {
    fun normalize(raw: String): String? {
        val clean = raw.trim().removePrefix("\uFEFF").trim()
        val value = if (clean.startsWith("//")) "https:$clean" else clean
        if (value.length !in 1..8192 || value.any { it.isISOControl() || it == '\\' }) return null
        if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) return null
        val authority = value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in authority || authority.isBlank()) return null
        val rawHost = authority.substringBefore(':')
        if (!authority.startsWith("[") && rawHost.matches(Regex("[0-9.]+")) &&
            (rawHost.endsWith('.') || rawHost.split('.').any { it.length > 1 && it.startsWith('0') })) return null
        val parsed = value.toHttpUrlOrNull() ?: return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        val host = parsed.host.trimEnd('.').lowercase(java.util.Locale.ROOT)
        if (host.isBlank() || host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host.endsWith(".home.arpa")) return null
        // Permit canonical PUBLIC literals only; reject shorthand/decimal/octal IPv4.
        if (host.contains(':') || host.matches(Regex("[0-9.]+"))) {
            if (!host.contains(':')) {
                val octets = host.split('.')
                if (octets.size != 4 || octets.any { (it.toIntOrNull() ?: -1) !in 0..255 ||
                        (it.length > 1 && it.startsWith('0')) }) return null
            }
            val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return null
            if (!SourceAddressPolicy.allowed(address, false)) return null
        } else if (!host.contains('.') || host.split('.').all { it.matches(Regex("(?i)(?:0x[0-9a-f]+|[0-9]+)")) }) return null
        return value
    }
}
