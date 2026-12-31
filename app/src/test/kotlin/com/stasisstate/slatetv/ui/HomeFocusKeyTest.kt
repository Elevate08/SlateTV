package com.stasisstate.slatetv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFocusKeyTest {
    private val dock = listOf("com.a", "com.b", "com.c", "com.d")

    @Test
    fun everyKeyRoundTripsThroughItsSavedForm() {
        val keys = listOf(
            HomeFocusKey.Dock("com.netflix", 3),
            HomeFocusKey.Pill(HomeFocusKey.PILL_NEXT_PHOTO),
            HomeFocusKey.SettingsGear,
            HomeFocusKey.ShelfCard("live-tv", "card|with:odd/chars", 7),
            HomeFocusKey.ShelfAction("live-tv", HomeFocusKey.SHELF_ACTION_GUIDE),
            HomeFocusKey.HaTile("light.living_room", 1),
        )
        keys.forEach { assertEquals(it, HomeFocusKey.decode(it.encode())) }
    }

    @Test
    fun malformedSavedStateDecodesToNull() {
        assertNull(HomeFocusKey.decode(null))
        assertNull(HomeFocusKey.decode(emptyList()))
        assertNull(HomeFocusKey.decode(listOf("dock", "com.a")))
        assertNull(HomeFocusKey.decode(listOf("dock", "com.a", "-1")))
        assertNull(HomeFocusKey.decode(listOf("dock", "com.a", "x")))
        assertNull(HomeFocusKey.decode(listOf("unknown", "x")))
    }

    @Test
    fun sameItemIgnoresRememberedPosition() {
        assertTrue(HomeFocusKey.Dock("com.a", 0).sameItem(HomeFocusKey.Dock("com.a", 4)))
        assertTrue(HomeFocusKey.ShelfCard("s", "c", 0).sameItem(HomeFocusKey.ShelfCard("s", "c", 2)))
        assertTrue(HomeFocusKey.HaTile("light.x", 0).sameItem(HomeFocusKey.HaTile("light.x", 3)))
        assertFalse(HomeFocusKey.Dock("com.a", 0).sameItem(HomeFocusKey.Dock("com.b", 0)))
        assertFalse(HomeFocusKey.ShelfCard("s1", "c", 0).sameItem(HomeFocusKey.ShelfCard("s2", "c", 0)))
        assertFalse(HomeFocusKey.Pill(HomeFocusKey.PILL_NEXT_PHOTO).sameItem(HomeFocusKey.Dock("com.a", 0)))
        assertFalse(HomeFocusKey.Dock("com.a", 0).sameItem(null))
        assertTrue(HomeFocusKey.SettingsGear.sameItem(HomeFocusKey.SettingsGear))
        assertFalse(HomeFocusKey.SettingsGear.sameItem(HomeFocusKey.Pill(HomeFocusKey.PILL_NEXT_PHOTO)))
    }

    @Test
    fun rememberedDockAppIsFocusedAtItsCurrentPosition() {
        assertEquals(DockRowTarget.Item(2), resolveDockRowTarget(dock, HomeFocusKey.Dock("com.c", 2)))
        // Moved since (e.g. reordered or an earlier app was unpinned).
        assertEquals(DockRowTarget.Item(0), resolveDockRowTarget(dock, HomeFocusKey.Dock("com.a", 3)))
    }

    @Test
    fun missingDockAppFallsBackToNearestPosition() {
        val afterUnpin = listOf("com.a", "com.b", "com.d")
        assertEquals(DockRowTarget.Item(2), resolveDockRowTarget(afterUnpin, HomeFocusKey.Dock("com.c", 2)))
        assertEquals(DockRowTarget.Item(2), resolveDockRowTarget(afterUnpin, HomeFocusKey.Dock("com.z", 9)))
    }

    @Test
    fun rememberedPillStaysOnThatPill() {
        assertEquals(
            DockRowTarget.Pill(HomeFocusKey.PILL_NEXT_PHOTO),
            resolveDockRowTarget(dock, HomeFocusKey.Pill(HomeFocusKey.PILL_NEXT_PHOTO)),
        )
    }

    @Test
    fun nothingRememberedGoesToFirstDockItemNotThePill() {
        assertEquals(DockRowTarget.Item(0), resolveDockRowTarget(dock, null))
        assertEquals(DockRowTarget.Item(0), resolveDockRowTarget(dock, HomeFocusKey.HaTile("light.x", 0)))
        assertEquals(DockRowTarget.Item(0), resolveDockRowTarget(dock, HomeFocusKey.SettingsGear))
    }

    @Test
    fun nextPhotoPillIsOnlyTheLastResortForAnEmptyDock() {
        val pill = DockRowTarget.Pill(HomeFocusKey.PILL_NEXT_PHOTO)
        assertEquals(pill, resolveDockRowTarget(emptyList(), null))
        assertEquals(pill, resolveDockRowTarget(emptyList(), HomeFocusKey.Dock("com.a", 1)))
    }

    @Test
    fun savedAllAppsPillFromAnOlderVersionResolvesLikeNothingRemembered() {
        val saved = HomeFocusKey.decode(listOf("pill", "allApps"))
        assertEquals(DockRowTarget.Item(0), resolveDockRowTarget(dock, saved))
        assertEquals(DockRowTarget.Pill(HomeFocusKey.PILL_NEXT_PHOTO), resolveDockRowTarget(emptyList(), saved))
    }

    @Test
    fun listIndexPrefersIdThenNearestPosition() {
        val ids = listOf("x", "y", "z")
        assertEquals(1, resolveListIndex(ids, "y", 0))
        assertEquals(2, resolveListIndex(ids, "gone", 5))
        assertEquals(1, resolveListIndex(ids, "gone", 1))
        assertNull(resolveListIndex(emptyList(), "y", 0))
    }
}
