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

    /** Choose a usable pane, accounting for the fold's bend-safe margin.
     * Return null for invalid or non-intersecting window coordinates. */
    static Pane select(int width, int height, boolean vertical, float left, float top,
                       float right, float bottom, int margin) {
        if (width <= 0 || height <= 0 || !Float.isFinite(left) || !Float.isFinite(top)
                || !Float.isFinite(right) || !Float.isFinite(bottom) || right < left || bottom < top)
            return null;
        float gap = Math.max(0, margin);
        if (vertical) {
            if (right < 0 || left > width || bottom <= 0 || top >= height) return null;
            left -= gap;
            right += gap;
        } else {
            if (bottom < 0 || top > height || right <= 0 || left >= width) return null;
            top -= gap;
            bottom += gap;
        }
        Pane pane = select(width, height, vertical, left, top, right, bottom);
        return pane.width() > 0 && pane.height() > 0 ? pane : null;
    }
}
