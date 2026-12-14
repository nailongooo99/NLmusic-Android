package com.apple.android.music;

/** Coarse artwork contrast; no screenshot capture, shader readback or per-frame bitmap work. */
final class BrushContrastPolicy {
    static final int DARK_SURFACE = 0xFF202024;
    static final int LIGHT_SURFACE = 0xFFF5F5F7;
    static final int DARK_TEXT = 0xFF17171B;
    static final int LIGHT_TEXT = 0xFFFFFFFF;
    private static final double[] STOPS = {0,.35,.65,1};
    private static final double[] OPACITY = {101./255,8./255,85./255,233./255};
    private BrushContrastPolicy() {}

    private static double linear(double c) {
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
    static double luminance(int argb) {
        return .2126 * linear(((argb >>> 16) & 255) / 255.0)
             + .7152 * linear(((argb >>> 8) & 255) / 255.0)
             + .0722 * linear((argb & 255) / 255.0);
    }
    static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);
    }
    /** The cover sample chooses the opacity; even an unexpected white pixel behind
     * the darkest stage is protected by the minimum local veil. */
    static double controlVeil(double luminance) {
        double l = Double.isFinite(luminance) ? Math.max(0, Math.min(1,luminance)) : 0.5;
        return .88 + .08 * l;
    }
    static double iconAlpha(double luminance) {
        double l = Double.isFinite(luminance) ? Math.max(0, Math.min(1,luminance)) : 0.5;
        return .75 + .10 * l;
    }
    static int controlComposite(int fg, int bg, double alpha) {
        int result = 0xff000000;
        for (int shift : new int[]{0,8,16}) {
            int a = (fg >>> shift) & 255, b = (bg >>> shift) & 255;
            result |= ((int)Math.round(a * alpha + b * (1-alpha))) << shift;
        }
        return result;
    }
    static int surface(double backdropLuminance) {
        double value = Double.isFinite(backdropLuminance)
            ? Math.max(0, Math.min(1, backdropLuminance)) : 0;
        // The surface itself stays legible even on high-variance artwork.
        return (luminance(LIGHT_SURFACE)+.05)/(value+.05) >=
               (value+.05)/(luminance(DARK_SURFACE)+.05)
             ? LIGHT_SURFACE : DARK_SURFACE;
    }
    static int foreground(int surface) {
        return surface == LIGHT_SURFACE ? DARK_TEXT : LIGHT_TEXT;
    }
    /** Same black veil stops as BrushImmersiveBackdrop. */
    static double shade(double y) {
        double v = Math.max(0, Math.min(1,y));
        for (int i=1;i<STOPS.length;i++) {
            if (v <= STOPS[i]) {
                double t=(v-STOPS[i-1])/(STOPS[i]-STOPS[i-1]);
                return OPACITY[i-1]+(OPACITY[i]-OPACITY[i-1])*t;
            }
        }
        return OPACITY[3];
    }
    static int shaded(int argb,double y) {
        double k=1-shade(y);
        int r=(int)Math.round(((argb>>>16)&255)*k);
        int g=(int)Math.round(((argb>>>8)&255)*k);
        int b=(int)Math.round((argb&255)*k);
        return 0xff000000 | (r<<16) | (g<<8) | b;
    }
    /** Match the brush page's theme veil; controls have independent opaque contrast surfaces. */
    static int themed(int argb, double y, boolean dark) {
        double v = Math.max(0, Math.min(1,y));
        double[] opacity = {.72,.82,.86,.94};
        double alpha = opacity[3];
        for (int i=1;i<STOPS.length;i++) {
            if (v <= STOPS[i]) {
                alpha = opacity[i-1]+(opacity[i]-opacity[i-1])*(v-STOPS[i-1])/(STOPS[i]-STOPS[i-1]);
                break;
            }
        }
        int target = dark ? 0 : 255;
        int r=(int)Math.round(((argb>>>16)&255)*(1-alpha)+target*alpha);
        int g=(int)Math.round(((argb>>>8)&255)*(1-alpha)+target*alpha);
        int b=(int)Math.round((argb&255)*(1-alpha)+target*alpha);
        return 0xff000000 | (r<<16) | (g<<8) | b;
    }
    /** Map a normalized destination coordinate back into a center-cropped source. */
    static int sourceCoordinate(double normalized, int sourceSize, double visibleSize) {
        if(sourceSize<=0) return 0;
        double span=Math.max(1,Math.min(sourceSize,visibleSize));
        double value=(sourceSize-span)*.5+Math.max(0,Math.min(1,normalized))*span;
        return Math.max(0,Math.min(sourceSize-1,(int)value));
    }
}
