package com.apple.android.music

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import org.junit.Assert.*
import org.junit.Test

class Actions25ListSnapshotTest {
    @Test fun recentListCountAndKeysStayInTheSameGeneration() {
        val recent = mutableStateListOf<Int>().apply { addAll(0 until 101) }
        val old = recent.toList()
        val oldCount = old.size
        val oldKey: (Int) -> Int = { old[it] }
        // Reproduce an old lazy provider measuring a previous count after the live list shrank.
        Snapshot.withMutableSnapshot { recent.removeAt(100) }
        assertEquals(101, oldCount)
        assertEquals(100, recent.size)
        assertEquals(100, oldKey(100))
        assertNull(recent.toList().getOrNull(100))
    }

    @Test fun favoriteListAndPagerHandleShrinkingAndEmptyData() {
        val favorites = mutableStateListOf<Int>().apply { addAll(0..14) }
        val old = favorites.toList()
        Snapshot.withMutableSnapshot { favorites.removeAt(14) }
        assertEquals(14, old[14])
        assertNull(favorites.toList().getOrNull(14))
        val next = favorites.toList()
        Snapshot.withMutableSnapshot { favorites.clear() }
        assertEquals(14, next.size)
        assertEquals(13, next[13])
        assertNull(favorites.toList().getOrNull(0))
    }

    @Test fun recentReplacePublishesStableSnapshots() {
        val recent = mutableStateListOf<Int>().apply { addAll(0 until 100) }
        val old = recent.toList()
        Snapshot.withMutableSnapshot {
            recent.clear()
            recent.addAll(100 until 200)
        }
        assertEquals((0 until 100).toList(), old)
        assertEquals((100 until 200).toList(), recent.toList())
    }
}
