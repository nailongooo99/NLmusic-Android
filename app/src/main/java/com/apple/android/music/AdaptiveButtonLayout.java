package com.apple.android.music;

/** Shared width policy in physical pixels, measured with the current UI/font density. */
final class AdaptiveButtonLayout {
    private AdaptiveButtonLayout() {}
    static boolean fits(int available, int itemCount, int gap, int padding, int widestLabel) {
        if (available <= 0 || itemCount <= 0 || gap < 0 || padding < 0 || widestLabel < 0) return false;
        long needed = (long) itemCount * ((long) widestLabel + padding)
                + (long) (itemCount - 1) * gap;
        return needed <= available;
    }
}
