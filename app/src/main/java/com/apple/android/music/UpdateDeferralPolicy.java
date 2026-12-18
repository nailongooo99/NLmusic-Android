package com.apple.android.music;

final class UpdateDeferralPolicy {
    static final int MAX = 3;
    private UpdateDeferralPolicy() {}
    static int remaining(int used) { return MAX - Math.max(0, Math.min(MAX, used)); }
    static int afterSkip(int used) { return Math.min(MAX, Math.max(0, Math.min(MAX, used)) + 1); }
}
