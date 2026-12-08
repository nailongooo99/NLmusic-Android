package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class MediaResponsePolicyTest {
    @Test fun rejectLoginAndErrorDocuments() {
        assertTrue(MediaResponsePolicy.isErrorType("text/html; charset=utf-8"))
        assertTrue(MediaResponsePolicy.isErrorType("application/problem+json"))
        assertTrue(MediaResponsePolicy.isErrorPrefix(" \uFEFF<html>login"))
        assertTrue(MediaResponsePolicy.isErrorPrefix("{\"code\":403}"))
    }

    @Test fun preserveAudioAndHls() {
        for (mime in listOf("audio/mpeg", "audio/flac", "audio/mp4", "audio/ogg",
            "application/octet-stream", "application/vnd.apple.mpegurl", "text/plain")) {
            assertFalse(MediaResponsePolicy.isErrorType(mime))
        }
        assertFalse(MediaResponsePolicy.isErrorPrefix("#EXTM3U\n#EXT-X-VERSION:3"))
        assertFalse(MediaResponsePolicy.isErrorPrefix("ID3"))
        assertFalse(MediaResponsePolicy.shouldInspectPrefix("application/octet-stream", "bytes=1024-"))
    }

    @Test fun providerRefererDoesNotLeakToOtherDomains() {
        assertNotNull(MediaResponsePolicy.referer(Platform.QQ, "isure.stream.qqmusic.qq.com"))
        assertNull(MediaResponsePolicy.referer(Platform.QQ, "qq.com.example.org"))
        assertNull(MediaResponsePolicy.referer(Platform.NETEASE, "qq.com"))
    }
}
