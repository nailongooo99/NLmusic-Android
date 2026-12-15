package com.apple.android.music;
import java.time.LocalDate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
public class Release33PolicySelfTest {
    static int checks;
    static void check(boolean value, String name) { if (!value) throw new AssertionError(name); checks++; }
    public static void main(String[] args) {
        check(Release33Policy.weekStart(LocalDate.parse("2026-12-14")).equals(LocalDate.parse("2026-12-14")), "Monday");
        check(Release33Policy.weekStart(LocalDate.parse("2026-12-20")).equals(LocalDate.parse("2026-12-14")), "Sunday");
        check(Release33Policy.weekStart(LocalDate.parse("2027-01-01")).equals(LocalDate.parse("2026-12-28")), "cross-year week");
        check(Release33Policy.trendStart(LocalDate.parse("2024-03-03")).equals(LocalDate.parse("2024-02-26")), "leap day");
        check(Release33Policy.trendStart(LocalDate.parse("2027-01-02")).equals(LocalDate.parse("2026-12-27")), "cross-year trend");
        for (int i=0; i<366; i++) {
            var day=LocalDate.parse("2024-01-01").plusDays(i);
            check(ChronoUnit.DAYS.between(Release33Policy.trendStart(day),day)==6, "exactly seven inclusive days");
        }
        check(Release33Policy.signDay(Instant.parse("2026-12-14T15:59:59Z").toEpochMilli()).equals("2026-12-14"), "before CN midnight");
        check(Release33Policy.signDay(Instant.parse("2026-12-14T16:00:00Z").toEpochMilli()).equals("2026-12-15"), "CN midnight");
        check(Release33Policy.cloudMore(0,100,100,201,null), "count continuation");
        check(!Release33Policy.cloudMore(200,1,100,201,null), "last page");
        check(!Release33Policy.cloudMore(0,0,100,201,true), "empty page termination");
        check(!Release33Policy.cloudMore(0,100,100,201,false), "explicit end");
        check(Release33Policy.cloudMore(0,50,100,-1,true), "explicit continuation");
        check(Release33Policy.cloudMore(0,100,100,-1,null), "unknown total full page");
        check(!Release33Policy.cloudMore(0,99,100,-1,null), "unknown total partial page");
        System.out.println("PASS " + checks + " calendar and cloud-pagination assertions");
    }
}
