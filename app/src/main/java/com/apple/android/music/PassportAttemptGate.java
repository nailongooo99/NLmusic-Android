package com.apple.android.music;

import java.util.UUID;

/** One QR attempt may hand off to one real verification page, then recheck the same server session. */
final class PassportAttemptGate {
    private enum Phase { NEW, POLLING, VERIFYING, RESUMED, CLOSED }
    private Phase phase = Phase.NEW;
    private long deadline;
    private String challengeId;
    private int challengeCount;

    synchronized boolean start(long serverDeadline, long now) {
        if (phase != Phase.NEW || serverDeadline <= now) return false;
        deadline = serverDeadline;
        phase = Phase.POLLING;
        return true;
    }

    synchronized String beginVerification(long now) {
        return beginVerification(now, false);
    }

    synchronized String beginVerification(long now, boolean allowRepeatedSdkChallenge) {
        if (now >= deadline || challengeCount >= 3 ||
                (phase != Phase.POLLING && !(allowRepeatedSdkChallenge && phase == Phase.RESUMED)))
            return null;
        phase = Phase.VERIFYING;
        challengeCount++;
        challengeId = UUID.randomUUID().toString();
        return challengeId;
    }

    synchronized boolean resume(String id, long now) {
        if (phase != Phase.VERIFYING || now >= deadline || id == null || !id.equals(challengeId)) return false;
        challengeId = null;
        phase = Phase.RESUMED;
        return true;
    }

    synchronized boolean canPoll(long now) {
        return now < deadline && (phase == Phase.POLLING || phase == Phase.RESUMED);
    }

    synchronized boolean isClosed() { return phase == Phase.CLOSED; }

    synchronized void close() {
        phase = Phase.CLOSED;
        challengeId = null;
        deadline = 0;
    }
}
