package com.apple.android.music;
public final class QishuiPlaybackClockSelfTest {
    private static void eq(long actual, long expected) {
        if (actual != expected) throw new AssertionError(actual + " != " + expected);
    }
    private static void yes(boolean value) { if (!value) throw new AssertionError("expected true"); }
    private static void no(boolean value) { if (value) throw new AssertionError("expected false"); }
    public static void main(String[] args) {
        QishuiPlaybackClock clock = new QishuiPlaybackClock();
        no(clock.hasStarted()); eq(clock.total(10000), 0); no(clock.progressDue(10000));
        yes(clock.start(1000)); no(clock.start(2000)); yes(clock.isRunning());
        eq(clock.total(6000), 5000); eq(clock.pause(6000), 5000);
        no(clock.isRunning()); eq(clock.total(16000), 5000);
        eq(clock.pause(17000), 0); no(clock.progressDue(18000));
        no(clock.start(20000)); no(clock.progressDue(29999)); yes(clock.progressDue(30000));
        no(clock.progressDue(30001)); eq(clock.pause(35000), 15000); eq(clock.total(50000), 20000);
        no(clock.start(60000)); yes(clock.progressDue(70000)); eq(clock.pause(70000), 10000);
        eq(clock.total(100000), 30000);
        QishuiPlaybackClock newTrack = new QishuiPlaybackClock();
        yes(newTrack.start(100000)); eq(newTrack.pause(100001), 1);
        System.out.println("PASS QishuiPlaybackClock: audible duration, pause, resume, count once, 15-second cadence, new session");
    }
}
