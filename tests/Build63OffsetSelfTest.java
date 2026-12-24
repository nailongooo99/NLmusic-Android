package com.apple.android.music;

import java.util.Map;

public final class Build63OffsetSelfTest {
    private static void check(boolean b, String title) {
        if (!b) throw new AssertionError(title);
        System.out.println("PASS " + title);
    }
    public static void main(String[] args) {
        var values = Map.of("offset:wy:origin", 0, "offset:tx:resolved", 1200);
        check("wy:origin".equals(LyricOffsetLookup.exactKey(values, "tx:resolved", "wy:origin")),
            "queue origin wins over conflicting historical resolved-source value");
        check(LyricOffsetLookup.value(values, "wy:origin", "tx:resolved") == 0,
            "explicit origin reset overrides conflicting alternate");
        var alias = Map.of("alias:wy:origin", "kg:canonical", "offset:kg:canonical", -500,
            "offset:tx:resolved", 1200);
        check("kg:canonical".equals(LyricOffsetLookup.exactKey(alias, "tx:resolved", "wy:origin")),
            "queue origin historical alias resolves before alternate");
        check(LyricOffsetLookup.value(alias, "kg:canonical", "tx:resolved") == -500,
            "historical canonical value persists");
    }
}
