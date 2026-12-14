package com.apple.android.music

/** Session fingerprints separate private recommendations without retaining the
 * plaintext credential in feed keys or relying on a collision-prone Int hash. */
internal fun accountScopeKey(cookie: String?): String = cookie?.let {
    java.security.MessageDigest.getInstance("SHA-256")
        .digest(it.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 255) }
} ?: "anonymous"
