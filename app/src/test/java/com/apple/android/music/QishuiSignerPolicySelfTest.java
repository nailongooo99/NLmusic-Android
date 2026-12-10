package com.apple.android.music;

public final class QishuiSignerPolicySelfTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        check(QishuiSignerPolicy.visibleAscii("TEST_ONLY", 9));
        check(!QishuiSignerPolicy.visibleAscii("", 9));
        check(!QishuiSignerPolicy.visibleAscii("x y", 9));
        check(!QishuiSignerPolicy.visibleAscii("x\r\ny", 9));
        check(!QishuiSignerPolicy.visibleAscii("0123456789", 9));
        check(QishuiSignerPolicy.validDevice("1234567890123456"));
        check(!QishuiSignerPolicy.validDevice("0234567890123456"));
        check("x-helios".equals(QishuiSignerPolicy.signatureHeader("X_Helios")));
        check("x-medusa".equals(QishuiSignerPolicy.signatureHeader("X-Medusa")));
        check(QishuiSignerPolicy.signatureHeader("Cookie") == null);
        check(QishuiSignerPolicy.signatureHeader("Host") == null);
        check(QishuiSignerPolicy.signatureHeader("Authorization") == null);
        check(QishuiSignerPolicy.deviceMatches("1234567890123456", ""));
        check(!QishuiSignerPolicy.deviceMatches("1234567890123456", "2234567890123456"));
        String publicService = "https://example.org/sign";
        check(QishuiSignerPolicy.canUseBundledCredential(publicService, publicService, "TEST_ONLY"));
        check(!QishuiSignerPolicy.canUseBundledCredential("https://other.example/sign", publicService, "TEST_ONLY"));
        check(!QishuiSignerPolicy.canUseBundledCredential(publicService, publicService, ""));
        check(!QishuiSignerPolicy.canUseBundledCredential(publicService, publicService, "bad token"));
        check(!QishuiSignerPolicy.canUseBundledCredential(null, publicService, "TEST_ONLY"));
        System.out.println("PASS 19 signer policy assertions (no network or real credentials)");
    }
}
