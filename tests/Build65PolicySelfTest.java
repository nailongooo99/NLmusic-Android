package com.apple.android.music;

public class Build65PolicySelfTest {
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        check(Build65Policy.safeSeekPosition(Long.MIN_VALUE) == 0, "negative seek");
        check(Build65Policy.safeSeekPosition(Long.MAX_VALUE) == Integer.MAX_VALUE, "oversize seek");
        check(Build65Policy.safeSeekPosition(1234) == 1234, "valid seek");
        check("概念版 VIP".equals(Build65Policy.kugouRightLabel("svip", "")), "svip concept");
        check("畅听 VIP".equals(Build65Policy.kugouRightLabel("TVIP", "concept")), "tvip does not become concept");
        check("概念版 VIP".equals(Build65Policy.kugouRightLabel("", "concept")), "legacy concept");
        check("业务线 VIP".equals(Build65Policy.kugouRightLabel("other", "concept")), "unknown product");
        check(!Build65Policy.activeRight(true, 100L, 100L), "expiry is exclusive");
        check(!Build65Policy.activeRight(false, 200L, 100L), "flag off");
        check(Build65Policy.activeRight(true, 200L, 100L), "active right");
        check(Build65Policy.activeRight(true, null, 100L), "platform reported active, expiry unknown");
        check("duplicate-layout-key".equals(Build65Policy.argumentKind("Key private song already used")), "duplicate key");
        check("layout-constraint".equals(Build65Policy.argumentKind("Constraints had infinite width")), "bounds");
        check("non-finite-or-animation".equals(Build65Policy.argumentKind("Float must be finite")), "nonfinite");
        check("index-page-range".equals(Build65Policy.argumentKind("PAGE out of range")), "page");
        check("other-argument".equals(Build65Policy.argumentKind("token=secret user string")), "no raw credentials");
        check("unspecified".equals(Build65Policy.argumentKind(null)), "null message");
        System.out.println("PASS 17 executable boundary-policy checks");
    }
}
