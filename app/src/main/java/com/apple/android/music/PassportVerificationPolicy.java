package com.apple.android.music;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Coda's provider-origin allowlist adapted to a real, provider-hosted Android page.
 * No script injection, private SDK signatures, device impersonation or cross-origin bridge.
 */
final class PassportVerificationPolicy {
    private static final Set<String> PAGES = Set.of(
        "api.qishui.com", "bff-pc.qishui.com", "auth.zijieapi.com", "qishui.com", "www.qishui.com"
    );
    private static final Set<String> RESOURCES = Set.of(
        "qishui.com", "zijieapi.com", "yhgfb-cn-static.com", "bytetos.com", "bytegoofy.com", "bytegecko.com"
    );

    private PassportVerificationPolicy() {}

    private static URI https(String raw) {
        if (raw == null || raw.length() > 16384 || raw.isBlank() || !raw.equals(raw.trim())) return null;
        try {
            URI uri = new URI(raw);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.isOpaque() || uri.getHost() == null ||
                uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443) ||
                raw.indexOf('\\') >= 0) return null;
            return uri;
        } catch (Exception ignored) { return null; }
    }

    static String page(String raw) {
        URI uri = https(raw);
        if (uri == null || !PAGES.contains(uri.getHost().toLowerCase(Locale.ROOT))) return null;
        String path = uri.getPath();
        if (path == null || path.isEmpty()) return null;
        String lower = path.toLowerCase(Locale.ROOT);
        // A verification SDK asset is not a user-facing verification page.
        if (lower.matches(".*\\.(js|mjs|cjs|css|json|map|wasm|zip|aar|apk|png|jpg|svg)(/.*)?$") ||
            lower.contains("/../") || lower.endsWith("/..") || lower.indexOf('\\') >= 0) return null;
        return uri.toASCIIString();
    }

    static boolean resource(String raw) {
        URI uri = https(raw);
        if (uri == null) return false;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        for (String domain : RESOURCES) {
            if (host.equals(domain) || host.endsWith("." + domain)) return true;
        }
        return false;
    }
}
