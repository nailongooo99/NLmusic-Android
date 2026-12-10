package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import android.os.SystemClock
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NLmusicSodaSdkTest {
    @Test fun officialDecisionCanCreateSdkHandoff() {
        val data = JSONObject().put("error_code", 2046).put("url",
            JSONObject().put("host", "api.qishui.com").put("path", "/mock-verify.js"))
        val root = JSONObject().put("data", data)
        val request = PassportVerificationRequest.createSdk("fixture", root, data,
            mapOf("aid" to "386088"), emptyList(), SystemClock.elapsedRealtime() + 60000)
        assertNotNull(request)
        assertTrue(request!!.usesSdk)
    }
    @Test fun verifyCenterCanStartWithoutScriptUrl() {
        val data = JSONObject().put("error_code", 2046).put("verify_from", "verify_center")
        assertNotNull(SodaVerificationHost.decision(JSONObject(), data))
    }
    @Test fun foreignScriptHostRejected() {
        val data = JSONObject().put("url", "https://evil.test/verify.js")
        assertNull(SodaVerificationHost.decision(JSONObject(), data))
    }
    @Test fun defaultClientIsNotSentToCustomService() {
        assertTrue(QishuiSignerConfig.bundledPublicToken(QishuiSignerConfig.PUBLIC_ENDPOINT).isNotBlank())
        assertTrue(QishuiSignerConfig.bundledPublicToken("https://example.org/sign").isEmpty())
    }
}
