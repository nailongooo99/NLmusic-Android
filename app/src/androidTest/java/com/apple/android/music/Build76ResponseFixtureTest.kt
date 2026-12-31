package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic fixture only: no account, live network or protected audio. */
@RunWith(AndroidJUnit4::class)
class Build76ResponseFixtureTest {
    @Test fun parsesCurrentAndLegacySceneEnvelopesById() {
        val root = JSONObject("""{"feed_mode_block":[{"title":"音乐风格与生活场景","feed_mode":[
          {"entity":{"feed_mode":{"text":"驾车","scene_mode":{"scene_mode_id":101}}}},
          {"entity":{"feed_mode":{"text":"通勤必听","scene_mode":{"scene_mode_id":"102"}}}},
          {"entity":{"feed_scene_mode":{"scene_mode_id":101,"sub_queue_type":"drive"}},"text":"重复"},
          {"entity":{"feed_mode":{"text":"无效","scene_mode":{"scene_mode_id":"bad"}}}}
        ]}]}""")
        val modes = QishuiProvider.parseListeningScenes(root)
        assertEquals(listOf("驾车", "通勤必听"), modes.map { it.title })
        assertEquals(listOf(101L, 102L), modes.map { QishuiScenePolicy.id(it.key) })
        assertEquals("音乐风格与生活场景", modes.first().group)
    }

    @Test fun parsesNestedFeedTrackWithoutInventingData() {
        val root = JSONObject("""{"type":"track","entity":{"media":{"track_entity":{
          "base_info":{"id":"123456","name":"Fixture","duration_ms":180000},
          "related_info":{"artist_links":[{"id":"123","name":"Test artist"}],"album_link":{"id":"456","name":"Album"}}
        }}}}""")
        val song = requireNotNull(QishuiProvider.track(root))
        assertEquals("123456", song.id)
        assertEquals("Fixture", song.title)
        assertEquals("Test artist", song.artist)
        assertEquals(180000L, song.duration)
        assertEquals(Platform.QISHUI, song.platform)
    }

    @Test fun nestedQishuiLyricsKeepLineAndTranslation() {
        val root = JSONObject("""{"seo_track":{"base_info":{"id":"123456"},"display_info":{"lyric_info":{
          "lyric_entity":{"type":"krc","content":"[1000,500]<0,200,0>A<200,300,0>B"},
          "lang_translations":{"zh-CN":{"type":"lrc","content":"[00:01.000]译"}}
        }}}}""")
        val result = QishuiProvider.parseLyricsResponse(root, "123456").single()
        assertEquals("AB", result.text)
        assertTrue(result.hasTimedWords)
        assertEquals("译", result.translation)
        assertTrue(QishuiProvider.parseLyricsResponse(root, "999").isEmpty())
    }

    @Test fun currentMusicLineFallbackAndNoSynthesizedWords() {
        val base = JSONObject("""{"lrc":{"lyric":"[00:01.000]Fixture"}}""")
        assertEquals("Fixture", CurrentMusicServices.parseLyrics(base).single().text)
        val normalized = JSONObject("""{"lines":[{"t":1000,"txt":"AB","wSynth":true,"words":[
          {"text":"A","start":1000,"end":1200},{"text":"B","start":1200,"end":1500}]}]}""")
        val line = CurrentMusicServices.parseLyrics(normalized).single()
        assertEquals("AB", line.text)
        assertFalse(line.hasTimedWords)
    }
}
