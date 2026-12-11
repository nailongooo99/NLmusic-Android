package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class RuntimeDiagnosticsTest {
    @Test fun capAndOrder() {
        val buffer = RuntimeLogBuffer()
        repeat(1500) { buffer.append(it.toString()) }
        assertEquals(1000, buffer.snapshot().size)
        assertEquals("500", buffer.snapshot().first())
        assertEquals("1499", buffer.snapshot().last())
    }

    @Test fun restoreMergesWithoutLosingEarlyStartupEvents() {
        val buffer = RuntimeLogBuffer(3)
        buffer.append("004")
        buffer.restore(listOf("001", "002", "003", "004"))
        assertEquals(listOf("002", "003", "004"), buffer.snapshot())
    }

    @Test fun concurrentWritersAreBounded() {
        val buffer = RuntimeLogBuffer()
        val executor = Executors.newFixedThreadPool(4)
        try {
            val tasks = (0 until 4).map { worker ->
                executor.submit { repeat(600) { buffer.append("$worker:$it") } }
            }
            tasks.forEach { it.get(5, TimeUnit.SECONDS) }
            assertEquals(1000, buffer.snapshot().size)
            assertEquals(1000, buffer.snapshot().distinct().size)
        } finally { executor.shutdownNow() }
    }

    @Test fun redactionAndLxFormEncoding() {
        val cleaned = RuntimeLogText.clean("HTTP 403 https://example.com/a?token=abc\n\"cookie\":\"private-value\"; password=test-secret")
        assertTrue(cleaned.contains("HTTP 403"))
        assertFalse(cleaned.contains("example.com"))
        assertFalse(cleaned.contains("private-value"))
        assertFalse(cleaned.contains("test-secret"))
        assertFalse(cleaned.contains('\n'))
        assertEquals("a%20b%2B!~%E4%B8%AD", LxProtocol.encodeFormComponent("a b+!~中"))
    }
}
