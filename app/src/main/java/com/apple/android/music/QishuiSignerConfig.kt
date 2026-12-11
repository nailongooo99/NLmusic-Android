package com.apple.android.music

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** User-authorized service configuration. Never serialize it to logs or backups. */
internal class QishuiSignerConfig(
    val endpoint: String,
    val token: String,
    val ownerId: String,
    val deviceId: String
) {
    companion object {
        // myMusic/SodaM public client defaults. The NLmusic distributor confirms
        // that the service operator authorizes reuse in this distribution.
        // This is an APK-distributable client credential, not a confidential server key.
        const val PUBLIC_ENDPOINT = "http://103.236.75.83:8899/sign"
        private const val REFERENCE_PUBLIC_CLIENT_TOKEN = "b356ad402bc31ee9e5a99cfdbf41eaa39961a562251c3359"

        fun normalizeEndpoint(raw: String): String? {
            val value = raw.trim().ifBlank { PUBLIC_ENDPOINT }
            if (value.length > 2048) return null
            val url = value.toHttpUrlOrNull() ?: return null
            if (url.username.isNotEmpty() || url.password.isNotEmpty() ||
                url.fragment != null || url.query != null) return null
            val normalized = if (url.encodedPath == "/")
                url.newBuilder().encodedPath("/sign").build() else url
            // Cleartext is confined to the explicitly selected reference service.
            if (!normalized.isHttps && normalized.toString() != PUBLIC_ENDPOINT) return null
            if (normalized.isHttps && !SafeNet.validHttps(normalized.toString())) return null
            return normalized.toString()
        }

        fun bundledPublicToken(endpoint: String): String =
            BuildConfig.SODAM_PUBLIC_CLIENT_TOKEN.ifBlank { REFERENCE_PUBLIC_CLIENT_TOKEN }.takeIf {
                QishuiSignerPolicy.canUseBundledCredential(endpoint, PUBLIC_ENDPOINT, it)
            }.orEmpty()

        fun validToken(token: String): Boolean =
            QishuiSignerPolicy.visibleAscii(token, 2048)

        fun validDevice(id: String): Boolean = QishuiSignerPolicy.validDevice(id)
    }
}

/** Atomically binds a consented configuration to the currently verified account cookie. */
internal class QishuiSignerSession(val cookie: String, val config: QishuiSignerConfig) {
    @Volatile var deviceId: String = config.deviceId
        internal set
    @Volatile internal var signerIdentityResolved: Boolean = false
}
