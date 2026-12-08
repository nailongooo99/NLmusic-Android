package com.apple.android.music;

import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * CookieManager returns a request Cookie header, not Set-Cookie attributes.
 * Do not reconstruct a general-purpose cookie jar from that header: use it only
 * for the exact original provider poll endpoint, in the original QR attempt.
 */
final class PassportCookieHandoff {
    static final String POLL_URL = "https://api.qishui.com/passport/web/check_qrconnect/";
    static final int MAX_HEADER = 16_384;
    private static final int MAX_COOKIES = 32;
    private static final Pattern NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}");
    private static final Set<String> ACCOUNT_NAMES = Set.of(
        "sessionid", "sessionid_ss", "sid_guard", "sid_tt", "uid_tt", "uid_tt_ss",
        "ssid_ucp_v1", "ssid_ucp_v1_ss", "session_tlb_tag", "authorization",
        "access_token", "refresh_token"
    );

    private PassportCookieHandoff() {}

    static boolean accountName(String name) {
        return name != null && ACCOUNT_NAMES.contains(name.toLowerCase(Locale.ROOT));
    }

    static boolean pollTarget(String scheme, String host, int port, String path) {
        return "https".equals(scheme) && "api.qishui.com".equals(host)
            && port == 443 && "/passport/web/check_qrconnect/".equals(path);
    }

    static Map<String, String> parse(String header) {
        Map<String, String> result = new LinkedHashMap<>();
        if (header == null || header.length() > MAX_HEADER
                || header.indexOf('\r') >= 0 || header.indexOf('\n') >= 0) return result;
        Set<String> seen = new HashSet<>();
        String[] pairs = header.split(";", -1);
        if (pairs.length > MAX_COOKIES) return result;
        for (String pair : pairs) {
            int equals = pair.indexOf('=');
            if (equals <= 0) continue;
            String name = pair.substring(0, equals).trim();
            String value = pair.substring(equals + 1).trim();
            if (!NAME.matcher(name).matches() || accountName(name)) continue;
            // Ambiguous duplicate path cookies must not replace native state.
            if (!seen.add(name)) { result.remove(name); continue; }
            if (value.isEmpty() || value.length() > 4096) continue;
            boolean valid = true;
            for (int i = 0; i < value.length(); i++) {
                char ch = value.charAt(i);
                if (ch <= 0x20 || ch >= 0x7f || ch == '"' || ch == ',' || ch == ';' || ch == '\\') {
                    valid = false; break;
                }
            }
            if (valid) result.put(name, value);
        }
        return result;
    }

    static String sanitized(String header) {
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> entry : parse(header).entrySet()) {
            if (result.length() != 0) result.append("; ");
            result.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return result.toString();
    }
}
