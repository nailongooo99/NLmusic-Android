package com.apple.android.music.auth;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single-use native authorization session for a registered public OAuth client.
 * The configuration must come from a documented and approved provider contract,
 * never a remote music-source script or copied identity of another application.
 *
 * Browser state, verifier and authorization code are kept in memory only.
 * A callback is not proof of account authentication.
 */
public final class BrowserAuthorizationSession {
    private static final long TTL_MILLIS = 300_000L;
    private static final int MAX_URI_LENGTH = 16_384;
    private enum Phase { NEW, WAITING, CODE_READY, CONSUMED, CLOSED }
    public enum Callback { ACCEPTED, DENIED, IGNORED, EXPIRED, INACTIVE }

    public static final class Config {
        private final URI authorizationEndpoint, tokenEndpoint, redirectUri;
        private final String clientId, scope, issuer;
        private final boolean requireIssuer;

        public Config(String authorizationEndpoint, String tokenEndpoint,
                      String redirectUri, String clientId, String scope,
                      String issuer, boolean requireIssuer) {
            this.authorizationEndpoint = endpoint(authorizationEndpoint);
            this.tokenEndpoint = endpoint(tokenEndpoint);
            this.redirectUri = endpoint(redirectUri);
            if (this.authorizationEndpoint.equals(this.redirectUri)
                    || this.tokenEndpoint.equals(this.redirectUri))
                throw new IllegalArgumentException("Distinct registered redirect required");
            this.clientId = field(clientId, 512, false);
            this.scope = field(scope, 2048, true);
            this.issuer = issuer == null || issuer.isEmpty()
                    ? "" : endpoint(issuer).toASCIIString();
            this.requireIssuer = requireIssuer;
            if (requireIssuer && this.issuer.isEmpty())
                throw new IllegalArgumentException("Issuer required");
        }

        public URI redirectUri() { return redirectUri; }
        public URI tokenEndpoint() { return tokenEndpoint; }
    }

    public static final class Exchange {
        private final URI endpoint;
        private final Map<String, String> fields;
        private Exchange(URI endpoint, Map<String, String> fields) {
            this.endpoint = endpoint;
            this.fields = Collections.unmodifiableMap(fields);
        }
        public URI endpoint() { return endpoint; }
        public Map<String, String> fields() { return fields; }
    }

    private final Config config;
    private final long startedAt;
    private Phase phase = Phase.NEW;
    private String state, verifier, code;

    public BrowserAuthorizationSession(Config config, long now) {
        if (config == null || now < 0) throw new IllegalArgumentException("Invalid session");
        this.config = config;
        this.startedAt = now;
        SecureRandom random = new SecureRandom();
        state = nonce(random);
        verifier = nonce(random);
    }

