package com.apple.android.music.auth

import android.app.Activity
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.SystemClock
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Android 13+ browser host for an approved OAuth provider. The application
 * must own the registered callback domain and configure its verified App Link.
 * No Qishui or other provider credentials/endpoints are embedded here.
 */
internal class AndroidBrowserAuthorization private constructor(
    private val session: BrowserAuthorizationSession,
) {
    companion object {
        fun launch(activity: Activity, config: BrowserAuthorizationSession.Config): AndroidBrowserAuthorization {
            val redirect = config.redirectUri()
            val manager = activity.getSystemService(DomainVerificationManager::class.java)
                ?: throw IllegalStateException("App Link verification unavailable")
            val state = manager.getDomainVerificationUserState(activity.packageName)
            require(state != null && state.isLinkHandlingAllowed &&
                state.hostToStateMap[redirect.host] == DomainVerificationUserState.DOMAIN_STATE_VERIFIED) {
                "Registered callback domain is not verified for this app"
            }
            val session = BrowserAuthorizationSession(config, SystemClock.elapsedRealtime())
            try {
                val uri = session.begin(SystemClock.elapsedRealtime())
                // Authorization occurs in an external user agent, not a script-injected WebView.
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri.toASCIIString()))
                    .addCategory(Intent.CATEGORY_BROWSABLE))
                return AndroidBrowserAuthorization(session)
            } catch (error: Exception) {
                session.cancel()
                throw error
            }
        }

        // Dedicated transport: no shared cookies, no automatic retries or redirects.
        private val transport = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(25, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun onCallback(intent: Intent): BrowserAuthorizationSession.Callback {
        if (intent.action != Intent.ACTION_VIEW) return BrowserAuthorizationSession.Callback.IGNORED
        return session.accept(intent.dataString, SystemClock.elapsedRealtime())
    }

    fun cancel() = session.cancel()

    /**
     * Standard public-client code exchange. Returned token is not yet a verified
     * music account and is never automatically written to the account vault.
     * Provider-specific profile/permission verification belongs to an approved adapter.
     */
    suspend fun exchange(): TokenGrant = withContext(Dispatchers.IO) {
        val requestData = session.takeExchange(SystemClock.elapsedRealtime())
        val form = FormBody.Builder().apply {
            requestData.fields().forEach { (name, value) -> add(name, value) }
        }.build()
        val request = Request.Builder()
            .url(requestData.endpoint().toASCIIString())
            .header("Accept", "application/json")
            .post(form)
            .build()
        transport.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Authorization exchange rejected (HTTP ${response.code})")
            val body = response.body ?: throw IOException("Empty authorization response")
            val source = body.source()
            if (source.request(262_145L)) throw IOException("Authorization response too large")
            val result = try { JSONObject(source.readUtf8()) }
                catch (_: Exception) { throw IOException("Invalid authorization response") }
            if (result.has("error")) throw IOException("Provider did not grant authorization")
            val access = result.opt("access_token") as? String
                ?: throw IOException("No access token granted")
            if (access.isBlank() || access.length > 16384 || access.any { it.isWhitespace() || it.isISOControl() } ||
                !result.optString("token_type").equals("Bearer", ignoreCase = true))
                throw IOException("Unsupported authorization grant")
            val expires = result.optLong("expires_in", -1L)
            TokenGrant(access, expires.takeIf { it > 0 },
                (result.opt("scope") as? String)?.takeIf { it.length <= 4096 })
        }
    }

    // Intentionally not a data class: no automatic token-bearing toString().
    internal class TokenGrant(val accessToken: String, val expiresInSeconds: Long?, val scope: String?)
}
