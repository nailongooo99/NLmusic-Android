package com.apple.android.music

import java.util.Locale
import java.io.IOException

/** A small transport guard for the existing LX/Media3 playback chain.
 * CDNs often return a successful HTTP status with a login or error document.
 * A genuine audio response is still decoded by Media3, not guessed from its filename. */
internal object MediaResponsePolicy {
    fun isErrorType(contentType: String?): Boolean {
        val mime = contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        return mime == "text/html" || mime == "application/xhtml+xml" ||
            mime == "application/json" || mime == "text/json" || mime.endsWith("+json")
    }

    fun shouldInspectPrefix(contentType: String?, range: String?): Boolean {
        if (!range.isNullOrBlank() && !range.startsWith("bytes=0-")) return false
        val mime = contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        return mime.isBlank() || mime in setOf("text/plain", "application/octet-stream", "binary/octet-stream")
    }

    fun isErrorPrefix(prefix: String): Boolean {
        val start = prefix.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return start.startsWith("<!doctype html", ignoreCase = true) ||
            start.startsWith("<html", ignoreCase = true) ||
            start.startsWith("<?xml", ignoreCase = true) && start.contains("<Error", ignoreCase = true) ||
            start.startsWith("{") && (start.contains("\"error\"") || start.contains("\"code\"") ||
                start.contains("\"message\"") || start.contains("\"status\""))
    }

    /** Only provider-owned destinations receive the provider's normal website referer. */
    fun referer(platform: Platform?, host: String): String? {
        val domain = host.lowercase(Locale.ROOT)
        if (platform == Platform.BILIBILI && (domain == "bilivideo.com" || domain.endsWith(".bilivideo.com") || domain == "bilivideo.cn" || domain.endsWith(".bilivideo.cn") || domain == "bilibili.com" || domain.endsWith(".bilibili.com") || domain.endsWith(".hdslb.com") || domain.endsWith(".akamaized.net") || domain.endsWith(".akamaihd.net"))) return "https://www.bilibili.com/"
        return if (platform == Platform.QQ && (domain == "qq.com" || domain.endsWith(".qq.com")))
            "https://y.qq.com/portal/player.html" else null
    }
}

internal class NonAudioResponseException : IOException("音源返回登录、授权或错误页面，而不是音频")
