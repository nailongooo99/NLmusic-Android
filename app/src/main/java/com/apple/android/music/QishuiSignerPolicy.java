package com.apple.android.music;

import java.util.Locale;

/** Bounds and response allowlist; no signer or account secret handling. */
final class QishuiSignerPolicy {
    private QishuiSignerPolicy() {}

    static boolean visibleAscii(String value, int max) {
        if (value == null || value.length() < 1 || value.length() > max) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 33 || c > 126) return false;
        }
        return true;
    }

    // A distribution credential must not follow a user-supplied custom endpoint.
    static boolean canUseBundledCredential(String endpoint, String publicEndpoint, String token) {
        return publicEndpoint != null && publicEndpoint.equals(endpoint) && visibleAscii(token, 2048);
    }

    static boolean validDevice(String id) {
        return id != null && id.matches("[1-9][0-9]{15}");
    }

    static String signatureHeader(String raw) {
        if (raw == null) return null;
        String name = raw.toLowerCase(Locale.ROOT).replace('_', '-');
        return name.equals("x-helios") || name.equals("x-medusa") ? name : null;
    }

    static boolean validServiceDevice(String id) {
        return id != null && id.matches("[1-9][0-9]{7,24}");
    }

    static boolean deviceMatches(String expected, String returned) {
        return validServiceDevice(expected) && (returned == null || returned.isBlank() || expected.equals(returned));
    }
}
