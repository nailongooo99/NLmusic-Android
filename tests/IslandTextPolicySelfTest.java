package com.apple.android.music;
public class IslandTextPolicySelfTest {
    private static void eq(String label, String actual, String expected) {
        if (!actual.equals(expected)) throw new AssertionError(label + ": " + actual + " != " + expected);
        System.out.println("PASS " + label);
    }
    public static void main(String[] args) {
        eq("CJK weight", IslandTextPolicy.take("你好世界测试", 3), "你好世");
        eq("Latin weight", IslandTextPolicy.take("abcdefghi", 3), "abcdef");
        eq("surrogate intact", IslandTextPolicy.take("🙂abc", 1), "🙂");
        eq("mixed budgets", IslandTextPolicy.take("中ab文", 2), "中ab");
        eq("short lyric no scrolling", IslandTextPolicy.window("你好", 3, 10), "你好");
        eq("initial long window", IslandTextPolicy.window("abcdefghi", 3, 0), "abcdef");
        eq("advance window", IslandTextPolicy.window("abcdefghi", 3, 2), "cdefgh");
        eq("emoji offset code point", IslandTextPolicy.window("🙂abcdefghi", 2, 1), "abcd");
        eq("empty input", IslandTextPolicy.window("", 5, 3), "");
        eq("invalid limit clamped", IslandTextPolicy.take("abc", 0), "ab");
    }
}
