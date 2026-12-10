package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class NLmusicSignerCompatibilityTest {
    private val device = "1234567890123456"
    private val original = Request.Builder()
        .url("https://api.qishui.com/luna/pc/track_v2?aid=386088")
        .header("Cookie", "sessionid=FAKE_TEST_VALUE")
        .post("{}".toRequestBody()).build()

    @Test fun endpointValidation() {
        assertEquals(QishuiSignerConfig.PUBLIC_ENDPOINT, QishuiSignerConfig.normalizeEndpoint(""))
        assertEquals("https://example.com/sign", QishuiSignerConfig.normalizeEndpoint("https://example.com"))
        assertNull(QishuiSignerConfig.normalizeEndpoint("http://example.com/sign"))
        assertNull(QishuiSignerConfig.normalizeEndpoint("https://user@example.com/sign"))
        assertNull(QishuiSignerConfig.normalizeEndpoint("https://example.com/sign?token=abc"))
        assertNull(QishuiSignerConfig.normalizeEndpoint("https://example.com/sign#fragment"))
    }

    @Test fun originalDestinationAndCookieCannotBeOverridden() {
        val root = JSONObject().put("ok", true).put("device_id", device)
            .put("headers", JSONObject().put("X-Helios", "FAKE_SIGNATURE")
                .put("Cookie", "FAKE_OVERRIDE").put("Host", "example.com"))
            .put("url", "https://example.com/").put("ms_token", "FAKE_TEST_TOKEN").put("a_bogus", "")
        val signed = QishuiAuthorizedSigner.applyResponse(original, device, root)
        assertEquals("api.qishui.com", signed.url.host)
        assertEquals(original.header("Cookie"), signed.header("Cookie"))
        assertNull(signed.header("Host"))
        assertEquals("FAKE_SIGNATURE", signed.header("x-helios"))
        assertEquals("FAKE_TEST_TOKEN", signed.url.queryParameter("msToken"))
    }

    @Test fun invalidResponseFailsClosed() {
        val invalid = listOf(JSONObject().put("ok", false).put("x-helios", "fake"),
            JSONObject().put("device_id", "2234567890123456").put("x-helios", "fake"),
            JSONObject().put("headers", JSONObject().put("Cookie", "bad")),
            JSONObject().put("x-helios", "bad\r\nvalue"))
        invalid.forEach { root ->
            try {
                QishuiAuthorizedSigner.applyResponse(original, device, root)
                fail("invalid signer reply accepted")
            } catch (_: IOException) {}
        }
    }
}
