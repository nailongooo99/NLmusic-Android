package com.apple.android.music;

import java.util.Arrays;

/** Chooses the visible cue order from the absolute active index, including after seeks. */
public final class DesktopLyricWrapPolicy {
    public static final String JUMP = "jump";
    public static final String CONTINUE = "continue";

    private DesktopLyricWrapPolicy() {}

    public static String normalize(String mode) {
        return CONTINUE.equals(mode) ? CONTINUE : JUMP;
    }

    public static boolean alternating(String mode, int allowed) {
        return CONTINUE.equals(mode) && allowed >= 2;
    }

    public static int[] visibleIndices(int active, int count, int allowed, String mode) {
        if (active < 0 || active >= count || allowed < 1) return new int[0];
        int limit = Math.min(5, allowed);
        int[] result = new int[Math.min(limit, count)];
        int used = 0;
        if (alternating(mode, limit) && (active & 1) == 1) {
            // While the lower cue is sung, preview the next cue above it.
            // At the end of a song retain the previous cue so the lower cue does not jump.
            result[used++] = active + 1 < count ? active + 1 : active - 1;
            result[used++] = active;
            for (int next = active + 2; next < count && used < result.length; next++) {
                result[used++] = next;
            }
        } else {
            for (int next = active; next < count && used < result.length; next++) {
                result[used++] = next;
            }
        }
        return Arrays.copyOf(result, used);
    }
}
