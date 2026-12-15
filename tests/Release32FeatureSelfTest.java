package com.apple.android.music;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;

public final class Release32FeatureSelfTest {
    private static int checks = 0;
    private static void eq(Object actual, Object expected) {
        checks++;
        if (!Objects.equals(actual, expected)) throw new AssertionError("expected=" + expected + ", actual=" + actual);
    }
    private static void yes(boolean value) { eq(value, true); }
    public static void main(String[] args) {
        var first = LocalDate.of(2024, 2, 1);
        var last = LocalDate.of(2024, 4, 2);
        eq(Release32FeaturePolicy.lastPage(first, last), 1L);
        eq(Release32FeaturePolicy.chartDays(first, last, 0).size(), 31);
        eq(Release32FeaturePolicy.chartDays(first, last, 1).get(0), LocalDate.of(2024, 3, 3));
        eq(Release32FeaturePolicy.chartDays(first, last, 99).get(30), last);
        eq(Release32FeaturePolicy.chartDays(first, first, 0).size(), 1);
        eq(Release32FeaturePolicy.chartDays(last, first, 0).size(), 0);
        yes(Release32FeaturePolicy.chartDays(first, first.plusYears(50), Long.MAX_VALUE).size() <= 31);
        yes(Release32FeaturePolicy.chartDays(first, last, 0).contains(LocalDate.of(2024,2,29)));
        eq(Release32FeaturePolicy.matchedLyric("[00:01.12]Hello <em>WORLD</em> &amp; friends", "world"), "Hello WORLD & friends");
        eq(Release32FeaturePolicy.matchedLyric("[00:01]没有命中\n[00:02]我想念你", "想念"), "我想念你");
        eq(Release32FeaturePolicy.matchedLyric("unrelated lyric", "absent"), null);
        eq(Release32FeaturePolicy.matchedLyric("unrelated lyric", " "), null);
        yes(Release32FeaturePolicy.lyricWindow("0123456789关键词abcdefghij", "关键词", 8).contains("关键词"));
        yes(Release32FeaturePolicy.lyricWindow("prefix很长的关键词suffix", "很长的关键词", 2).contains("很长的关键词"));
        yes(Release32FeaturePolicy.lyricWindow("😀abc", "x", 1).startsWith("😀"));
        yes(Arrays.equals(Release32FeaturePolicy.previewClip(new long[][]{{30_000,90_000}}, 100_000), new long[]{30_000,50_000,1}));
        yes(Arrays.equals(Release32FeaturePolicy.previewClip(new long[][]{{-1,1000},{9000,20000}}, 10000), new long[]{9000,10000,1}));
        yes(Arrays.equals(Release32FeaturePolicy.previewClip(new long[][]{}, 10000), new long[]{0,10000,0}));
        yes(Arrays.equals(Release32FeaturePolicy.previewClip(new long[][]{}, 100000), new long[]{35000,55000,0}));
        eq(Release32FeaturePolicy.nextPreview(4,5,false,0), 0);
        eq(Release32FeaturePolicy.nextPreview(0,1,false,0), -1);
        eq(Release32FeaturePolicy.nextPreview(-1,5,true,0), -1);
        var choices = new HashSet<Integer>();
        for (int i=0;i<4;i++) choices.add(Release32FeaturePolicy.nextPreview(2,5,true,i));
        eq(choices, new HashSet<>(Arrays.asList(0,1,3,4)));
        yes(Release32FeaturePolicy.isArchiveCoverName("song.NLmusicFengmian"));
        yes(Release32FeaturePolicy.isArchiveCoverName("song.nlmusicfengmian"));
        eq(Release32FeaturePolicy.isArchiveCoverName("song.jpg"), false);
        eq(Release32FeaturePolicy.isArchiveCoverName("song.NLmusicFengmian.jpg"), false);
        eq(Release32FeaturePolicy.isArchiveCoverName(null), false);
        System.out.println("Release32 production Java policy: " + checks + " checks passed.");
    }
}
