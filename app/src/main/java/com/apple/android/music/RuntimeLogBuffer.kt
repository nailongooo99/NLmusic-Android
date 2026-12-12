package com.apple.android.music

/** Bounded history, independent from Compose and Android I/O. */
internal class RuntimeLogBuffer(private val capacity: Int = 1000) {
    init { require(capacity > 0) }
    private val rows = java.util.ArrayDeque<String>()
    @Synchronized fun append(row: String) {
        while (rows.size >= capacity) rows.removeFirst()
        rows.addLast(row)
    }
    @Synchronized fun restore(previous: List<String>) {
        val merged = (previous + rows.toList()).distinct().sorted().takeLast(capacity)
        rows.clear()
        rows.addAll(merged)
    }
    @Synchronized fun clear() = rows.clear()
    @Synchronized fun snapshot(): List<String> = rows.toList()
}

/** Never pass credentials, payloads, script text or full URLs to the logger. */
internal object RuntimeLogText {
    private val url = Regex("""(?i)(?:https?://|content://|file://)[^\s<>"']+""")
    private val credentials = Regex("""(?i)["']?(cookie|set-cookie|authorization|bearer|sessionid(?:_ss)?|sid_guard|sid_tt|uid_tt(?:_ss)?|odin_tt|token|password|passwd|secret|api[_-]?key|access[_-]?key|signature|x-gnarly|x-bogus|vkey|p_skey|skey|uin|openid|refresh[_-]?token)["']?\s*[:=]\s*[^,\r\n;]+""")
    private val authHeader = Regex("""(?i)["']?(cookie|set-cookie|authorization)["']?\s*[:=]\s*[^\r\n]+""")
    private val bearer = Regex("""(?i)bearer\s+[A-Za-z0-9._~+/-]+=*""")
    private val longValue = Regex("""[A-Za-z0-9_+/\-=]{40,}""")
    fun clean(value: String): String = longValue.replace(
        bearer.replace(credentials.replace(authHeader.replace(url.replace(value.take(8192), "[链接已隐藏]")) {
            "${it.groupValues[1]}=[已隐藏]"
        }) {
            "${it.groupValues[1]}=[已隐藏]"
        }, "Bearer [已隐藏]"), "[长值已隐藏]")
        .replace(Regex("""[\p{Cc}\p{Cf}]"""), " ").take(8192)
}
