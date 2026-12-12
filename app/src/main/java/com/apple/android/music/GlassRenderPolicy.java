package com.apple.android.music;

/** Visible material must stay live during gestures. Decoration is a separate policy. */
final class GlassRenderPolicy {
    private GlassRenderPolicy() {}
    static boolean liveCapture(boolean visible, boolean materialEnabled) {
        return visible && materialEnabled;
    }
}
