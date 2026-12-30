package com.apple.android.music;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class DesktopLyricWrapPolicyTest {
    private static void eq(int[] expected, int[] actual) {
        if (!Arrays.equals(expected, actual))
            throw new AssertionError(Arrays.toString(expected) + " != " + Arrays.toString(actual));
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError("Lyric wrap invariant failed");
    }

    public static void main(String[] args) {
        String continuous = DesktopLyricWrapPolicy.CONTINUE;
        String jump = DesktopLyricWrapPolicy.JUMP;
        eq(new int[]{0, 1}, DesktopLyricWrapPolicy.visibleIndices(0, 5, 2, continuous));
        eq(new int[]{2, 1}, DesktopLyricWrapPolicy.visibleIndices(1, 5, 2, continuous));
        eq(new int[]{2, 3}, DesktopLyricWrapPolicy.visibleIndices(2, 5, 2, continuous));
        eq(new int[]{4, 3}, DesktopLyricWrapPolicy.visibleIndices(3, 5, 2, continuous));
        eq(new int[]{4}, DesktopLyricWrapPolicy.visibleIndices(4, 5, 2, continuous));
        eq(new int[]{2, 3}, DesktopLyricWrapPolicy.visibleIndices(3, 4, 2, continuous));
        eq(new int[]{2, 1, 3, 4}, DesktopLyricWrapPolicy.visibleIndices(1, 5, 4, continuous));
        eq(new int[]{1, 2}, DesktopLyricWrapPolicy.visibleIndices(1, 5, 2, jump));
        eq(new int[]{3}, DesktopLyricWrapPolicy.visibleIndices(3, 5, 1, continuous));
        eq(new int[0], DesktopLyricWrapPolicy.visibleIndices(-1, 5, 2, continuous));
        eq(new int[0], DesktopLyricWrapPolicy.visibleIndices(0, 0, 2, continuous));
        check(jump.equals(DesktopLyricWrapPolicy.normalize(null)));
        check(jump.equals(DesktopLyricWrapPolicy.normalize("unknown")));
        check(continuous.equals(DesktopLyricWrapPolicy.normalize(continuous)));
        int cases = 0;
        for (int count = 0; count <= 100; count++) {
            for (int allowed = 1; allowed <= 5; allowed++) {
                for (String mode : new String[]{jump, continuous}) {
                    // Deliberately visit indices backwards: output must not depend on playback history.
                    for (int active = count; active >= -1; active--) {
                        int[] indices = DesktopLyricWrapPolicy.visibleIndices(active, count, allowed, mode);
                        if (active < 0 || active >= count) check(indices.length == 0);
                        else {
                            check(indices.length >= 1 && indices.length <= allowed);
                            int slot = continuous.equals(mode) && allowed >= 2 && active % 2 == 1 ? 1 : 0;
                            check(indices[slot] == active);
                            Set<Integer> unique = new HashSet<>();
                            for (int index : indices) check(index >= 0 && index < count && unique.add(index));
                            if (slot == 1 && active + 1 < count) check(indices[0] == active + 1);
                            if (slot == 0 && allowed >= 2 && active + 1 < count) check(indices[1] == active + 1);
                        }
                        cases++;
                    }
                }
            }
        }
        System.out.println("PASS: " + cases + " desktop lyric index/seek/mode cases");
    }
}
