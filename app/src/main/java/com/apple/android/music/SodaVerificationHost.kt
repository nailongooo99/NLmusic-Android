package com.apple.android.music

import android.content.Context
import android.webkit.WebResourceResponse
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/**
 * Adapter for the authorized myMusic verification host and its bundled assets.
 * The official component renders the challenge; neither this adapter nor its
 * bridge can grant a logged-in account. The original QR poll and /me still must pass.
 */
internal object SodaVerificationHost {
    const val ORIGIN = PassportVerificationPolicy.SDK_DOCUMENT
    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "SodaMusic/3.2.1 Chrome/136.0.7103.59 Electron/36.4.0 Safari/537.36"
    private const val DIR = "soda/security"
    private val localScripts = setOf("react.js", "react-dom.js", "sdk-glue.js")

    private fun allowedDecision(value: JSONObject): Boolean {
        if (value.toString().length > 49152) return false
        // verify_center initially may not contain the final script address.
        val raw = value.opt("url")
        val address = when (raw) {
            is JSONObject -> {
                val host = raw.optString("host").removePrefix("https://")
                val path = raw.optString("path")
                if (host.isBlank() || host.any { it in "/@?#" } ||
                    !path.startsWith("/")) return false
                "https://$host$path"
            }
            is String -> raw.trim()
            else -> ""
        }
        if (address.isBlank()) return value.optString("verify_from") == "verify_center"
        val resolved = ORIGIN.toHttpUrlOrNull()?.resolve(address) ?: return false
        return PassportVerificationPolicy.resource(resolved.toString())
    }

    internal fun decision(root: JSONObject, data: JSONObject): JSONObject? {
        // Preserve the server's full decision and, if the response nests it,
        // carry forward the surrounding fields rather than inventing a decision.
        for (envelope in listOf(data, root)) {
            val nested = envelope.optJSONObject("decision")
            if (nested != null) {
                val merged = JSONObject(envelope.toString())
                nested.keys().forEach { key -> merged.put(key, nested.opt(key)) }
                if (allowedDecision(merged)) return merged
            }
            if (allowedDecision(envelope)) return JSONObject(envelope.toString())
        }
        return null
    }

    internal fun validEnvelope(decision: String, params: String): Boolean {
        if (decision.length !in 2..49152 || params.length !in 2..16384) return false
        return try {
            allowedDecision(JSONObject(decision)) && JSONObject(params).length() > 0
        } catch (_: Exception) { false }
    }

    fun html(context: Context): String {
        val original = context.assets.open("$DIR/soda_verify.html")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        // The original SDK files remain byte-identical. Apply the host policy only
        // to the transient HTML document, including requests after redirects.
        val official = "https://qishui.com https://*.qishui.com https://zijieapi.com " +
            "https://*.zijieapi.com https://*.yhgfb-cn-static.com https://*.bytetos.com " +
            "https://*.bytegoofy.com https://*.bytegecko.com"
        val csp = "default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval' $official; " +
            "connect-src 'self' $official; frame-src 'self' $official; " +
            "style-src 'self' 'unsafe-inline' $official; img-src 'self' data: blob: $official; " +
            "font-src 'self' data: $official; media-src 'self' blob: $official; " +
            "worker-src 'self' blob:; object-src 'none'; base-uri 'self'; form-action 'self' $official"
        return original.replaceFirst("<head>", "<head><meta http-equiv=\"Content-Security-Policy\" content=\"$csp\">")
    }

    fun documentResponse(bytes: ByteArray): WebResourceResponse =
        WebResourceResponse("text/html", "UTF-8", 200, "OK",
            mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"),
            java.io.ByteArrayInputStream(bytes))

    fun localAsset(context: Context, raw: String): WebResourceResponse? {
        if (!PassportVerificationPolicy.resource(raw)) return null
        val uri = raw.toHttpUrlOrNull() ?: return null
        val name = uri.pathSegments.lastOrNull() ?: return null
        val local = when {
            name == "bdms.js" -> name
            uri.host == "api.qishui.com" && name in localScripts -> name
            else -> return null
        }
        return runCatching {
            WebResourceResponse("text/javascript", "UTF-8", context.assets.open("$DIR/$local"))
        }.getOrNull()
    }
}
