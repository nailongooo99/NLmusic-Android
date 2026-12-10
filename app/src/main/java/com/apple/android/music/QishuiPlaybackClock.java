package com.apple.android.music;

/** Tracks audible elapsed time, not the seek position. Main-thread confined. */
final class QishuiPlaybackClock {
    private long runningSince = -1L;
    private long accumulated;
    private long nextProgress = 15000L;
    private boolean started;

    boolean start(long now) {
        if (runningSince < 0L) runningSince = now;
        if (started) return false;
        started = true;
        return true;
    }

    long pause(long now) {
        long segment = runningSince < 0L ? 0L : Math.max(0L, now - runningSince);
        accumulated += segment;
        runningSince = -1L;
        return segment;
    }

    long total(long now) {
        return accumulated + (runningSince < 0L ? 0L : Math.max(0L, now - runningSince));
    }

    boolean progressDue(long now) {
        long total = total(now);
        if (runningSince < 0L || total < nextProgress) return false;
        nextProgress = (total / 15000L + 1L) * 15000L;
        return true;
    }

    boolean hasStarted() { return started; }
    boolean isRunning() { return runningSince >= 0L; }
}
