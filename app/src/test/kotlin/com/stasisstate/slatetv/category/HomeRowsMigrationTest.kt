package com.stasisstate.slatetv.category

import com.stasisstate.slatetv.apps.DockPreferences
import com.stasisstate.slatetv.apps.DockStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRowsMigrationTest {
    private class MemoryStorage : DockStorage {
        val strings = mutableMapOf<String, String>()
        val booleans = mutableMapOf<String, Boolean>()
        override fun getString(key: String, default: String?) = strings[key] ?: default
        override fun putString(key: String, value: String) { strings[key] = value }
        override fun getBoolean(key: String, default: Boolean) = booleans[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
    }

    /** What a single-dock build left on disk. */
    private fun oldDock() = MemoryStorage().apply {
        strings["pinned_packages"] = "kodi,netflix,spotify,plex,mystery,vlc"
        booleans["dock_initialized"] = true
    }

    private val categories = mapOf(
        "kodi" to AppCategory.VIDEO,
        "vlc" to AppCategory.VIDEO,
        "netflix" to AppCategory.ENTERTAINMENT,
        "plex" to AppCategory.ENTERTAINMENT,
        "spotify" to AppCategory.MUSIC,
    )

    private fun rows(prefs: DockPreferences) =
        groupIntoRows(prefs.getPinnedPackages()) { categories[it] ?: AppCategory.OTHER }

    @Test
    fun anExistingDockSplitsIntoRowsKeepingItsOrderWithOtherLast() {
        val storage = oldDock()
        val prefs = DockPreferences(storage)
        prefs.seedDefaultsIfNeeded(listOf("netflix", "kodi"))

        assertEquals(
            listOf(
                HomeRow(AppCategory.ENTERTAINMENT, listOf("netflix", "plex")),
                HomeRow(AppCategory.VIDEO, listOf("kodi", "vlc")),
                HomeRow(AppCategory.MUSIC, listOf("spotify")),
                HomeRow(AppCategory.OTHER, listOf("mystery")),
            ),
            rows(prefs),
        )
        assertEquals("kodi,netflix,spotify,plex,mystery,vlc", storage.strings["pinned_packages"])
    }

    @Test
    fun aNewlyPinnedAppJoinsTheEndOfItsCategoryRow() {
        val prefs = DockPreferences(oldDock())
        prefs.unpin("netflix")
        prefs.pin("netflix")
        assertEquals(listOf("plex", "netflix"), rows(prefs).first().apps)
    }

    @Test
    fun reorderingTradesPlacesWithinTheRowOnly() {
        val prefs = DockPreferences(oldDock())
        val video = listOf("kodi", "vlc")

        assertTrue(prefs.movePinnedWithin("vlc", -1, video))
        assertEquals(listOf("vlc", "netflix", "spotify", "plex", "mystery", "kodi"), prefs.getPinnedPackages())

        assertFalse(prefs.movePinnedWithin("vlc", -1, listOf("vlc", "kodi")))
        assertFalse(prefs.movePinnedWithin("kodi", 1, listOf("vlc", "kodi")))
        assertFalse(prefs.movePinnedWithin("spotify", 1, listOf("spotify")))
    }
}
