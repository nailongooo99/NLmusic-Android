package com.apple.android.music

import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

/** LX sends encodeURIComponent(input) across the Java boundary. Hash the original UTF-8. */
internal object LxProtocol {
    fun md5Encoded(encoded: String): String {
        require(encoded.length <= 1_048_576) { "LX MD5 input exceeds limit" }
        val decoded = URLDecoder.decode(encoded, "UTF-8")
        return MessageDigest.getInstance("MD5").digest(decoded.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
    }
    // LX Mobile uses encodeURIComponent for form keys and values.
    fun encodeFormComponent(value: String): String = URLEncoder.encode(value, "UTF-8")
        .replace("+", "%20").replace("%21", "!").replace("%27", "'")
        .replace("%28", "(").replace("%29", ")").replace("%7E", "~")

    fun qqNumericId(value: String): Long? = value.toLongOrNull()?.takeIf { it > 0L }
    fun qqMid(value: String): String? = value.trim().takeIf {
        it.matches(Regex("[A-Za-z0-9]{8,40}")) && it.any(Char::isLetter)
    }
    fun displaySize(bytes: Long): String {
        val units = listOf("B", "KiB", "MiB", "GiB", "TiB")
        if (bytes <= 0) return "0 B"
        var value = bytes.toDouble(); var i = 0
        while (value >= 1024 && i < units.lastIndex) { value /= 1024; i++ }
        return "%.2f %s".format(Locale.ROOT, value, units[i])
    }
}
