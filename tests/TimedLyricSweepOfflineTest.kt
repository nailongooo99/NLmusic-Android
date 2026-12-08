package com.apple.android.music

import kotlin.math.abs

fun main() {
    val words = listOf(LyricWord("你", 1000, 500), LyricWord("好", 1500, 500))
    val sweep = TimedLyricSweep(words, floatArrayOf(20f, 30f), 10f)
    fun near(a: Float, b: Float) = check(abs(a - b) < 0.0001f) { "$a != $b" }
    near(sweep.lineEdge(999), -20f)
    near(sweep.lineEdge(1000), -20f)
    near(sweep.lineEdge(1250), -2.5f)
    near(sweep.lineEdge(1500), 15f)
    near(sweep.edgeForWord(1500, sweep.lineEdge(1500), 1), -5f)
    near(sweep.lineEdge(2000), 50f)
    near(sweep.lineEdge(5000), 50f)
    near(sweep.lineEdge(1100), -13f) // backwards seek
    var previous = sweep.lineEdge(900)
    for (now in 901L..2100L) {
        val current = sweep.lineEdge(now)
        check(current >= previous && current - previous < 1f)
        previous = current
    }
    val gap = TimedLyricSweep(listOf(LyricWord("A", 0, 100), LyricWord("B", 300, 100)), floatArrayOf(20f, 20f), 10f)
    near(gap.lineEdge(100), gap.lineEdge(299))
    val overlap = TimedLyricSweep(listOf(LyricWord("A", 0, 100), LyricWord("B", 50, 100)), floatArrayOf(20f, 20f), 10f)
    near(overlap.edgeForWord(75, overlap.lineEdge(75), 0), 10f)
    near(overlap.edgeForWord(75, overlap.lineEdge(75), 1), -10f)
    val instant = TimedLyricSweep(listOf(LyricWord("A", 100, 0)), floatArrayOf(20f), 10f)
    near(instant.lineEdge(99), -20f)
    near(instant.lineEdge(100), 20f)
    val sustained = LyricWord("长", 1000, 1400)
    val motion = TimedWordMotion
    near(motion.envelope(999, sustained), 0f)
    near(motion.envelope(1000, sustained), 0f)
    near(motion.envelope(2000, sustained), 1f)
    val release = motion.envelope(2500, sustained)
    check(release in 0.01f..0.99f)
    near(motion.envelope(2700, sustained), 0f)
    near(motion.envelope(2500, sustained), release) // deterministic after seek
    check(motion.emphasis(sustained) > 0f)
    near(motion.emphasis(words.first()), 0f)
    near(motion.envelope(100, LyricWord("A", 100, 0)), 0f)
    println("PASS timed lyric sweep: timing, gaps, overlap, zero duration, lift, release and backward seek")
}
