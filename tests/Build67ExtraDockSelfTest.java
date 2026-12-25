package com.apple.android.music;

public final class Build67ExtraDockSelfTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        check(KugouExtraMatchPolicy.score("海阔天空", "BEYOND", 324000,
            "海阔天空（MV）", "ＢＥＹＯＮＤ", 340000) >= 140, "title display alias and duration");
        check(KugouExtraMatchPolicy.score("歌曲", "甲/乙", 0, "歌曲", "乙", 0) == 125, "partial artist");
        check(KugouExtraMatchPolicy.score("歌曲", "甲", 1000, "歌曲", "乙", 1000) < 0, "unrelated artist");
        check(KugouExtraMatchPolicy.score("歌曲", "甲", 1000, "歌曲（现场）", "甲", 1000) < 0, "different live version");
        check(KugouExtraMatchPolicy.score("歌曲", "", 0, "歌曲", "乙", 0) == 100, "missing metadata");
        check(!PlayerDockPolicy.validLayer(0, 300), "zero layer");
        check(!PlayerDockPolicy.validLayer(Float.NaN, 300), "nonfinite layer");
        check(!PlayerDockPolicy.validLayer(0.5f, 300), "subpixel layer");
        check(PlayerDockPolicy.validLayer(300, 600), "normal layer");
        check(!PlayerDockPolicy.validRect(0, 0, 0, 20), "empty rect");
        check(!PlayerDockPolicy.validRect(Float.NaN, 0, 20, 20), "NaN rect");
        check(PlayerDockPolicy.validRect(0, 0, 100, 60), "normal rect");
        check(PlayerDockPolicy.clampDock(200, 0) == 0, "empty range guarded");
        check(PlayerDockPolicy.clampDock(200, 100) == 100, "oversize dock");
        check(PlayerDockPolicy.clampDock(0.5f, 100) == 1, "minimum dock");
        System.out.println("PASS Build67 metadata match and player docking boundary cases (14)");
    }
}
