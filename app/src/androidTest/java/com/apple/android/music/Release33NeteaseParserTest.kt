package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/** Synthetic fixtures exercise the Android org.json implementation without credentials or network. */
@RunWith(AndroidJUnit4::class)
class Release33NeteaseParserTest {
    @Test fun dailyStatusAndNestedProgress() {
        val daily = NeteaseFeatureParser.progress(NeteaseTaskKind.DAILY, JSONObject("""{"code":200,"pcSign":true}"""))
        assertEquals(true, daily.signedToday)
        val tasks = NeteaseFeatureParser.progress(NeteaseTaskKind.VIP, JSONObject("""{"code":200,"data":{"groups":[{"tasks":[{"taskId":1,"taskName":"阅读任务","currentCount":2,"targetCount":3},{"taskId":2,"taskName":"未知进度"}]}]}}"""))
        assertEquals("2 / 3", tasks.items[0].progress)
        assertEquals("平台未提供明确进度", tasks.items[1].progress)
    }
    @Test fun cloudMappingAndUnknownDuration() {
        val page = NeteaseFeatureParser.cloud(JSONObject("""{"code":200,"count":3,"hasMore":true,"data":[{"songId":7,"songName":"本地曲","artist":"甲","fileName":"x.flac","fileSize":100000},{"simpleSong":{"id":9,"name":"原始曲","dt":90000,"ar":[{"name":"乙"}],"al":{"name":"专辑"}}}]}"""), 0, 2)
        assertEquals(3, page.total)
        assertEquals(2, page.nextOffset)
        assertTrue(page.more)
        assertEquals(0L, page.entries[0].durationMs)
        assertEquals(90000L, page.entries[1].durationMs)
        assertEquals("乙", page.entries[1].artist)
    }
    @Test fun duplicateSignAndRejectedSign() {
        assertEquals("今日已签到", NeteaseFeatureParser.signResult(JSONObject("""{"code":-2}""")))
        assertEquals("签到成功", NeteaseFeatureParser.signResult(JSONObject("""{"code":200}""")))
        for (raw in listOf("""{"code":200,"data":false}""", """{"code":401}""", """{"code":200,"message":"签到失败"}""")) {
            try { NeteaseFeatureParser.signResult(JSONObject(raw)); fail("拒绝响应不能标记签到成功") }
            catch (_: IOException) { }
        }
    }
    @Test fun malformedCloudIsNotEmptySuccess() {
        try { NeteaseFeatureParser.cloud(JSONObject("""{"code":200,"data":[{"songName":"缺少编号"}]}"""), 0, 100); fail() }
        catch (_: IOException) { }
        val unknown = NeteaseFeatureParser.cloud(JSONObject("""{"code":200,"hasMore":true,"data":[{"songId":1}]}"""), 0, 1)
        assertNull(unknown.total)
    }
}
