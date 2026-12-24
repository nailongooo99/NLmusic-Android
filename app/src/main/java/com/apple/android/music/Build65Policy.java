package com.apple.android.music;

import java.util.Locale;

/** Pure boundary policies shared by the new features and their offline regression tests. */
final class Build65Policy {
    private Build65Policy() {}
    static int safeSeekPosition(long position) {
        return (int)Math.max(0L, Math.min(position, (long)Integer.MAX_VALUE));
    }
    static String kugouRightLabel(String product, String business) {
        String p = product == null ? "" : product.trim().toLowerCase(Locale.ROOT);
        String b = business == null ? "" : business.trim().toLowerCase(Locale.ROOT);
        // MD3Music: svip is concept edition. Never infer concept from a tvip receipt.
        if ("tvip".equals(p)) return "畅听 VIP";
        if ("svip".equals(p) || (p.isEmpty() && "concept".equals(b))) return "概念版 VIP";
        return "业务线 VIP";
    }
    static boolean activeRight(boolean platformFlag, Long expiry, long now) {
        return platformFlag && (expiry == null || expiry > now);
    }
    /** No exception content is exported. Only a small fixed diagnostic category. */
    static String argumentKind(String message) {
        if (message == null) return "unspecified";
        String s = message.toLowerCase(Locale.ROOT);
        if ((s.contains("key") && (s.contains("already used") || s.contains("unique") || s.contains("duplicate")))
            || s.contains("subcompose into the same slot")) return "duplicate-layout-key";
        if (s.contains("constraint") || s.contains("infinite") || s.contains("unbounded")) return "layout-constraint";
        if (s.contains("nan") || s.contains("finite") || s.contains("animation")) return "non-finite-or-animation";
        if (s.contains("index") || s.contains("page") || s.contains("range")) return "index-page-range";
        return "other-argument";
    }
}
