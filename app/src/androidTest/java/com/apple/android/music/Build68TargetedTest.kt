package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Build68TargetedTest {
    private val a = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    private val b = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
    private val c = "cccccccccccccccccccccccccccccccc"

    @Test fun flatMd3Qualities() {
        val data = JSONObject("""{"data":[{"video_id":"12","ld_hash":"$a","hd_hash":"$b","fhd_hash":"$c"}]}""")
        assertEquals(listOf("流畅" to a, "高清" to b, "蓝光" to c), KugouMvMetadata.qualities(data, "12"))
        assertTrue(KugouMvMetadata.qualities(data, "13").isEmpty())
    }

    @Test fun nestedCodecFallback() {
        val data = JSONObject("""{"video_id":"12","h264":{"hd_hash":"$a"},"h265":{"fhd_hash":"$b"}}""")
        assertEquals(setOf(a,b), KugouMvMetadata.qualities(data, "12").map { it.second }.toSet())
    }

    @Test fun sheetDifficultyMatchesReference() {
        assertEquals("中级", sheetDifficulty(1, 0))
        assertEquals("进阶", sheetDifficulty(1, 1))
        assertEquals("基础", sheetDifficulty(1, 2))
        assertEquals("基础", sheetDifficulty(2, 0))
        assertEquals("进阶", sheetDifficulty(3, 1))
        assertEquals("基础", sheetDifficulty(4, 1))
    }

    @Test fun lanPositionAndAuthentication() {
        assertEquals(1100, lanExpectedPosition(1000, true, 200, 5000))
        assertEquals(1000, lanExpectedPosition(1000, false, 200, 5000))
        assertEquals(5000, lanExpectedPosition(4950, true, 200, 5000))
        assertEquals(0, lanExpectedPosition(-1, false, 0, 0))
        assertEquals(Int.MAX_VALUE, lanExpectedPosition(Long.MAX_VALUE, true, Long.MAX_VALUE, 0))
        assertNotEquals(lanSignature("abc", "join:1"), lanSignature("abc", "join:2"))
    }

    @Test fun errorRows() {
        assertTrue(isAccountSyncFailure("酷狗：部分数据同步失败"))
        assertFalse(isAccountSyncFailure("网易云：账号数据已同步"))
    }
}
