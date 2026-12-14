package com.apple.android.music;

public final class Actions25RecoveryPolicyTest {
    private static int cases;
    private static void expect(boolean result) {
        if (!result) throw new AssertionError("case " + cases);
        cases++;
    }
    public static void main(String[] args) {
        expect(CouiRecoveryPolicy.RETRY_DELAY_MS == 5000L);
        expect(CouiRecoveryPolicy.recoveredCount(0, true) == 1);
        expect(CouiRecoveryPolicy.recoveredCount(1, false) == 1);
        expect(CouiRecoveryPolicy.recoveredCount(1, true) == 2);
        expect(CouiRecoveryPolicy.recoveredCount(2, true) == 3);
        expect(CouiRecoveryPolicy.recoveredCount(3, true) == 3);
        expect(CouiRecoveryPolicy.recoveredCount(-2, true) == 1);
        expect(!CouiRecoveryPolicy.blocked(2, true));
        expect(CouiRecoveryPolicy.blocked(3, true));
        expect(CouiRecoveryPolicy.blocked(0, false));
        // Exhaust all flag combinations rather than exercising only the happy path.
        for (int bits = 0; bits < 256; bits++) {
            boolean[] f = new boolean[8];
            for (int i = 0; i < 8; i++) f[i] = (bits & (1 << i)) != 0;
            boolean allowed = CouiRecoveryPolicy.eligible(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7]);
            expect(allowed == (bits == 31));
        }
        System.out.println("PASS " + cases + " executable COUI retry, interruption and safety-gate assertions");
    }
}
