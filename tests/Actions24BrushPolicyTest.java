package com.apple.android.music;
public final class Actions24BrushPolicyTest {
    static int cases;
    static void expect(boolean result, boolean wanted) {
        if (result != wanted) throw new AssertionError("case " + cases);
        cases++;
    }
    public static void main(String[] args) {
        expect(BrushPreloadPolicy.allow(0, 19999, 180000, false), false);
        expect(BrushPreloadPolicy.allow(0, 20000, 180000, false), true);
        expect(BrushPreloadPolicy.allow(12000, 20000, 180000, true), true);
        expect(BrushPreloadPolicy.allow(12000, 19999, 180000, true), false);
        expect(BrushPreloadPolicy.allow(175000, 180000, 180000, false), true);
        expect(BrushPreloadPolicy.allow(180000, 180000, 180000, false), false);
        expect(BrushPreloadPolicy.allow(0, 0, -1, false), false);
        expect(BrushPreloadPolicy.fresh(44999, false, true), true);
        expect(BrushPreloadPolicy.fresh(45000, false, true), false);
        expect(BrushPreloadPolicy.fresh(0, true, false), false);
        expect(BrushPreloadPolicy.fresh(500000, true, true), true);
        expect(BrushPreloadPolicy.fresh(-1, false, true), false);
        System.out.println("PASS " + cases + " executable two-song preload budget and freshness assertions");
    }
}
