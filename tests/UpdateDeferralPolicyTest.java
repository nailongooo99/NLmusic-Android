package com.apple.android.music;
public final class UpdateDeferralPolicyTest {
    public static void main(String[] args) {
        int used = 0;
        for (int i = 3; i > 0; i--) {
            if (UpdateDeferralPolicy.remaining(used) != i) throw new AssertionError("remaining");
            used = UpdateDeferralPolicy.afterSkip(used);
        }
        if (UpdateDeferralPolicy.remaining(used) != 0 || UpdateDeferralPolicy.afterSkip(used) != 3)
            throw new AssertionError("fourth launch");
        if (UpdateDeferralPolicy.remaining(-1) != 3 || UpdateDeferralPolicy.remaining(Integer.MAX_VALUE) != 0)
            throw new AssertionError("bounds");
        System.out.println("PASS update deferral counter: 3 skips, fourth blocked, corrupt bounds");
    }
}
