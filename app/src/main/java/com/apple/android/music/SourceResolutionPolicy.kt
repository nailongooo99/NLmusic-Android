package com.apple.android.music

/** Bounded source resolution budgets; these are wall-clock limits, not UI refresh rates. */
internal object SourceResolutionPolicy {
    const val INDEX_MS = 10_000L
    const val SCRIPT_MS = 12_000L
    const val INIT_MS = 10_000L
    const val URL_MS = 18_000L
    const val SOURCE_MS = 30_000L
    const val MEDIA_MS = 12_000L
    const val HTTP_ACTIVE = 6
    const val HTTP_PENDING_PER_SLOT = 32
    const val GROUP_MS = 75_000L // bounded group including queue time
    const val LOOKUP_MS = 150_000L // at most two bounded source groups
    const val PLAYBACK_MS = 165_000L
    const val SCRIPT_TTL_MS = 60_000L
    const val MAX_SCRIPT_BYTES = 1024 * 1024

    fun normalizedQuality(raw: String): String = raw.trim().lowercase(java.util.Locale.ROOT)

    fun offeredQuality(request: String, offered: Set<String>): String? {
        val quality = normalizedQuality(request)
        if (quality in offered) return quality
        // Preserve the provider's declared wire alias, never promote to another tier.
        val canonical = AudioQualityPolicy.normalize(quality)
        return offered.firstOrNull { AudioQualityPolicy.normalize(it) == canonical }
    }

    fun safeDiagnostic(raw: String?): String {
        return RuntimeLogText.clean(raw.orEmpty()).take(500).ifBlank { "未知错误" }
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
