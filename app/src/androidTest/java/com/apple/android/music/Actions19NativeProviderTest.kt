package com.apple.android.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class Actions19NativeProviderTest {
    @Test fun registryAndPlatformIds() {
        check(AuthorizedNativeProviders.all().map { it.platform }.toSet() == Platform.entries.toSet())
        val kg = MusicTrack("999", "曲目", "歌手", Platform.KUGOU,
            extra = JSONObject().put("hash", "b".repeat(32)).put("audio_id", "123")
                .put("album_audio_id", "456").toString())
        check(NativeProviderAdapter.ids(kg).kugouHash == "b".repeat(32))
        check(NativeProviderAdapter.ids(kg).kugouAudioId == "123")
        check(NativeProviderAdapter.ids(kg).albumAudioId == "456")
        val mg = MusicTrack("song-id", "曲目", "歌手", Platform.MIGU,
            extra = JSONObject().put("content_id", "content-id").put("copyright_id", "copyright-id").toString())
        check(NativeProviderAdapter.ids(mg).miguNativeId("2", "SQ") == "content-id|2|SQ")
        check(ArtistAlbumCatalog.supportsArtist(Platform.KUGOU, ArtistReference("歌手", "123")))
        check(ArtistAlbumCatalog.supportsArtist(Platform.KUWO, ArtistReference("歌手", "123")))
        check(!ArtistAlbumCatalog.completeArtistSongs(Platform.KUWO, ArtistReference("歌手", "123")))
        check(!ArtistAlbumCatalog.supportsArtist(Platform.MIGU, ArtistReference("歌手", "123")))
    }
}
