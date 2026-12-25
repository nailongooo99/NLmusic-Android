package com.apple.android.music;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Metadata-only match; never used to choose an audio playback source. */
final class KugouExtraMatchPolicy {
    private KugouExtraMatchPolicy() {}
    static String normalize(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC)
            .toLowerCase(Locale.ROOT).replaceAll("[\\p{P}\\p{Z}\\s]+", "");
    }
    static String title(String s) {
        String original = s == null ? "" : s;
        // Remove only common display annotations, not arbitrary song-title text.
        return normalize(original.replaceAll("(?i)[(（\\[【]\\s*(?:official(?:\\s+music)?\\s+video|mv|完整版|原版|官方版|正式版)\\s*[)）\\]】]", ""));
    }
    static Set<String> artists(String s) {
        Set<String> out = new HashSet<>();
        for (String part : (s == null ? "" : s).split("(?i)\\s*(?:[、,，/&+;；|]|\\bfeat\\.?\\s+|\\bft\\.?\\s+)\\s*")) {
            String n = normalize(part);
            if (!n.isEmpty()) out.add(n);
        }
        return out;
    }
    static int score(String title, String artist, long duration, String otherTitle, String otherArtist, long otherDuration) {
        String a = title(title), b = title(otherTitle);
        if (a.isEmpty() || !a.equals(b)) return -1;
        Set<String> x = artists(artist), y = artists(otherArtist);
        Set<String> overlap = new HashSet<>(x);
        overlap.retainAll(y);
        // Prefer shared performers; a same-title-only result is permissible only
        // if metadata is incomplete and the caller finds a unique candidate.
        if (!x.isEmpty() && !y.isEmpty() && overlap.isEmpty()) return -1;
        int score = 100 + (!x.isEmpty() && x.equals(y) ? 40 : !overlap.isEmpty() ? 25 : 0);
        if (duration > 0 && otherDuration > 0) {
            long delta = Math.abs(duration - otherDuration);
            if (delta <= Math.max(5000L, duration / 20)) score += 10;
            else if (delta <= Math.max(15000L, duration / 10)) score += 3;
        }
        return score;
    }
}
