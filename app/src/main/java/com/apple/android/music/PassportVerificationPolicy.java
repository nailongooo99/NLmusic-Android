package com.apple.android.music;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Provider-origin allowlist for hosted and SDK-based verification.
 * The local SDK host can load only approved HTTPS provider/CDN resources.
 */
final class PassportVerificationPolicy {
    private static final Set<String> PAGES = Set.of(
        "api.qishui.com", "bff-pc.qishui.com", "auth.zijieapi.com", "qishui.com", "www.qishui.com"
    );
    private static final Set<String> RESOURCES = Set.of(
        "qishui.com", "zijieapi.com", "yhgfb-cn-static.com", "bytetos.com", "bytegoofy.com", "bytegecko.com"
    );

    static final String SDK_DOCUMENT = "https://api.qishui.com/";

    private PassportVerificationPolicy() {}

    /** Only the app-initiated, non-redirected HTTPS main document may be served locally. */
    static boolean sdkDocument(String raw, String method, boolean redirect) {
        return SDK_DOCUMENT.equals(raw) && "GET".equals(method) && !redirect;
    }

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
