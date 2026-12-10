package com.apple.android.music

import android.content.Context
import android.content.Intent
import android.os.ResultReceiver
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** Memory-only handoff to the non-exported verification Activity; never a saved Compose state. */
internal class PassportVerificationRequest private constructor(
    val id: String,
    private val url: String,
    private val seedUrls: ArrayList<String>,
    private val cookies: ArrayList<String>,
    private val deadline: Long,
    private val sdkDecision: String? = null,
    private val sdkGeneralParams: String? = null,
) {
    val usesSdk: Boolean get() = sdkDecision != null
    fun intent(context: Context, settings: Preferences, receiver: ResultReceiver): Intent =
        Intent(context, PassportVerificationActivity::class.java)
            .putExtra("attempt", id)
            .putExtra("url", url)
            .putStringArrayListExtra("cookies", ArrayList(cookies))
            .putStringArrayListExtra("seed_urls", ArrayList(seedUrls))
            .putExtra("deadline_elapsed", deadline)
            .putExtra("sdk_decision", sdkDecision)
            .putExtra("sdk_general_params", sdkGeneralParams)
            .putExtra("verification_receiver", receiver)
            .putExtra("style", settings.uiStyle)
            .putExtra("appearance", settings.theme)
            .putExtra("themeColor", settings.themeColor)
            .putExtra("monet", settings.monetEnabled)
            .putExtra("wallpaper", settings.monetWallpaper)
            .putExtra("accent", settings.customAccent)

    companion object {
        /** Only fields that explicitly identify a hosted page. Coda's decision.url can be
         * a JavaScript SDK resource, so it must not be treated as an HTML login page. */
        fun page(root: JSONObject, data: JSONObject): String? {
            val envelopes = listOf(data, root, data.optJSONObject("decision"),
                root.optJSONObject("decision")).filterNotNull()
            for (objectValue in envelopes) {
                for (name in listOf("verify_url", "verification_url")) {
                    val raw = objectValue.opt(name)
                    val address = when (raw) {
                        is String -> raw.trim()
                        is JSONObject -> {
                            val host = raw.optString("host").removePrefix("https://")
                            val path = raw.optString("path")
                            if (host.isBlank() || host.any { it in "/@?#" } ||
                                !path.startsWith("/")) continue
                            "https://$host$path"
                        }
                        else -> continue
                    }
                    PassportVerificationPolicy.page(address)?.let { return it }
                }
            }
            return null
        }

        // myMusic passes the service's complete decision to the SDK, including
        // verify_center decisions that must be expanded by the official component.
        fun createSdk(id: String, root: JSONObject, data: JSONObject,
                      generalParams: Map<String, String>, jar: List<Cookie>,
                      deadline: Long): PassportVerificationRequest? {
            val decision = SodaVerificationHost.decision(root, data) ?: return null
            val params = JSONObject(generalParams).toString()
            if (params.length > 16384) return null
            return create(id, SodaVerificationHost.ORIGIN, jar, deadline,
                decision.toString(), params)
        }

        fun create(id: String, url: String, jar: List<Cookie>, deadline: Long,
                   sdkDecision: String? = null, sdkGeneralParams: String? = null): PassportVerificationRequest? {
            val safe = PassportVerificationPolicy.page(url) ?: return null
            if ((sdkDecision == null) != (sdkGeneralParams == null)) return null
            if (sdkDecision != null && (safe != SodaVerificationHost.ORIGIN ||
                !SodaVerificationHost.validEnvelope(sdkDecision, sdkGeneralParams.orEmpty()))) return null
            if (deadline <= android.os.SystemClock.elapsedRealtime()) return null
            val now = System.currentTimeMillis()
            val entries = linkedMapOf<Triple<String, String, String>, Pair<String, String>>()
            // Preserve scope. SDK mode may seed cookies issued within this fresh QR attempt,
            // never the vault's previously saved account cookie; hosted-page mode excludes account cookies.
            for (address in listOf(safe, PassportCookieHandoff.POLL_URL).distinct()) {
                val target = address.toHttpUrlOrNull() ?: continue
                for (cookie in jar) {
                    if (cookie.expiresAt <= now || !cookie.matches(target) ||
                        (sdkDecision == null && (!cookie.secure || PassportCookieHandoff.accountName(cookie.name)))) continue
                    val raw = cookie.toString() + if (!cookie.secure) "; Secure" else ""
                    if (raw.length > 4096) return null
                    entries.putIfAbsent(Triple(cookie.name, cookie.domain, cookie.path), address to raw)
                }
            }
            val seeds = entries.values.toList()
            if (seeds.size > 24 || seeds.sumOf { it.first.length + it.second.length } > 32_000) return null
            return PassportVerificationRequest(id, safe, ArrayList(seeds.map { it.first }),
                ArrayList(seeds.map { it.second }), deadline, sdkDecision, sdkGeneralParams)
        }
    }
}
