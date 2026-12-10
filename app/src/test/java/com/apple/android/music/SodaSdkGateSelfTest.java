package com.apple.android.music;

public final class SodaSdkGateSelfTest {
    private static int checks;
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("SDK gate assertion " + (checks + 1));
        checks++;
    }
    public static void main(String[] args) {
        PassportAttemptGate gate = new PassportAttemptGate();
        check(gate.start(1000, 0));
        String first = gate.beginVerification(20, true);
        check(first != null);
        check(!gate.canPoll(25));
        check(!gate.resume("other", 30));
        check(gate.resume(first, 30));
        String second = gate.beginVerification(40, true);
        check(second != null && !first.equals(second));
        check(!gate.resume(first, 45));
        check(gate.resume(second, 45));
        String third = gate.beginVerification(50, true);
        check(third != null);
        check(gate.resume(third, 60));
        check(gate.beginVerification(70, true) == null);
        check(!gate.canPoll(1000));
        gate.close();
        check(!gate.canPoll(1));
        PassportAttemptGate legacy = new PassportAttemptGate();
        check(legacy.start(1000, 0));
        String old = legacy.beginVerification(10);
        check(legacy.resume(old, 20));
        check(legacy.beginVerification(30) == null);
        check(PassportVerificationPolicy.resource("https://lf3-cdn-tos.bytegoofy.com/component.js"));
        check(!PassportVerificationPolicy.resource("https://bytegoofy.com.example.org/component.js"));
        check(!PassportVerificationPolicy.resource("http://api.qishui.com/a.js"));
        check(!PassportVerificationPolicy.resource("https://evil.test/component.js"));
        check(!PassportVerificationPolicy.resource("https://api.qishui.com@evil.test/a.js"));
        check(PassportVerificationPolicy.sdkDocument("https://api.qishui.com/", "GET", false));
        check(!PassportVerificationPolicy.sdkDocument("https://api.qishui.com/", "POST", false));
        check(!PassportVerificationPolicy.sdkDocument("https://api.qishui.com/", "GET", true));
        check(!PassportVerificationPolicy.sdkDocument("https://api.qishui.com/?other=1", "GET", false));
        check(!PassportVerificationPolicy.sdkDocument("https://api.qishui.com/elsewhere", "GET", false));
        check(!PassportVerificationPolicy.sdkDocument("https://api.qishui.com.evil.test/", "GET", false));
        check(!PassportVerificationPolicy.sdkDocument("data:text/html;charset=utf-8;base64,WA==", "GET", false));
        check(!PassportVerificationPolicy.sdkDocument("file:///android_asset/soda_verify.html", "GET", false));
        check(QishuiSignerPolicy.validServiceDevice("1234567890123456789"));
        check(!QishuiSignerPolicy.validServiceDevice("00001234"));
        check(!QishuiSignerPolicy.validServiceDevice("1e12345"));
        check(QishuiSignerPolicy.deviceMatches("1234567890123456789", "1234567890123456789"));
        check(!QishuiSignerPolicy.deviceMatches("1234567890123456789", "9876543210123456789"));
        System.out.println("PASS " + checks + " SDK session/origin/device assertions");
    }
}