    private static URI endpoint(String input) {
        if (input == null || input.length() > 2048 || !input.equals(input.trim()))
            throw new IllegalArgumentException("Invalid endpoint");
        try {
            URI uri = URI.create(input);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null || uri.isOpaque()
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || input.indexOf('\\') >= 0 || !uri.normalize().equals(uri))
                throw new IllegalArgumentException("HTTPS registered endpoint required");
            // Require the configured form to be ASCII and exact, with no ambiguous
            // encoded path separators or traversal components.
            String path = uri.getRawPath();
            if (!input.equals(uri.toASCIIString()) || path == null
                    || path.indexOf('%') >= 0 || path.contains("//"))
                throw new IllegalArgumentException("Ambiguous endpoint");
            return uri;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid registered HTTPS endpoint");
        }
    }

    private static String field(String input, int limit, boolean emptyAllowed) {
        if (input == null || input.length() > limit || (!emptyAllowed && input.isBlank())
                || input.chars().anyMatch(c -> c < 32 || c == 127))
            throw new IllegalArgumentException("Invalid registered field");
        return input;
    }

    private static String nonce(SecureRandom random) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String challenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private boolean expired(long now) {
        return now < startedAt || now - startedAt >= TTL_MILLIS;
    }

    public synchronized URI begin(long now) {
        if (phase != Phase.NEW) throw new IllegalStateException("Session already used");
        if (expired(now)) { cancel(); throw new IllegalStateException("Session expired"); }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("response_type", "code");
        params.put("client_id", config.clientId);
        params.put("redirect_uri", config.redirectUri.toASCIIString());
        if (!config.scope.isBlank()) params.put("scope", config.scope);
        params.put("state", state);
        params.put("code_challenge", challenge(verifier));
        params.put("code_challenge_method", "S256");
        StringBuilder url = new StringBuilder(config.authorizationEndpoint.toASCIIString()).append('?');
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (url.charAt(url.length() - 1) != '?') url.append('&');
            url.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
        }
        URI result = URI.create(url.toString());
        phase = Phase.WAITING;
        return result;
    }

    private boolean sameRedirect(URI uri) {
        return !uri.isOpaque() && uri.getRawUserInfo() == null && uri.getRawFragment() == null
                && config.redirectUri.getScheme().equals(uri.getScheme())
                && config.redirectUri.getRawAuthority().equals(uri.getRawAuthority())
                && config.redirectUri.getRawPath().equals(uri.getRawPath());
    }

    private static Map<String, String> query(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        Map<String, String> out = new LinkedHashMap<>();
        String[] pairs = raw.split("&", -1);
        if (pairs.length > 32) return null;
        try {
            for (String pair : pairs) {
                int at = pair.indexOf('=');
                if (at <= 0) return null;
                String key = decode(pair.substring(0, at)), value = decode(pair.substring(at + 1));
                if (key.isBlank() || key.length() > 128 || value.length() > 8192
                        || key.chars().anyMatch(c -> c < 32 || c == 127)
                        || value.chars().anyMatch(c -> c < 32 || c == 127)
                        || out.putIfAbsent(key, value) != null) return null;
            }
            return out;
        } catch (IllegalArgumentException invalid) { return null; }
    }

    public synchronized Callback accept(String callback, long now) {
        if (phase != Phase.WAITING) return Callback.INACTIVE;
        if (expired(now)) { cancel(); return Callback.EXPIRED; }
        if (callback == null || callback.length() > MAX_URI_LENGTH) return Callback.IGNORED;
        try {
            URI uri = URI.create(callback);
            if (!sameRedirect(uri)) return Callback.IGNORED;
            Map<String, String> values = query(uri.getRawQuery());
            if (values == null) return Callback.IGNORED;
            String returnedState = values.get("state");
            if (returnedState == null || !MessageDigest.isEqual(
                    state.getBytes(StandardCharsets.UTF_8), returnedState.getBytes(StandardCharsets.UTF_8)))
                return Callback.IGNORED;
            String issuer = values.get("iss");
            if ((config.requireIssuer || issuer != null) && !config.issuer.equals(issuer))
                return Callback.IGNORED;
            if (values.containsKey("access_token") || values.containsKey("id_token")
                    || values.containsKey("refresh_token")
                    || (values.containsKey("code") && values.containsKey("error")))
                return Callback.IGNORED;
            if (values.containsKey("error")) {
                cancel();
                return Callback.DENIED;
            }
            String returnedCode = values.get("code");
            if (returnedCode == null || returnedCode.isBlank() || returnedCode.length() > 4096)
                return Callback.IGNORED;
            code = returnedCode;
            state = null;
            phase = Phase.CODE_READY;
            return Callback.ACCEPTED;
        } catch (IllegalArgumentException invalid) { return Callback.IGNORED; }
    }

    /** A code can be consumed only once, even if the network later fails. */
    public synchronized Exchange takeExchange(long now) {
        if (phase != Phase.CODE_READY) throw new IllegalStateException("No accepted code");
        if (expired(now)) { cancel(); throw new IllegalStateException("Session expired"); }
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("grant_type", "authorization_code");
        fields.put("client_id", config.clientId);
        fields.put("redirect_uri", config.redirectUri.toASCIIString());
        fields.put("code", code);
        fields.put("code_verifier", verifier);
        phase = Phase.CONSUMED;
        code = null;
        verifier = null;
        return new Exchange(config.tokenEndpoint, fields);
    }

    public synchronized void cancel() {
        phase = Phase.CLOSED;
        state = null;
        verifier = null;
        code = null;
    }
}
