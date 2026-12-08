package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class UpgradePolicyTest {
    @Test fun failedPageDoesNotLoseCursorOrRows() {
        val initial = ResultPage(listOf("a", "b"), page = 2, hasMore = true, total = 8)
        val failure = ResultPage<String>(emptyList(), note = "网络错误", isLive = false, page = 3, failed = true)
        val after = initial.appendPage(failure) { it }
        assertEquals(initial.items, after.items)
        assertEquals(2, after.page)
        assertTrue(after.hasMore)
        assertTrue(after.failed)
        val retry = after.appendPage(ResultPage(listOf("b", "c"), page = 3, hasMore = true)) { it }
        assertEquals(listOf("a", "b", "c"), retry.items)
        assertEquals(3, retry.page)
        assertFalse(retry.failed)
    }

    @Test fun duplicatePageTerminatesPagination() {
        val initial = ResultPage(listOf("a"), hasMore = true)
        val repeat = initial.appendPage(ResultPage(listOf("a"), page = 2, hasMore = true)) { it }
        assertFalse(repeat.hasMore)
        assertEquals(listOf("a"), repeat.items)
    }

    @Test fun playlistPaginationKeepsCursorOnTruncatedOrRepeatedPage() {
        val initial = ResultPage((1..100).toList(), page = 1, hasMore = true, total = 240)
        val repeated = initial.appendPage(ResultPage((1..100).toList(), page = 2, hasMore = true),
            requireComplete = true) { it.toString() }
        assertTrue(repeated.hasMore)
        assertTrue(repeated.failed)
        assertEquals(1, repeated.page)
        val second = repeated.appendPage(ResultPage((101..200).toList(), page = 2, hasMore = true),
            requireComplete = true) { it.toString() }
        val last = second.appendPage(ResultPage((201..240).toList(), page = 3),
            requireComplete = true) { it.toString() }
        assertEquals((1..240).toList(), last.items)
        assertEquals(240, last.total)
        assertFalse(last.hasMore)
    }

    @Test fun typedSpecialPlaylistLinks() {
        assertEquals("8165011414", PlaylistLinks.parse("https://i2.y.qq.com/n3/other/pages/details/playlist.html?id=8165011414", Platform.QQ)?.id)
        assertEquals("kg-code-123456", PlaylistLinks.parse("123456", Platform.KUGOU)?.id)
        assertEquals("kg-chain-AbC", PlaylistLinks.parse("https://www.kugou.com/share/AbC.html", Platform.KUGOU)?.id)
        assertEquals("kg-global-abc123", PlaylistLinks.parse("https://www.kugou.com/share/?global_collection_id=abc123", Platform.KUGOU)?.id)
        assertEquals("kw-bd-4-12345", PlaylistLinks.parse("https://h5app.kuwo.cn/m/bodian/playlist.html?playlistId=12345&source=4", Platform.KUWO)?.id)
        assertNull(PlaylistLinks.parse("https://fake-y.qq.com/playlist/123", Platform.QQ))
    }

    @Test fun streamFailureBudgetAndResumePosition() {
        val session = PlaybackRecoverySession("tx:1", maxStreamFailures = 2)
        assertTrue(session.rejectFailedStream("https://example.com/1", 1000))
        assertFalse(session.rejectFailedStream("https://example.com/1", 2000))
        assertTrue(session.rejectFailedStream("https://example.com/2", 2500))
        assertFalse(session.rejectFailedStream("https://example.com/3", 500))
        assertEquals(2500, session.resumePositionMs)
        assertTrue(session.beginCrossPlatformFallback())
        assertFalse(session.beginCrossPlatformFallback())
    }
}
