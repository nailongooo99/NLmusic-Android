package com.apple.android.music;

/** A speculative second address must never consume the foreground buffer budget. */
final class BrushPreloadPolicy {
    private BrushPreloadPolicy() {}
    static boolean allow(long position, long buffered, long duration, boolean alreadyRunning) {
        if (duration <= 0 || position < 0 || position >= duration) return false;
        long ahead = Math.max(0L, buffered - position);
        long remaining = duration - position;
        return ahead >= remaining || ahead >= (alreadyRunning ? 8000L : 20000L);
    }
    static boolean fresh(long ageMs, boolean local, boolean samePlan) {
        return samePlan && ageMs >= 0 && (local || ageMs < 45000L);
    }
}
