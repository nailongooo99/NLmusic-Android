package com.apple.android.music

/** Real Kotlin/JVM assertions; no Android classes or mocked screenshots. */
fun main() {
    var count = 0
    fun verify(name: String, actual: Boolean) {
        check(actual) { name }
        count++
        println("PASS $name")
    }
    // The provided screenshot shows the provider's raw JSON/metadata mixed with LRC text.
    val screenshot = """{"tx":"Atonevoom@海盗电台", "t":209346, "c":[{"tx":"特别鸣谢"}]}
[02:17.13]怎么做回甲乙丙丁
[02:21.09]难道 非要耗尽 所有委屈
[02:24.54]再赔上这一条烂命
[02:28.50]爱情 这场酷刑 教人看清"""
    val lines = LyricsParser.parse(screenshot)
    verify("screenshot strips provider JSON", lines.size == 4 && lines.none { it.text.contains("\"tx\"") || it.text.contains("\"t\"") })
    verify("screenshot strips literal timestamps", lines[0].text == "怎么做回甲乙丙丁" && lines[0].startMs == 137130L)
    verify("song line active playback", LyricsParser.activeIndex(lines, 141100L) == 1 && LyricsParser.activeIndex(lines, 800L) == -1)
    val consecutive = LyricsParser.parse("[00:01.20][00:02.10]唱[00:03.40]跳\n[ar:artist]\n[offset:200]")
    verify("repeated tag expands both timestamp references", consecutive.map { it.startMs } == listOf(1400L, 2300L, 3600L))
    verify("LRC text no metadata", consecutive.map { it.text } == listOf("唱", "唱", "跳"))
    val yrc = LyricsParser.parse("[1000,800](1000,300,0)你(1300,500,0)好", LyricFormat.YRC)
    verify("YRC absolute per-word timings", yrc.single().words.map { it.startMs } == listOf(1000L,1300L))
    verify("YRC word-to-text consistency", yrc.single().words.joinToString("") { it.text } == "你好" && yrc.single().text == "你好")
    val qrc = LyricsParser.parse("[2000,1000]缘(2000,300)分(2300,700)", LyricFormat.QRC)
    verify("QRC suffix word timing", qrc.single().words.map { it.text to it.startMs } == listOf("缘" to 2000L, "分" to 2300L))
    val krc = LyricsParser.parse("[3000,800]<0,300,0>天<300,500,0>空", LyricFormat.KRC)
    verify("KRC relative word timing", krc.single().words.map { it.startMs } == listOf(3000L, 3300L))
    val kuwo = LyricsParser.parse("[00:04.000]<0,300>每<300,400>天", LyricFormat.LRCX)
    verify("Kuwo relative word timing", kuwo.single().words.map { it.startMs } == listOf(4000L, 4300L))
    val migu = LyricsParser.parse("[4500,800]mi(4500,400)gu(4900,400)", LyricFormat.MRC)
    verify("Migu absolute word timing", migu.single().words.map { it.startMs } == listOf(4500L, 4900L))
    verify("translation aligns by original timeline", LyricsParser.translated(yrc, "[00:01.00]Hello").single().translation == "Hello")
    verify("romanization aligns by original timeline", LyricsParser.romanized(yrc, "[00:01.00]Ni hao").single().romanization == "Ni hao")
    verify("unknown un-timestamped content not displayed", LyricsParser.parse("JSON raw lyrics\n{\"tx\":\"x\"}").isEmpty())
    // A complete provider response can be one long physical line. The former
    // .take(32) consumed only the first 32 timestamp tokens.
    val contiguous = (0 until 180).joinToString("") { i ->
        "[${(i / 60).toString().padStart(2, '0')}:${(i % 60).toString().padStart(2, '0')}.00]完整歌词$i"
    }
    val unbroken = LyricsParser.parse(contiguous)
    verify("180 contiguous LRC timestamps are all parsed", unbroken.size == 180)
    verify("last verse is not truncated", unbroken.last().text == "完整歌词179" && unbroken.last().startMs == 179000L)
    verify("late playback picks late lyric", LyricsParser.activeIndex(unbroken, 175500L) == 175)

    val veryLongTrack = (0 until 20_050).joinToString("\n") { i ->
        "[${(i / 60).toString().padStart(3, '0')}:${(i % 60).toString().padStart(2, '0')}.00]行$i"
    }
    val longRows = LyricsParser.parse(veryLongTrack)
    verify("more than 20000 valid LRC lines supported", longRows.size == 20_050)
    verify("last line of long timeline survives", longRows.last().text == "行20049")

    val jsonSuffix = LyricsParser.parse("[00:01.00]前段{\"tx\":\"metadata\"}[00:02.00]后段")
    verify("one malformed JSON segment does not kill other lyrics", jsonSuffix.map { it.text } == listOf("前段", "后段"))

    val duet = LyricsParser.parse("[00:05.00]第一人\n[00:05.00]第二人\n[00:05.00]第一人")
    verify("two singers at same timestamp preserved", duet.size == 2)
    verify("same-time lyric search is deterministic", LyricsParser.activeIndex(duet, 5000L) == 1)

    val partialYrc = LyricsParser.parse("[1000,800](1000,300,0)你(1300,500,0)好", LyricFormat.YRC)
    val completeLrc = LyricsParser.parse("[00:01.05]你好\n[00:03.00]第二句\n[00:05.00]最后一句")
    val repaired = LyricsParser.completeWithBase(partialYrc, completeLrc)
    verify("incomplete YRC extends to regular LRC end", repaired.size == 3 && repaired.last().text == "最后一句")
    verify("repaired YRC keeps per-word timings", repaired.first().words.size == 2)
    verify("LRC source offset does not duplicate one line", repaired.count { it.text == "你好" } == 1)
    verify("full translated line stays present", LyricsParser.translated(repaired,
        "[00:05.00]Final line").last().translation == "Final line")

    val header = LyricsParser.parse("""{"t":209346,"c":[{"tx":"特别"},{"tx":"鸣谢"}]}""", LyricFormat.YRC)
    verify("NetEase YRC JSON timed header is readable", header.singleOrNull()?.text == "特别鸣谢")
    verify("NetEase YRC JSON header has correct time", header.singleOrNull()?.startMs == 209346L)
    verify("raw provider JSON does not appear in text", header.none { it.text.contains('{') })

    val delayedQrc = LyricsParser.parse("[3000,1200]夜(3000,600)色(3600,600)", LyricFormat.QRC)
    val qrcBase = LyricsParser.parse("[00:03.00]夜色\n[00:12.00]结尾")
    val qrcResult = LyricsParser.completeWithBase(delayedQrc, qrcBase)
    verify("QRC word lyrics kept with LRC ending", qrcResult.size == 2 && qrcResult.last().text == "结尾")
    verify("QRC word timing kept after fallback", qrcResult.first().words.map { it.startMs } == listOf(3000L, 3600L))

    val kuwoX = LyricsParser.parse("[00:02.000]<0,200>一<200,400>二", LyricFormat.LRCX)
    val kuwoBase = LyricsParser.parse("[00:02.000]一二\n[00:07.000]酷我最后歌词")
    verify("Kuwo LRCX retains un-timed ending", LyricsParser.completeWithBase(kuwoX, kuwoBase).last().text == "酷我最后歌词")

    val withOffset = LyricsParser.parse("[offset:-150]\n[00:04.000]偏移歌词")
    verify("negative offset is applied", withOffset.single().startMs == 3850L)
    verify("separate identical lines are both visible at different times",
        LyricsParser.parse("[00:01]唱\n[00:20]唱").size == 2)

    val krcPartial = LyricsParser.parse("[1000,600]<0,200,0>春<200,400,0>天", LyricFormat.KRC)
    val krcFull = LyricsParser.parse("[00:01.000]春天\n[00:02.000]夏天")
    verify("Kugou KRC LRC completion", LyricsParser.completeWithBase(krcPartial, krcFull).size == 2)

    val largeQrc = (0 until 45).joinToString("") { i ->
        "[${1000 + i * 1000},900]第$i(${1000 + i * 1000},900)"
    }
    val qrcLines = LyricsParser.parse(largeQrc, LyricFormat.QRC)
    verify("45 QRC segments on one line survive", qrcLines.size == 45)
    verify("QRC later word active", LyricsParser.activeIndex(qrcLines, 45000L) == 44)

    val simultaneous = LyricsParser.parse("[00:01.00]中文\n[00:01.00]English")
    verify("different bilingual lines do not get time-deduplicated", simultaneous.size == 2)
    verify("before first lyric returns -1", LyricsParser.activeIndex(unbroken, -1L) == -1)
    println("$count Kotlin lyric parser tests passed")
}
