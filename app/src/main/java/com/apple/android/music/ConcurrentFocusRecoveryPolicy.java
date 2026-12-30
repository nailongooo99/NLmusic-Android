package com.apple.android.music;

/** Delayed recovery is for stale Media3 focus loss only, never another pause cause. */
final class ConcurrentFocusRecoveryPolicy {
    private ConcurrentFocusRecoveryPolicy() {}
    static boolean mayRecover(boolean samePlayer, boolean sameCommand, boolean concurrent,
                              boolean normalAudioMode, boolean wantsPlayback, boolean playableState,
                              boolean blocked) {
        return samePlayer && sameCommand && concurrent && normalAudioMode &&
                !wantsPlayback && playableState && !blocked;
    }
    static boolean cooledDown(long now, long last) {
        return now - last >= 10_000L;
    }
}
