package com.apple.android.music;

/** Runtime visual policy only: never changes a saved theme, playback or network state. */
final class GlassRenderPolicy {
    private GlassRenderPolicy() {}
    static boolean liveCapture(boolean visible, boolean realTimeRefraction, boolean settled) {
        // Non-refractive materials remain inexpensive. Pause live GPU capture
        // during scrolling/transition, then restore the user's glass style at idle.
        return visible && (!realTimeRefraction || settled);
    }
}
