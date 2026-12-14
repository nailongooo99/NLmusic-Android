package com.apple.android.music;

import static com.apple.android.music.ImmersiveInteractionPolicy.Layout.*;
import static com.apple.android.music.ImmersiveInteractionPolicy.Drag.*;

public final class ImmersiveInteractionPolicyTest {
    private static int count;
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        count++;
    }
    public static void main(String[] args) {
        check(ImmersiveInteractionPolicy.layout(393, 873, 1, false, false, true) == OVERLAY_ART, "normal phone");
        check(ImmersiveInteractionPolicy.layout(320, 568, 1, false, false, true) == SCROLLING_ART, "compact phone");
        check(ImmersiveInteractionPolicy.layout(360, 800, 1.5f, false, false, true) == SCROLLING_ART, "large text");
        check(ImmersiveInteractionPolicy.layout(873, 393, 1, false, false, true) == SIDE_BY_SIDE, "landscape");
        check(ImmersiveInteractionPolicy.layout(600, 960, 1, false, false, true) == SIDE_BY_SIDE, "tablet");
        check(ImmersiveInteractionPolicy.layout(740, 880, 1, false, true, true) == SIDE_BY_SIDE, "book");
        check(ImmersiveInteractionPolicy.layout(393, 873, 1, false, true, false) == STACKED_ART, "tabletop");
        check(ImmersiveInteractionPolicy.layout(393, 480, 1, true, false, true) == OVERLAY_ART, "feed card");
        check(ImmersiveInteractionPolicy.layout(393, 320, 1, true, false, true) == SIDE_BY_SIDE, "compact wide feed");
        check(ImmersiveInteractionPolicy.layout(320, 240, 1, true, false, true) == SCROLLING_ART, "very short feed");
        check(ImmersiveInteractionPolicy.layout(320, 320, 1, true, false, true) == SCROLLING_ART, "short square feed");
        check(ImmersiveInteractionPolicy.layout(320, 500, 1.5f, true, false, true) == SCROLLING_ART, "feed large font");
        check(ImmersiveInteractionPolicy.dragDirection(2, 3, 8) == UNDECIDED, "tap jitter");
        check(ImmersiveInteractionPolicy.dragDirection(25, 4, 8) == HORIZONTAL, "forward seek");
        check(ImmersiveInteractionPolicy.dragDirection(-25, 4, 8) == HORIZONTAL, "reverse seek");
        check(ImmersiveInteractionPolicy.dragDirection(4, -25, 8) == VERTICAL, "upward pager");
        check(ImmersiveInteractionPolicy.dragDirection(-4, 25, 8) == VERTICAL, "downward pager");
        check(ImmersiveInteractionPolicy.dragDirection(Float.NaN, 25, 8) == UNDECIDED, "invalid pointer");
        check(ImmersiveInteractionPolicy.canCommitSeek(true,true,false,"songA","songA","uriA","uriA",120000,120000), "current seek");
        check(!ImmersiveInteractionPolicy.canCommitSeek(true,true,false,"songA","songB","uriA","uriB",120000,120000), "auto-next");
        check(!ImmersiveInteractionPolicy.canCommitSeek(true,true,false,"songA","songA","uriA","uriB",120000,120000), "source change");
        check(!ImmersiveInteractionPolicy.canCommitSeek(true,true,false,"songA","songA","uriA","uriA",120000,119999), "duration correction");
        check(!ImmersiveInteractionPolicy.canCommitSeek(true,false,false,"songA","songA","uriA","uriA",120000,120000), "not ready");
        check(!ImmersiveInteractionPolicy.canCommitSeek(true,true,true,"songA","songA","uriA","uriA",120000,120000), "resolving");
        check(!ImmersiveInteractionPolicy.canCommitSeek(false,true,false,"songA","songA","uriA","uriA",120000,120000), "inactive page");
        check(!ImmersiveInteractionPolicy.canCommitSeek(true,true,false,"songA","songA","uriA","uriA",0,0), "unknown duration");
        check(!ImmersiveInteractionPolicy.canCommitSeek(true,true,false,"songA","songA",null,null,120000,120000), "missing source");
        System.out.println("PASS " + count + " executable immersive layout / gesture / seek assertions");
    }
}
