package com.apple.android.music;

/** Geometry in window pixels; density and system inset handling stay in the UI layer. */
final class DialogPanePolicy {
    private DialogPanePolicy() {}
    static final class Pane {
        final float left, top, right, bottom;
        Pane(float left, float top, float right, float bottom) {
            this.left=left; this.top=top; this.right=right; this.bottom=bottom;
        }
        float width() { return right-left; }
        float height() { return bottom-top; }
        float centerX() { return (left+right)/2f; }
        float centerY() { return (top+bottom)/2f; }
    }
    private static float clamp(float x, float low, float high) {
        return Math.max(low, Math.min(high, x));
    }
    static Pane select(int width, int height, boolean vertical, float left, float top,
                       float right, float bottom) {
        float w=Math.max(0,width), h=Math.max(0,height);
        if (vertical) {
            float a=clamp(left,0,w), b=clamp(right,a,w);
            return a >= w-b ? new Pane(0,0,a,h) : new Pane(b,0,w,h);
        } else {
            float a=clamp(top,0,h), b=clamp(bottom,a,h);
            return a >= h-b ? new Pane(0,0,w,a) : new Pane(0,b,w,h);
        }
    }
}
