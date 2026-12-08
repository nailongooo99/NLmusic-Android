package com.apple.android.music;

import org.junit.Test;
import static org.junit.Assert.*;

public class LoginAttemptLimitsTest {
    @Test public void unstartedAndShortWaitAreNotExpired() {
        assertFalse(LoginAttemptLimits.processingExpired(-1L, 1_000_000L));
        assertFalse(LoginAttemptLimits.processingExpired(0L, 59_999L));
        assertFalse(LoginAttemptLimits.processingExpired(500L, 500L));
        assertFalse(LoginAttemptLimits.processingExpired(500L, 499L));
    }
    @Test public void processingWaitExpiresAtBoundary() {
        assertTrue(LoginAttemptLimits.processingExpired(0L, 60_000L));
        assertTrue(LoginAttemptLimits.processingExpired(1_000L, 61_000L));
        assertTrue(LoginAttemptLimits.processingExpired(1_000L, 61_001L));
        assertFalse(LoginAttemptLimits.processingExpired(1_000L, 60_999L));
    }
    @Test public void qrDeadlineStillOverridesProcessingWait() {
        PassportAttemptGate gate = new PassportAttemptGate();
        assertTrue(gate.start(1_000L, 10L));
        assertTrue(gate.canPoll(999L));
        assertFalse(gate.canPoll(1_000L));
        assertFalse(LoginAttemptLimits.processingExpired(900L, 1_000L));
    }
}
