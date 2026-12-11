package com.apple.android.music

class TargetedPlayerRegressionTest {
    @org.junit.Test fun offlinePolicies() {
    check(LxProtocol.md5Encoded("hello%20world") == "5eb63bbbe01eeed093cb22bb8f5acdc3")
    check(LxProtocol.md5Encoded("%E4%BD%A0%E5%A5%BD") == "7eca689f0d3389d9dea66ae112e5cfd7")
    check(LxProtocol.md5Encoded("a%2Bb") == "65c884f742c8591808a121a828bc09f8")
    check(LxProtocol.qqNumericId("123456") == 123456L)
    check(LxProtocol.qqMid("001AbcDefGH") != null)
    check(LxProtocol.qqMid("1234567890") == null)
    check(LxProtocol.displaySize(1048576) == "1.00 MiB")
    check(LxProtocol.displaySize(0) == "0 B")
    println("PASS LX Java native digest / numeric QQ identifiers / size fixtures")
    check(QishuiScenePolicy.key(0, "scene_mode_bath") == "scene:0:scene_mode_bath")
    check(QishuiScenePolicy.key(-1, "bad") == null)
    check(QishuiScenePolicy.id("scene:202:scene_mode_run") == 202L)
    check(normalizeQishuiFeedMode("unknown") == "default")
    check(normalizeQishuiFeedMode("scene:202:scene_mode_run") == "scene:202:scene_mode_run")
    check(QishuiFeedSession("fresh").requests == 0)
    println("PASS Coda-compatible scene keys and per-session state")
    check(BrushFeedWindow.dropCount(24, 22) == 0)
    check(BrushFeedWindow.dropCount(150, 140) == 116)
    check(BrushFeedWindow.dropCount(150, -1) == 0)
    var size = 24
    repeat(100) {
        size += 12
        val selected = size - 14
        val drop = BrushFeedWindow.dropCount(size, selected)
        check(drop <= selected)
        size -= drop
        check(size <= 128)
    }
    println("PASS 100 pagination windows / preserve selected track")
    val lines = listOf(LyricLine(0L, "intro"), LyricLine(60_000L, "hello world", listOf(
        LyricWord("hello ",60_000L,500L), LyricWord("world",60_500L,500L))),
        LyricLine(89_500L, "end", listOf(LyricWord("end",89_500L,1000L))), LyricLine(90_000L,"outside"))
    val clip = PreviewLyricsPolicy.clip(lines,60_000L,30_000L,30_000L)
    check(clip.size == 2 && clip[0].startMs == 0L && clip[0].words.last().startMs == 500L)
    check(clip[1].words.single().durationMs == 500L)
    check(PreviewLyricsPolicy.clip(lines,-1L,30_000L,30_000L).isEmpty())
    check(PreviewLyricsPolicy.clip(lines,60_000L,30_000L,180_000L).isEmpty())
    check(PreviewLyricsPolicy.clip(lines,Long.MAX_VALUE,30_000L,30_000L).isEmpty())
    println("PASS 30-second preview timebase / timed word clipping / invalid range")
    val report = CrashReportRedaction.clean("https://example.org/path?token=hidden\nCookie: sessionid=PRIVATE\nBearer xyz-secret\njava.lang.IllegalStateException")
    check("PRIVATE" !in report && "xyz-secret" !in report && "example.org" !in report)
    check("java.lang.IllegalStateException" in report)
    println("PASS crash diagnostic redaction")
}
}
