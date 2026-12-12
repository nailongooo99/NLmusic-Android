package com.apple.android.music;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import java.util.Locale;

/** Independent of Android: pinned bytes must match before a cache hit or native load. */
final class EffectIntegrityPolicy {
    private EffectIntegrityPolicy() {}
    static boolean verify(File file, String expected, long maxBytes) {
        if (file == null || expected == null || !file.isFile() || file.length() < 1 || file.length() > maxBytes)
            return false;
        if (!expected.matches("(?i)([a-f0-9]{32}|[a-f0-9]{64})")) return false;
        try {
            MessageDigest digest = MessageDigest.getInstance(expected.length() == 64 ? "SHA-256" : "MD5");
            long total = 0;
            try (FileInputStream input = new FileInputStream(file)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = input.read(buf)) != -1) {
                    total += n;
                    if (total > maxBytes) return false;
                    digest.update(buf, 0, n);
                }
            }
            if (total < 1) return false;
            StringBuilder actual = new StringBuilder();
            for (byte value : digest.digest())
                actual.append(String.format(Locale.ROOT, "%02x", value & 255));
            return actual.toString().equalsIgnoreCase(expected);
        } catch (IOException | GeneralSecurityException failure) {
            return false;
        }
    }
    static boolean allowedHost(String host) {
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        return host.equals("kugou.com") || host.endsWith(".kugou.com") ||
            host.equals("kgimg.com") || host.endsWith(".kgimg.com");
    }
}
