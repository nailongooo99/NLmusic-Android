package com.apple.android.music

fun main() {
    fun sample(position: Long, time: Long, playing: Boolean = true, speed: Float = 1f,
               revision: Long = 0L, duration: Long = 10_000L) = PlaybackUiAnchor(position, time, playing, speed, duration, revision)
    val clock = PlaybackUiClock(sample(1000, 100))
    check(clock.position(100) == 1000)
    check(clock.position(108) == 1008)
    check(clock.position(300) == 1200)
    clock.synchronize(sample(1160, 300)) // negative jitter, not a backward seek
    check(clock.position(300) == 1200)
    var prior = clock.position(300)
    for (time in 301L..500L) {
        val value = clock.position(time)
        check(value >= prior)
        prior = value
    }
    check(clock.position(500) == 1360)
    clock.synchronize(sample(500, 500, revision = 1)) // real backward seek
    check(clock.position(500) == 500)
    check(clock.position(550) == 550)
    clock.synchronize(sample(552, 552, playing = false, revision = 2))
    check(clock.position(1000) == 552)
    clock.synchronize(sample(552, 1000, speed = 1.5f, revision = 3))
    check(clock.position(1200) == 852)
    clock.synchronize(sample(5000, 1200, revision = 4))
    check(clock.position(1200) == 5000)
    clock.synchronize(sample(8000, 1400, revision = 4)) // large decoder drift
    check(clock.position(1400) == 8000)
    check(clock.position(99_000) == 10_000)
    val unknown = PlaybackUiClock(sample(200, 100, duration = 0))
    check(unknown.position(120) == 220)
    println("PASS PlaybackUiClock: interpolation, smooth correction (200 checks), seek, pause, speed, drift, duration")
}
