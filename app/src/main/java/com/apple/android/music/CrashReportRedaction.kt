package com.apple.android.music

/** Never export URLs, credential-like values, raw requests or unbounded messages. */
internal object CrashReportRedaction {
    private val url = Regex("(?i)(?:https?://|content://|file://)[^\\s\\]<>]+")
    private val secret = Regex("(?i)(cookie|set-cookie|authorization|bearer|sessionid(?:_ss)?|sid_guard|sid_tt|uid_tt(?:_ss)?|odin_tt|token|password|passwd|secret|api[_-]?key|access[_-]?key|signature|x-gnarly|x-bogus)\\s*[:=]\\s*[^\\r\\n]+")
    private val bearer = Regex("(?i)bearer\\s+[A-Za-z0-9._~+/-]+=*")
    fun clean(raw: String): String = bearer.replace(secret.replace(url.replace(raw.take(200_000), "[链接已隐藏]")) { "${it.groupValues[1]}=[已隐藏]" }, "Bearer [已隐藏]").take(160_000)
}
