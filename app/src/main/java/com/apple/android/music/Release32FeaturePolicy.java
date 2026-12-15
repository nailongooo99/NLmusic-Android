package com.apple.android.music;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Pure, platform-independent policies shared by the six targeted features and offline tests. */
final class Release32FeaturePolicy {
    static final int DAYS_PER_PAGE = 31;
    static final String COVER_EXTENSION = "NLmusicFengmian";
    private static final Pattern MARKUP = Pattern.compile("</?(?:em|b|strong|span)(?:\\s[^>]*)?>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TIMESTAMPS = Pattern.compile("\\[(?:\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?|\\d+,\\d+)\\]");
    private Release32FeaturePolicy() {}

    static long lastPage(LocalDate first, LocalDate last) {
        return Math.max(0, ChronoUnit.DAYS.between(first, last)) / DAYS_PER_PAGE;
    }

    static List<LocalDate> chartDays(LocalDate first, LocalDate last, long page) {
        if (last.isBefore(first)) return List.of();
        long index = Math.max(0, Math.min(page, lastPage(first, last)));
        LocalDate start = first.plusDays(index * DAYS_PER_PAGE);
        int count = (int) Math.min(DAYS_PER_PAGE, ChronoUnit.DAYS.between(start, last) + 1);
        List<LocalDate> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) result.add(start.plusDays(i));
        return result;
    }

    static String cleanLyric(String raw) {
        String bounded = raw.substring(0, Math.min(8192, raw.length()));
        return TIMESTAMPS.matcher(MARKUP.matcher(bounded).replaceAll("")).replaceAll("")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").strip();
    }

    static int indexOfIgnoreCase(String text, String query) {
        if (query.isEmpty()) return -1;
        for (int i = 0; i <= text.length() - query.length(); i++)
            if (text.regionMatches(true, i, query, 0, query.length())) return i;
        return -1;
    }

    static String matchedLyric(String raw, String query) {
        String word = query.strip();
        if (word.isEmpty()) return null;
        for (String line : cleanLyric(raw).split("\\R")) {
            String candidate = line.strip();
            if (indexOfIgnoreCase(candidate, word) >= 0) return candidate;
        }
        return null;
    }

    static String lyricWindow(String text, String query, int limit) {
        limit = Math.max(1, limit);
        if (text.length() <= limit) return text;
        String word = query.strip();
        int hit = indexOfIgnoreCase(text, word);
        int width = hit < 0 ? limit : Math.max(limit, word.length());
        int start = hit < 0 ? 0 : Math.max(0, Math.min(hit - Math.min(4, width - word.length()), Math.max(0, text.length() - width)));
        int end = Math.min(text.length(), start + width);
        // Never split a UTF-16 surrogate pair when cutting an emoji or supplementary character.
        if (start > 0 && Character.isLowSurrogate(text.charAt(start))) start--;
        if (end < text.length() && end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) end++;
        return (start > 0 ? "…" : "") + text.substring(start, end) + (end < text.length() ? "…" : "");
    }

    /** Returns start, end, actual chorus flag. Invalid segments cannot overflow arithmetic. */
    static long[] previewClip(long[][] segments, long durationMs) {
        long limit = durationMs > 0 ? durationMs : Long.MAX_VALUE;
        long[][] sorted = Arrays.copyOf(segments, segments.length);
        Arrays.sort(sorted, Comparator.comparingLong(a -> a[0]));
        for (long[] segment : sorted) {
            long start = segment[0], end = segment[1];
            if (start < 0 || end <= start || start >= limit) continue;
            long length = Math.min(20_000L, Math.min(end - start, limit - start));
            if (length >= 1_000L) return new long[]{start, start + length, 1};
        }
        long start = durationMs > 0 ? Math.min((long)(durationMs * .35), Math.max(0L, durationMs - 15_000L)) : 0L;
        return new long[]{start, start + Math.min(20_000L, limit - start), 0};
    }

    /** A uniform random choice among count-1 options skips the current index. */
    static int nextPreview(int index, int count, boolean random, int choice) {
        if (count < 2 || index < 0 || index >= count) return -1;
        if (!random) return (index + 1) % count;
        if (choice < 0 || choice >= count - 1) return -1;
        return choice >= index ? choice + 1 : choice;
    }

    static boolean isArchiveCoverName(String name) {
        return name != null && name.toLowerCase(Locale.ROOT)
                .endsWith("." + COVER_EXTENSION.toLowerCase(Locale.ROOT));
    }
}
