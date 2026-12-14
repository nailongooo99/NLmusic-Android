package com.apple.android.music;

/** A repeated interrupted session is not proof of a GPU bug, but must not
 * cause an unbounded crash/relaunch loop. All times are minimum idle delays. */
final class CouiRecoveryPolicy {
    static final int MAX_INTERRUPTED = 3;
    static final long RETRY_DELAY_MS = 5000L;

    private CouiRecoveryPolicy() {}

    static int recoveredCount(int previous, boolean interrupted) {
        int count = Math.max(0, Math.min(MAX_INTERRUPTED, previous));
        return interrupted ? Math.min(MAX_INTERRUPTED, count + 1) : count;
    }

    static boolean blocked(int count, boolean storageReliable) {
        return !storageReliable || count >= MAX_INTERRUPTED;
    }

    static boolean eligible(boolean requested, boolean colorOs, boolean foreground,
                            boolean supported, boolean startupSafe, boolean blocked,
                            boolean ready, boolean debugDisabled) {
        return requested && colorOs && foreground && supported && startupSafe &&
            !blocked && !ready && !debugDisabled;
    }
}
