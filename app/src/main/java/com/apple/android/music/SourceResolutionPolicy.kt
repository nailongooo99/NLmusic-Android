package com.apple.android.music

/** Bounded source resolution budgets; these are wall-clock limits, not UI refresh rates. */
internal object SourceResolutionPolicy {
    const val INDEX_MS = 16_000L
    const val SCRIPT_MS = 18_000L
    const val INIT_MS = 15_000L
    const val URL_MS = 20_000L
    const val SOURCE_MS = 55_000L
    const val GROUP_MS = 72_000L
    const val LOOKUP_MS = 150_000L // two source groups + scheduling headroom
    const val PLAYBACK_MS = 210_000L
    const val SCRIPT_TTL_MS = 60_000L
    const val MAX_SCRIPT_BYTES = 1024 * 1024

    fun normalizedQuality(raw: String): String = raw.trim().lowercase(java.util.Locale.ROOT)

    fun offeredQuality(request: String, offered: Set<String>): String? {
        val quality = normalizedQuality(request)
        if (quality in offered) return quality
        // LX hosts often expose this exact alias. Never promote 128k/320k to a higher tier.
        if (quality == "flac24bit" && "hires" in offered) return "hires"
        return null
    }

    fun safeDiagnostic(raw: String?): String {
        return raw.orEmpty()
            .replace(Regex("(?i)https?://[^\\s]+"), "[URL]")
            .replace(Regex("(?i)(authorization|cookie|token|password|signature)\\s*[:=]\\s*[^\\s,;]+"), "$1=[已隐藏]")
            .replace(Regex("[\\r\\n\\t]+"), " ").take(140).ifBlank { "未知错误" }
    }

    fun scriptBody(text: String): String {
        val body = text.removePrefix("\uFEFF")
        val head = body.trimStart().take(512).lowercase(java.util.Locale.ROOT)
        require(head.isNotBlank()) { "音源脚本为空" }
        require(!head.startsWith("<!doctype") && !head.startsWith("<html") &&
            !head.startsWith("<head") && !head.startsWith("<body") &&
            !head.startsWith("<?xml")) { "音源地址返回网页而非 JavaScript" }
        return body
    }
}
