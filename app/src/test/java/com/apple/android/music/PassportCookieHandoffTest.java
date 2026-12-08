package com.apple.android.music;

import org.junit.Test;
import static org.junit.Assert.*;

public class PassportCookieHandoffTest {
    @Test public void exactEndpointOnly() {
        assertTrue(PassportCookieHandoff.pollTarget("https", "api.qishui.com", 443, "/passport/web/check_qrconnect/"));
        assertFalse(PassportCookieHandoff.pollTarget("http", "api.qishui.com", 443, "/passport/web/check_qrconnect/"));
        assertFalse(PassportCookieHandoff.pollTarget("https", "api.qishui.com", 444, "/passport/web/check_qrconnect/"));
        assertFalse(PassportCookieHandoff.pollTarget("https", "auth.zijieapi.com", 443, "/passport/web/check_qrconnect/"));
        assertFalse(PassportCookieHandoff.pollTarget("https", "api.qishui.com", 443, "/luna/pc/me"));
    }
    @Test public void nonAccountStateOnly() {
        assertEquals("sample=one; state=two==",
            PassportCookieHandoff.sanitized("sample=one; sessionid=hidden; state=two==; SESSIONID_SS=hidden"));
        assertEquals("", PassportCookieHandoff.sanitized("access_token=hidden; sid_guard=hidden; uid_tt=hidden"));
        assertEquals("safe=ok", PassportCookieHandoff.sanitized("ambiguous=a; ambiguous=b; safe=ok"));
    }
    @Test public void rejectMalformedOrOversizedHeaders() {
        assertEquals("", PassportCookieHandoff.sanitized(null));
        assertEquals("", PassportCookieHandoff.sanitized("test=one\r\nInjected: yes"));
        assertEquals("", PassportCookieHandoff.sanitized("a=" + "x".repeat(16384)));
        assertEquals("", PassportCookieHandoff.sanitized("bad=contains space"));
    }
}
