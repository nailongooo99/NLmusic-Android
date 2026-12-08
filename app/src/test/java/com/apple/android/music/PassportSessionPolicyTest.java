package com.apple.android.music;

import org.junit.Test;
import static org.junit.Assert.*;

public class PassportSessionPolicyTest {
    @Test public void hostedPageMustBeOfficialHttps() {
        assertNotNull(PassportVerificationPolicy.page("https://api.qishui.com/verify"));
        assertNotNull(PassportVerificationPolicy.page("https://auth.zijieapi.com/verify?state=example"));
        for (String bad : new String[] {
            "http://api.qishui.com/verify", "https://api.qishui.com.evil.test/verify",
            "https://api.qishui.com@evil.test/verify", "https://api.qishui.com:444/verify",
            "https://api.qishui.com/a.js", "https://api.qishui.com/a%2Ejs",
            "https://api.qishui.com/a/../b", "file:///tmp/test",
            "javascript:alert(1)", "https://evil.test/verify"
        }) assertNull(bad, PassportVerificationPolicy.page(bad));
        assertTrue(PassportVerificationPolicy.resource("https://a.bytetos.com/component.js"));
        assertFalse(PassportVerificationPolicy.resource("https://bytetos.com.evil.test/component.js"));
    }

    @Test public void originalAttemptCanResumeOnlyOnce() {
        PassportAttemptGate gate = new PassportAttemptGate();
        assertTrue(gate.start(1000, 0));
        assertFalse(gate.start(2000, 1));
        assertTrue(gate.canPoll(50));
        String id = gate.beginVerification(100);
        assertNotNull(id);
        assertFalse(gate.canPoll(110));
        assertFalse(gate.resume("wrong", 120));
        assertTrue(gate.resume(id, 130));
        assertTrue(gate.canPoll(140));
        assertNull(gate.beginVerification(150));
        assertFalse(gate.resume(id, 160));
        assertFalse(gate.canPoll(1000));
        gate.close();
        assertTrue(gate.isClosed());
        assertFalse(gate.canPoll(1));
    }

    @Test public void expiryAndCancellationCannotAuthenticate() {
        PassportAttemptGate gate = new PassportAttemptGate();
        assertTrue(gate.start(500, 10));
        String id = gate.beginVerification(20);
        assertFalse(gate.resume(id, 500));
        gate.close();
        assertFalse(gate.resume(id, 30));
        assertFalse(gate.start(900, 31));
    }
}
