package com.apple.android.music;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.ConnectException;
import java.net.SocketException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import javax.net.ssl.SSLException;

/** Stable business categories, independent of obfuscation or provider message text. */
final class LxHttpPolicy {
    static final Set<String> METHODS = Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
    static String status(int status) {
        if (status >= 200 && status < 300) return "HTTP_OK";
        return switch (status) {
            case 400 -> "HTTP_BAD_REQUEST";
            case 401 -> "HTTP_AUTH_REQUIRED";
            case 403 -> "HTTP_FORBIDDEN";
            case 404, 410 -> "HTTP_GONE";
            case 405 -> "HTTP_METHOD_UNSUPPORTED";
            case 429 -> "HTTP_RATE_LIMITED";
            case 500, 502, 503, 504 -> "HTTP_SERVER_TEMPORARY";
            default -> "HTTP_RESPONSE_" + status;
        };
    }
    static String failure(Throwable error) {
        Throwable cause = error;
        for (int i = 0; cause != null && i < 12; i++, cause = cause.getCause()) {
            if (cause instanceof RateLimited) return "HTTP_RATE_LIMITED";
            if (cause instanceof UnknownHostException) return "NETWORK_DNS";
            if (cause instanceof SSLException) return "NETWORK_TLS";
            if (cause instanceof SocketTimeoutException) return "NETWORK_TIMEOUT";
            if (cause instanceof ConnectException) return "NETWORK_CONNECT";
            if (cause instanceof SocketException) return "NETWORK_SOCKET";
            if (cause instanceof java.util.concurrent.CancellationException || cause instanceof InterruptedException)
                return "CANCELLED";
            if (cause.getCause() == cause) break;
        }
        return "REQUEST_FAILED";
    }
    static long retryAfterMs(String header, long wallNow) {
        if (header != null) {
            try {
                long seconds = Long.parseLong(header.trim());
                if (seconds >= 0) return Math.min(seconds, Long.MAX_VALUE / 2000) * 1000;
            } catch (NumberFormatException ignored) {}
            try {
                return Math.max(0, ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli() - wallNow);
            } catch (RuntimeException ignored) {}
        }
        return 30_000L;
    }
    static final class RateLimited extends IOException {
        RateLimited() { super("HTTP_RATE_LIMITED"); }
    }
}
