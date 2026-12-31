package com.stasisstate.slatetv.category

import android.content.pm.ApplicationInfo
import com.stasisstate.slatetv.apps.DockStorage
import com.stasisstate.slatetv.apps.categoryFromSystem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryResolverTest {
    private class MemoryStorage : DockStorage {
        val strings = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?) = strings[key] ?: default
        override fun putString(key: String, value: String) { strings[key] = value }
        override fun getBoolean(key: String, default: Boolean) = default
        override fun putBoolean(key: String, value: Boolean) = Unit
    }

    private val overrides = MemoryStorage()
    private val cache = MemoryStorage()
    private var now = 1_000L
    private var answer: CategoryFetch = CategoryFetch.Found(AppCategory.SPORTS)
    private val asked = mutableListOf<String>()

    private var enabled = true
    private var pending: CompletableDeferred<CategoryFetch>? = null

    private fun resolver() = CategoryResolver(
        overrides,
        cache,
        fetch = { asked += it; pending?.await() ?: answer },
        clock = { now },
        builtIn = mapOf("known" to AppCategory.MUSIC),
        enabled = { enabled },
    )

    @Test
    fun turnedOffNothingIsAskedButSavedAnswersStillApply() = runTest {
        val resolver = resolver()
        resolver.lookup("cached")
        enabled = false
        assertFalse(resolver.needsLookup("app"))
        assertFalse(resolver.lookup("app"))
        assertEquals(listOf("cached"), asked)
        assertEquals(AppCategory.SPORTS, resolver.categoryOf("cached", null))
        assertEquals(AppCategory.MUSIC, resolver.categoryOf("known", null))
        assertEquals(AppCategory.GAMES, resolver.categoryOf("app", AppCategory.GAMES))

        enabled = true
        assertTrue(resolver.lookup("app"))
        assertEquals(listOf("cached", "app"), asked)
    }

    @Test
    fun aCancelledLookupLeavesNothingBehind() = runTest {
        val resolver = resolver()
        pending = CompletableDeferred()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { resolver.lookup("app") }
        assertEquals(listOf("app"), asked)
        job.cancelAndJoin()
        assertNull(cache.strings["app"])
        assertTrue(resolver.needsLookup("app"))
    }

    @Test
    fun overrideBeatsBuiltInBeatsCacheBeatsSystemBeatsOther() = runTest {
        val resolver = resolver()
        assertEquals(AppCategory.OTHER, resolver.categoryOf("unknown", null))
        assertEquals(AppCategory.GAMES, resolver.categoryOf("unknown", AppCategory.GAMES))

        assertTrue(resolver.lookup("unknown"))
        assertEquals(AppCategory.SPORTS, resolver.categoryOf("unknown", AppCategory.GAMES))

        assertEquals(AppCategory.MUSIC, resolver.categoryOf("known", AppCategory.GAMES))
        resolver.setOverride("known", AppCategory.TOOLS)
        assertEquals(AppCategory.TOOLS, resolver.categoryOf("known", AppCategory.GAMES))
        resolver.setOverride("known", null)
        assertEquals(AppCategory.MUSIC, resolver.categoryOf("known", AppCategory.GAMES))
    }

    @Test
    fun builtInAndOverriddenAppsAreNeverSentToTheStore() = runTest {
        val resolver = resolver()
        resolver.setOverride("mine", AppCategory.NEWS)
        resolver.lookup("known")
        resolver.lookup("mine")
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun aFoundCategoryIsAskedForOnceAcrossRestarts() = runTest {
        resolver().lookup("app")
        now += 365L * 24 * 60 * 60 * 1000
        val restarted = resolver()
        restarted.lookup("app")
        assertEquals(listOf("app"), asked)
        assertEquals(AppCategory.SPORTS, restarted.categoryOf("app", null))
    }

    @Test
    fun missesAreRememberedForAWeek() = runTest {
        answer = CategoryFetch.Missing
        assertFalse(resolver().lookup("app"))
        now += CategoryResolver.MISSING_TTL_MS - 1
        assertFalse(resolver().needsLookup("app"))
        now += 1
        assertTrue(resolver().needsLookup("app"))
    }

    @Test
    fun serverErrorsWaitHoursAndOfflineRetriesWhenTheNetworkReturns() = runTest {
        val resolver = resolver()
        answer = CategoryFetch.ServerError
        resolver.lookup("app")
        assertFalse(resolver.needsLookup("app"))
        now += CategoryResolver.SERVER_ERROR_TTL_MS
        assertTrue(resolver.needsLookup("app"))

        answer = CategoryFetch.Unreachable
        resolver.lookup("other")
        assertFalse(resolver.needsLookup("other"))
        assertNull("offline is not written to disk", cache.strings["other"])
        resolver.onNetworkRestored()
        assertTrue(resolver.needsLookup("other"))
    }

    @Test
    fun readsTheCategoryFromAPlayPage() {
        val page = """<script type="application/ld+json">{"@type":"SoftwareApplication","applicationCategory":"VIDEO_PLAYERS"}</script>"""
        assertEquals(AppCategory.VIDEO, parsePlayCategory(page))
        assertEquals(AppCategory.GAMES, parsePlayCategory("\"applicationCategory\":\"GAME_ACTION\""))
        assertNull(parsePlayCategory("<html>Not Found</html>"))
        assertNull(parsePlayCategory("\"applicationCategory\":\"SOMETHING_NEW\""))
    }

    @Test
    fun systemCategoryIsTheLastResort() {
        assertEquals(AppCategory.GAMES, categoryFromSystem(ApplicationInfo.CATEGORY_UNDEFINED, isGame = true))
        assertEquals(AppCategory.MUSIC, categoryFromSystem(ApplicationInfo.CATEGORY_AUDIO, isGame = false))
        assertNull(categoryFromSystem(ApplicationInfo.CATEGORY_UNDEFINED, isGame = false))
    }
}
