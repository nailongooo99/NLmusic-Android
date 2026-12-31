package com.apple.android.music;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;

/** Full download response framing. A partial range must never be published as a complete file. */
final class MediaTransferPolicy {
    private static final Pattern RANGE = Pattern.compile("bytes 0-([0-9]+)/([0-9]+)", Pattern.CASE_INSENSITIVE);
    static boolean completeResponse(int status, String range, String length) {
        if (status == 200) return range == null || range.isBlank();
        if (status != 206 || range == null) return false;
        Matcher match = RANGE.matcher(range.trim());
        if (!match.matches()) return false;
        try {
            long end = Long.parseLong(match.group(1)), total = Long.parseLong(match.group(2));
            return total > 0 && end == total - 1 && (length == null || Long.parseLong(length.trim()) == total);
        } catch (NumberFormatException ignored) { return false; }
    }
    static boolean errorType(String type) {
        String mime = type == null ? "" : type.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return mime.equals("text/html") || mime.equals("application/xhtml+xml") || mime.equals("application/json")
            || mime.equals("text/json") || mime.endsWith("+json") || mime.equals("application/xml") || mime.equals("text/xml");
    }
    static boolean completeBytes(long bytes, Long expected) {
        return bytes > 0 && (expected == null || expected < 0 || bytes == expected);
    }
}
