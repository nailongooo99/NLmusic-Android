package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class TargetedUpdateTest {
    @Test fun wallTilesDoNotOverlapAndStayInsideTheCanvas() {
        for (layout in ListeningWallLayout.entries) for (count in 0..15) {
            val tiles = WallTiles.build(count, layout)
            assertEquals(count, tiles.size)
            tiles.forEachIndexed { i, a ->
                assertTrue(a.x >= 0 && a.y >= 0 && a.side > 0)
                assertTrue(a.x + a.side <= WallTiles.WIDTH + .001f)
                assertTrue(a.y + a.side <= WallTiles.height(tiles) + .001f)
                tiles.drop(i + 1).forEach { b ->
                    assertTrue(a.x + a.side <= b.x + .001f ||
                        b.x + b.side <= a.x + .001f ||
                        a.y + a.side <= b.y + .001f ||
                        b.y + b.side <= a.y + .001f)
                }
            }
        }
    }

    @Test fun recommendationModeRejectsUnrecognizedValues() {
        assertEquals("default", normalizeQishuiFeedMode("invalid"))
        assertEquals("familiar", QishuiFeedSession("familiar", 123L).mode)
        assertEquals("fresh", normalizeQishuiFeedMode("fresh"))
        assertEquals(0, QishuiFeedSession("default").requests)
    }

    @Test fun mergedHistoryKeepsActualLocalTimeAndDeduplicatesCloudEvents() {
        val local = ListeningRecord("2026-12-01", 12, "wy:1", "Song", "Artist",
            "wy", 42_000L, 1)
        val netease = MusicTrack("1", "Song", "Artist", Platform.NETEASE)
        val soda = MusicTrack("2", "Ｓｏｎｇ", "Artist", Platform.QISHUI)
        val live = MusicTrack("3", "Song (Live)", "Artist", Platform.QISHUI)
        val history = listOf(NeteaseRecentPlay(netease, 10L), NeteaseRecentPlay(netease, 10L),
            NeteaseRecentPlay(soda, 20L), NeteaseRecentPlay(live, 30L))
        val ranks = listOf(ProviderListeningRank(netease, 6), ProviderListeningRank(netease, 4))
        val merged = UnifiedListening.merge(listOf(local), NeteaseAccountLibrary(history = history, ranks = ranks))
        assertEquals(2, merged.size)
        val song = merged.first { it.localPlays == 1L }
        assertEquals(42_000L, song.localMillis)
        assertEquals(2, song.cloudRecords)
        assertEquals(6, song.providerCounts[Platform.NETEASE])
        assertEquals(setOf(Platform.NETEASE, Platform.QISHUI), song.platforms)
    }
}
