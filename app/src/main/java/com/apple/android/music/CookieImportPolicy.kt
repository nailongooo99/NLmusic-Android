package com.apple.android.music

internal object CookieImportPolicy {
    /** Normalize aliases actually used by QQ Music's authenticated account adapter. */
    fun qq(raw: String): String {
        require(raw.length in 1..40_000 && raw.none { it.isISOControl() })
        val values = raw.removePrefix("Cookie:").trim().split(';').mapNotNull { pair ->
            val name = pair.substringBefore('=').trim()
            val value = pair.substringAfter('=', "").trim()
            if (name.matches(Regex("[A-Za-z0-9_-]{1,64}")) && value.isNotBlank()) name to value else null
        }.toMap()
        val uin = (values["uin"] ?: values["qqmusic_uin"] ?: values["musicid"]).orEmpty()
            .removePrefix("o").trimStart('0')
        val key = (values["musickey"] ?: values["qm_keyst"] ?: values["qqmusic_key"]).orEmpty()
        require(uin.matches(Regex("[0-9]{1,25}")) && key.isNotBlank())
        val type = values["music_login_type"] ?: values["tmeLoginType"] ?: "2"
        require(type.toIntOrNull() != null)
        return linkedMapOf("uin" to uin, "musickey" to key, "music_login_type" to type).apply {
            listOf("wxuin", "wxopenid", "encryptUin").forEach { name ->
                values[name]?.let { put(name, it) }
            }
        }.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}
