package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Build67MvMetadataTest {
    private val a = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    private val b = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

    @Test fun nestedQualityMapsAndArrays() {
        val payload = JSONObject("""{"data":[{"video_id":"12","sv":{"720p":{"filehash":"$a"},"1080p":[{"hash":"$b"}]}}]}""")
        val qualities = KugouMvMetadata.qualities(payload, "12")
        assertEquals(setOf(a,b), qualities.map { it.second }.toSet())
        assertTrue(KugouMvMetadata.qualities(payload, "13").isEmpty())
    }

    @Test fun nestedVideoListAndPlaybackArrays() {
        val payload = JSONObject("""{"data":[{"album_audio_id":23,"videos":[{"videoId":"12","mvHash":"$a"}]}]}""")
        assertEquals(1, KugouMvMetadata.rows(payload).size)
        val entry = JSONObject("""{"downurl":["https://fsmvpc.kugou.com/video.mp4"],"backupdownurl":"https://example.org/video.mp4"}""")
        assertEquals("https://fsmvpc.kugou.com/video.mp4", KugouMvMetadata.playbackUrls(entry).first())
        assertEquals(1, KugouMvMetadata.playbackUrls(entry).count(::isOfficialMvUrl))
    }
}
