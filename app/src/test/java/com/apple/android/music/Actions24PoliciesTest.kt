package com.apple.android.music

import org.junit.Assert.*
import org.junit.Test

class Actions24PoliciesTest {
    @Test fun accountArchiveIsProviderScopedAndReversible() {
        val initial = mapOf(("qq" to "B") to "cookie-B", ("wy" to "A") to "cookie-WY")
        val switched = AccountArchivePolicy.plan(initial, "qq", "cookie-A", "A", "B", 20)
        assertEquals(mapOf(("qq" to "A") to "cookie-A", ("wy" to "A") to "cookie-WY"), switched)
        assertEquals(initial, AccountArchivePolicy.plan(switched, "qq", "cookie-B", "B", "A", 20))
        assertEquals(initial, AccountArchivePolicy.plan(initial, "qq", "old-A", "A", "A", 20))
    }

    @Test fun accountLimitAndInvalidIdentityDoNotMutateInput() {
        val initial = mapOf(("qq" to "B") to "B")
        assertTrue(runCatching { AccountArchivePolicy.plan(initial, "qq", "A", "A", "C", 2) }.isFailure)
        assertTrue(runCatching { AccountArchivePolicy.plan(initial, "qq", "A", "A", "0", 20) }.isFailure)
        assertEquals(mapOf(("qq" to "B") to "B"), initial)
        assertEquals(emptyMap<Pair<String, String>, String>(),
            AccountArchivePolicy.plan(emptyMap(), "qq", "legacy", null, "A", 20))
    }

    @Test fun migrateExperimentalStyleExactlyOnce() {
        assertEquals("ColorOS流体", UiStyleMigrationPolicy.resolve("iOS液态玻璃", false))
        assertEquals("ColorOS流体", UiStyleMigrationPolicy.resolve("ColorOS流体", false))
        assertEquals("iOS液态玻璃", UiStyleMigrationPolicy.resolve("iOS液态玻璃", true))
        assertEquals("iOS液态玻璃", UiStyleMigrationPolicy.resolve("iOS液态玻璃（试验性）", true))
        assertEquals("ColorOS流体", UiStyleMigrationPolicy.resolve("invalid", true))
    }

    @Test fun brushLookaheadProtectsCurrentBufferAndRejectsStalePlans() {
        assertFalse(BrushPreloadPolicy.allow(0, 19_999, 180_000, false))
        assertTrue(BrushPreloadPolicy.allow(0, 20_000, 180_000, false))
        assertTrue(BrushPreloadPolicy.allow(12_000, 20_000, 180_000, true))
        assertFalse(BrushPreloadPolicy.allow(12_000, 19_999, 180_000, true))
        assertTrue(BrushPreloadPolicy.allow(175_000, 180_000, 180_000, false))
        assertFalse(BrushPreloadPolicy.allow(180_000, 180_000, 180_000, false))
        assertFalse(BrushPreloadPolicy.allow(0, 0, -1, false))
        assertTrue(BrushPreloadPolicy.fresh(44_999, false, true))
        assertFalse(BrushPreloadPolicy.fresh(45_000, false, true))
        assertFalse(BrushPreloadPolicy.fresh(0, true, false))
        assertTrue(BrushPreloadPolicy.fresh(500_000, true, true))
    }
}
