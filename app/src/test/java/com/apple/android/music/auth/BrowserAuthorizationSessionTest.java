package com.apple.android.music.auth;

import org.junit.Test;

public final class BrowserAuthorizationSessionTest {
    @Test public void verifiedAuthorizationStateMachine() throws Exception {
        BrowserAuthorizationSessionSelfTest.runAll();
    }
}
