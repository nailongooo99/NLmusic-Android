package com.apple.android.music;

import java.util.Objects;

/** Window and gesture decisions shared by full player and feed. No Android dependencies. */
public final class ImmersiveInteractionPolicy {
    private ImmersiveInteractionPolicy() {}

    public enum Layout { OVERLAY_ART, SCROLLING_ART, SIDE_BY_SIDE, STACKED_ART }
    public enum Drag { UNDECIDED, HORIZONTAL, VERTICAL }

    public static Layout layout(float widthDp, float heightDp, float fontScale,
                                boolean embedded, boolean split, boolean verticalHinge) {
        if (split) return verticalHinge ? Layout.SIDE_BY_SIDE : Layout.STACKED_ART;
        if (widthDp >= 600f || (widthDp > heightDp && widthDp >= 360f)) {
            return Layout.SIDE_BY_SIDE;
        }
        boolean compact = heightDp < (embedded ? 360f : 640f) || fontScale > 1.25f;
        if (compact) {
            return Layout.SCROLLING_ART;
        }
        return Layout.OVERLAY_ART;
    }

    public static Drag dragDirection(float dx, float dy, float touchSlop) {
        float x = Math.abs(dx), y = Math.abs(dy);
        if (!Float.isFinite(x) || !Float.isFinite(y) || Math.max(x, y) < Math.max(0.01f, touchSlop)) {
            return Drag.UNDECIDED;
        }
        return y > x ? Drag.VERTICAL : Drag.HORIZONTAL;
    }

    /** Check the real source again at commit time, not merely at gesture start. */
    public static boolean canCommitSeek(boolean enabled, boolean ready, boolean resolving,
                                        Object expectedOrigin, Object actualOrigin,
                                        Object expectedSource, Object actualSource,
                                        int expectedDuration, int actualDuration) {
        return enabled && ready && !resolving && expectedDuration > 0 &&
            expectedDuration == actualDuration && expectedSource != null &&
            Objects.equals(expectedOrigin, actualOrigin) && Objects.equals(expectedSource, actualSource);
    }
}
