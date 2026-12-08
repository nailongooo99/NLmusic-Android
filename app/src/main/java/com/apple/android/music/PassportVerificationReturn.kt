package com.apple.android.music

/** In-memory only. Deliberately not a data class (no credential-bearing toString). */
internal class PassportVerificationReturn(
    val id: String,
    val approved: Boolean,
    val pollCookies: String = "",
)
