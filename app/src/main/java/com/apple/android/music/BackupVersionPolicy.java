package com.apple.android.music;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;

/** Full immutable snapshots with content integrity; history is scoped to an installation. */
final class BackupVersionPolicy {
    private static final Pattern NAME = Pattern.compile(
        "NLmusic-([0-9]{13})-([a-f0-9]{12})-([a-f0-9]{64})-([a-f0-9]{8})\\.json");
    static final int RECENT = 12;
    static final int DAYS = 7;
    private BackupVersionPolicy() {}

    static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder(64);
            for (byte b : digest) result.append(String.format(Locale.ROOT, "%02x", b & 255));
            return result.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
    static String name(long millis, String lineage, String digest, String nonce) {
        String value = "NLmusic-" + millis + "-" + lineage + "-" + digest + "-" + nonce + ".json";
        if (!isVersion(value)) throw new IllegalArgumentException("Invalid snapshot name");
        return value;
    }
    static boolean isVersion(String value) { return value != null && NAME.matcher(value).matches(); }
    static boolean matches(String name, byte[] bytes) {
        return isVersion(name) && digest(name).equals(sha256(bytes));
    }
    static long time(String value) {
        Matcher m = NAME.matcher(value);
        return m.matches() ? Long.parseLong(m.group(1)) : 0L;
    }
    static String lineage(String value) {
        Matcher m = NAME.matcher(value);
        return m.matches() ? m.group(2) : "";
    }
    static String digest(String value) {
        Matcher m = NAME.matcher(value);
        return m.matches() ? m.group(3) : "";
    }
    /** Keep 12 newest snapshots plus one per UTC day for 7 different days.
     * Other installations and arbitrary documents are never pruned. */
    static List<String> prune(List<String> names, String owner) {
        List<String> owned = new ArrayList<>();
        for (String name : names) if (isVersion(name) && lineage(name).equals(owner)) owned.add(name);
        owned.sort((a,b) -> {
            int c = Long.compare(time(b), time(a));
            return c != 0 ? c : b.compareTo(a);
        });
        Set<Long> days = new HashSet<>();
        List<String> remove = new ArrayList<>();
        for (int i=0; i<owned.size(); i++) {
            String name = owned.get(i);
            long day = time(name) / 86_400_000L;
            boolean keepDay = days.size() < DAYS && days.add(day);
            if (i >= RECENT && !keepDay) remove.add(name);
        }
        return remove;
    }
}
