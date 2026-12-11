package com.apple.android.music;

/** Runtime visual policy only: never changes a saved theme, playback or network state. */
final class GlassRenderPolicy {
    private GlassRenderPolicy() {}
    static boolean liveCapture(boolean visible, boolean realTimeRefraction, boolean settled) {
        // Scroll motion never removes the configured live material. Hidden pages still stop.
        return visible;
    }
}
