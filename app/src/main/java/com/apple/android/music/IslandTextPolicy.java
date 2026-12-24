package com.apple.android.music;

/** Unicode-safe, CJK-weighted island character budget (one CJK glyph = two ASCII units). */
public final class IslandTextPolicy {
    private IslandTextPolicy() {}
    private static int weight(int cp) {
        if (Character.isWhitespace(cp)) return 1;
        Character.UnicodeScript script = Character.UnicodeScript.of(cp);
        return script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.HIRAGANA ||
            script == Character.UnicodeScript.KATAKANA || script == Character.UnicodeScript.HANGUL || cp > 0xffff ? 2 : 1;
    }
    public static String take(String value, int chars) {
        int limit = Math.max(1, Math.min(64, chars)) * 2, used = 0, end = 0;
        while (end < value.length()) {
            int cp = value.codePointAt(end), w = weight(cp);
            if (used + w > limit) break;
            used += w;
            end += Character.charCount(cp);
        }
        return value.substring(0, end);
    }
    public static String window(String value, int chars, int step) {
        if (take(value, chars).equals(value) || step <= 0) return take(value, chars);
        int length = value.codePointCount(0, value.length());
        int offset = value.offsetByCodePoints(0, step % length);
        return take(value.substring(offset) + " · " + value.substring(0, offset), chars);
    }
}
