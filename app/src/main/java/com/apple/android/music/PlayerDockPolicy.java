package com.apple.android.music;

/** Finite geometry policy for the independently measured player and dock. */
final class PlayerDockPolicy {
    private PlayerDockPolicy() {}
    static boolean validLayer(float width, float height) {
        return Float.isFinite(width) && Float.isFinite(height) && width >= 1f && height >= 1f;
    }
    static boolean validRect(float left, float top, float right, float bottom) {
        return Float.isFinite(left) && Float.isFinite(top) && Float.isFinite(right) && Float.isFinite(bottom)
            && Float.isFinite(right-left) && Float.isFinite(bottom-top) && right > left && bottom > top
            && Float.isFinite(left + (right-left)/2f) && Float.isFinite(top + (bottom-top)/2f);
    }
    static float clampDock(float dock, float layer) {
        if (!Float.isFinite(layer) || layer < 1f) return 0f;
        if (!Float.isFinite(dock)) return layer;
        return Math.min(layer, Math.max(1f, dock));
    }
}
