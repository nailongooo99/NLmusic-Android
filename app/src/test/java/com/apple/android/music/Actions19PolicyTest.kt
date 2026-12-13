package com.apple.android.music

class Actions19PolicyTest {
    @org.junit.Test fun nativeIdsAndResponsivePanes() {
    val hash = "a".repeat(32)
    val kg = NativeTrackIds("1234", "", hash, "5678", "", "", "99")
    check(kg.kugouHash == hash && kg.kugouAudioId == "5678")
    check(kg.copy(audioId = "").kugouAudioId == null)
    check(kg.copy(hash = "").kugouHash == null)
    val mg = NativeTrackIds("song-1", "", "", "", "content-1", "copyright-1", "")
    check(mg.miguNativeId("2", "SQ") == "content-1|2|SQ")
    check(mg.copy(contentId = "").miguNativeId("2", "SQ") == null)
    check(mg.miguNativeId("invalid", "HQ") == null)
    check(LyricAnimation.fromStored("WAVE").label == "动感波光")
    check(LyricAnimation.fromStored("CLASSIC") == LyricAnimation.CLASSIC)
    check(ParallelPanePolicy.enabled(960f, 540f, false, false))
    check(!ParallelPanePolicy.enabled(480f, 320f, false, false))
    check(!ParallelPanePolicy.enabled(800f, 1200f, true, false))
    check(ParallelPanePolicy.enabled(800f, 1000f, true, true))
    check(!ParallelPanePolicy.enabled(Float.NaN, 1000f, false, false))
    val book = DialogPanePolicy.select(1600, 1200, true, 790f, 0f, 810f, 1200f, 32)
    check(book != null && book.width() == 758f && book.right <= 758f)
    val table = DialogPanePolicy.select(1100, 1800, false, 0f, 850f, 1100f, 860f, 24)
    check(table != null && table.top == 884f && table.height() == 916f)
    check(DialogPanePolicy.select(800, 600, true, 900f, 0f, 910f, 600f, 16) == null)
    check(DialogPanePolicy.select(800, 600, true, 500f, 0f, 300f, 600f, 16) == null)
    check(DialogPanePolicy.select(800, 600, true, Float.NaN, 0f, 400f, 600f, 16) == null)
    check(AdaptiveButtonLayout.fits(400, 2, 8, 32, 100))
    check(!AdaptiveButtonLayout.fits(200, 2, 8, 32, 100))

}

}
