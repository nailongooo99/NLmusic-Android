package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class SourceResolutionPolicyTest {
    @Test fun aliasesRespectAdvertisedQuality() {
        assertEquals("320k", SourceResolutionPolicy.offeredQuality(" 320K ", setOf("320k")))
        assertEquals("hires", SourceResolutionPolicy.offeredQuality("FLAC24BIT", setOf("hires")))
        assertNull(SourceResolutionPolicy.offeredQuality("128k", setOf("flac")))
        assertNull(SourceResolutionPolicy.offeredQuality("flac", emptySet()))
    }
    @Test fun rejectsHtmlAndAcceptsBom() {
        assertEquals("lx.send()", SourceResolutionPolicy.scriptBody("\uFEFFlx.send()"))
        assertTrue(runCatching { SourceResolutionPolicy.scriptBody("  <!DOCTYPE html>") }.isFailure)
        assertTrue(runCatching { SourceResolutionPolicy.scriptBody(" ") }.isFailure)
    }
    @Test fun outerTimeoutDoesNotPreemptOneColdSource() {
        assertTrue(SourceResolutionPolicy.GROUP_MS >= SourceResolutionPolicy.INDEX_MS +
            SourceResolutionPolicy.SCRIPT_MS + SourceResolutionPolicy.INIT_MS + SourceResolutionPolicy.URL_MS)
        assertTrue(SourceResolutionPolicy.LOOKUP_MS >= 2 * SourceResolutionPolicy.GROUP_MS)
        assertTrue(SourceResolutionPolicy.PLAYBACK_MS >= SourceResolutionPolicy.LOOKUP_MS)
    }
    @Test fun diagnosticsRedactUrlsAndCredentials() {
        val result = SourceResolutionPolicy.safeDiagnostic("token=private123 https://example.org/?secret=abc")
        assertFalse(result.contains("private123"))
        assertFalse(result.contains("example.org"))
    }
}
