package com.apple.android.music
class Actions18PolicyTest {
    @org.junit.Test fun nativeMetadataAndPreviewPolicies() {
    val hash = "a".repeat(32)
    val kg = NativeTrackIds("12345", "", hash, "6789", "", "", "110")
    check(kg.kugouHash == hash && kg.kugouAudioId == "6789")
    check(kg.copy(hash = "").kugouHash == null)
    check(kg.copy(audioId = "", libraryId = hash).kugouAudioId == null)
    val mg = NativeTrackIds("song123", "", "", "", "content123", "copyright123", "")
    check(mg.miguNativeId("2", "SQ") == "content123|2|SQ")
    check(mg.copy(contentId = "").miguNativeId("2", "SQ") == null)
    check(mg.miguNativeId("", "SQ") == null)
    check(formatPlayCount(0) == "0" && formatPlayCount(12500) == "1.3万" && formatPlayCount(100000000) == "1.0亿")
    check(PreviewDurationPolicy.shouldBlock(false, true, 0, 0))
    check(PreviewDurationPolicy.shouldBlock(false, false, 30000, 180000))
    check(PreviewDurationPolicy.shouldBlock(false, false, 44000, 180000))
    check(!PreviewDurationPolicy.shouldBlock(true, true, 30000, 180000))
    check(!PreviewDurationPolicy.shouldBlock(false, false, 30000, 30000))
    check(!PreviewDurationPolicy.shouldBlock(false, false, 0, 180000))

}

}
