package com.apple.android.music;

/** Bounded post-scan waiting; uses elapsedRealtime, not wall-clock time. */
final class LoginAttemptLimits {
    private LoginAttemptLimits() {}
    static final long PROCESSING_LIMIT_MS = 60_000L;
    static boolean processingExpired(long started, long now) {
        return started >= 0L && now >= started && now - started >= PROCESSING_LIMIT_MS;
    }
}
