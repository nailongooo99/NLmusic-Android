package com.apple.android.music;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

/** Calendar boundaries and bounded cloud paging; shared with offline tests. */
final class Release33Policy {
    private Release33Policy() {}
    static LocalDate weekStart(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
    static LocalDate trendStart(LocalDate day) { return day.minusDays(6); }
    static String signDay(long epochMs) {
        return Instant.ofEpochMilli(epochMs).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate().toString();
    }
    static boolean cloudMore(int offset, int rows, int limit, int count, Boolean hasMore) {
        if (rows <= 0 || offset < 0 || limit <= 0) return false;
        return hasMore != null ? hasMore : count >= 0 ? (long)offset + rows < count : rows >= limit;
    }
}
