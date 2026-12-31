package com.stasisstate.slatetv.ui

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stasisstate.slatetv.R
import com.stasisstate.slatetv.SkipWelcomeRule
import com.stasisstate.slatetv.SlateApplication
import com.stasisstate.slatetv.calendar.CalendarEvent
import com.stasisstate.slatetv.category.AppCategory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** D-pad behavior of the category rows, on whatever launchable apps the device has. */
@RunWith(AndroidJUnit4::class)
class CategoryRowsInstrumentedTest {
    @get:Rule val skipWelcome = SkipWelcomeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as SlateApplication
    private var savedPins = emptyList<String>()
    private var savedOverrides = emptyMap<String, AppCategory?>()
    private var savedHidden = emptySet<String>()
    private lateinit var packages: List<String>
    private lateinit var labels: List<String>

    @Before
    fun fourRows() {
        val installed = kotlinx.coroutines.runBlocking { app.appRepository.loadInstalledApps(false) }
        assumeTrue("needs five launchable apps", installed.size >= 5)
        val five = installed.take(5)
        packages = five.map { it.packageName }
        labels = five.map { it.label }
        savedPins = app.dockPreferences.getPinnedPackages()
        savedHidden = app.dockPreferences.getHiddenPackages()
        savedOverrides = packages.associateWith { app.categoryResolver.overrideFor(it) }
        app.dockPreferences.setPinnedPackages(packages)
        listOf(
            AppCategory.ENTERTAINMENT,
            AppCategory.ENTERTAINMENT,
            AppCategory.MUSIC,
            AppCategory.GAMES,
            AppCategory.TOOLS,
        ).forEachIndexed { i, category -> app.categoryResolver.setOverride(packages[i], category) }
    }

    @After
    fun restore() {
        if (!::packages.isInitialized) return
        app.dockPreferences.setPinnedPackages(savedPins)
        app.dockPreferences.setHiddenPackages(savedHidden)
        savedOverrides.forEach { (pkg, category) -> app.categoryResolver.setOverride(pkg, category) }
        // Flush before the instrumentation process is killed, or the restore is lost.
        app.getSharedPreferences("slate_dock_prefs", 0).edit().commit()
    }

    @Test
    fun dpadWalksRowsAndReordersWithinOne() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            settle(1_500)
            fun focused(): String {
                var label = ""
                scenario.onActivity { label = it.findViewById<TextView>(R.id.focusedLabelText).text.toString() }
                return label
            }
            fun press(vararg keys: Int) = keys.forEach {
                instrumentation.sendKeyDownUpSync(it)
                settle(350)
            }

            scenario.onActivity {
                val rows = it.findViewById<ViewGroup>(R.id.homeRows)
                fun title(i: Int) = rows.getChildAt(i).findViewById<TextView>(R.id.homeRowTitle).text.toString()
                assertTrue("the bottom row says what Down opens", title(rows.childCount - 1).endsWith("▼ All Apps"))
                assertTrue(!title(0).contains("All Apps"))
            }
            assertEquals(labels[0], focused())
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals(labels[1], focused())
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals(labels[2], focused())
            press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals(labels[4], focused())
            pressHeld(KeyEvent.KEYCODE_DPAD_DOWN)
            assertAllApps(scenario, open = false)

            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertAllApps(scenario, open = true)
            press(KeyEvent.KEYCODE_BACK)
            assertAllApps(scenario, open = false)
            assertHomeTileFocused(scenario)
            assertEquals(labels[4], focused())

            press(KeyEvent.KEYCODE_DPAD_DOWN)
            pressHeld(KeyEvent.KEYCODE_DPAD_UP)
            assertAllApps(scenario, open = true)
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertAllApps(scenario, open = false)
            assertHomeTileFocused(scenario)
            assertEquals(labels[4], focused())

            // Down while moving the bottom row's tile does not leave home.
            press(KeyEvent.KEYCODE_MENU)
            press(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN)
            assertAllApps(scenario, open = false)
            press(KeyEvent.KEYCODE_DPAD_CENTER)

            scenario.recreate()
            settle(1_500)
            assertEquals("focus restored into a scrolled row", labels[4], focused())

            press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP)
            assertEquals("a new activity starts other rows at their first tile", labels[0], focused())
            press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP)
            assertEquals("each row remembers its tile", labels[1], focused())

            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals("Next Photo", focused())
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals(labels[1], focused())

            // Menu -> Move / Reorder, then left, down (ignored), OK.
            press(KeyEvent.KEYCODE_MENU)
            press(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(
                listOf(packages[1], packages[0]) + packages.drop(2),
                app.dockPreferences.getPinnedPackages(),
            )
            assertEquals(labels[1], focused())

            // Menu -> Category -> News: the tile moves to its new row and keeps focus.
            press(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
            val steps = AppCategory.NEWS.ordinal - AppCategory.ENTERTAINMENT.ordinal
            repeat(steps) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            settle(800)
            assertEquals(AppCategory.NEWS, app.categoryResolver.overrideFor(packages[1]))
            assertEquals(labels[1], focused())
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertEquals("News sits below Music", labels[2], focused())

            press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP)
            assertEquals("Settings", focused())
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals(labels[0], focused())
        }
    }

    @Test
    fun rowsGiveWayToTheCalendarAndShelf() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            settle(1_500)
            var before = 0
            scenario.onActivity { before = it.findViewById<RowViewport>(R.id.homeRowsViewport).visibleRows }
            val soon = System.currentTimeMillis() + 3_600_000
            scenario.onActivity { activity ->
                HomeCalendarPanel(activity.findViewById(R.id.homeCalendarPanel)).render(
                    List(3) { CalendarEvent("Event ${it + 1}", soon, soon + 3_600_000, false) },
                )
            }
            settle(800)
            fun assertClearOfTopColumn() = scenario.onActivity { activity ->
                val top = IntArray(2).also { activity.findViewById<View>(R.id.homeTopColumn).getLocationOnScreen(it) }
                val dock = IntArray(2).also { activity.findViewById<View>(R.id.dockContainer).getLocationOnScreen(it) }
                val topHeight = activity.findViewById<View>(R.id.homeTopColumn).height
                assertTrue("dock must start below the calendar", dock[1] >= top[1] + topHeight)
            }
            assertClearOfTopColumn()

            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.homeShelfContainer).apply {
                    minimumHeight = (130 * resources.displayMetrics.density).toInt()
                    visibility = View.VISIBLE
                }
            }
            settle(800)
            scenario.onActivity {
                val now = it.findViewById<RowViewport>(R.id.homeRowsViewport).visibleRows
                assertTrue("fewer rows with less room ($before -> $now)", now in 1 until before)
            }
            assertClearOfTopColumn()
        }
    }

    @Test
    fun homeDrawsItsRowsOfflineWithNothingCached() {
        fun shell(command: String) = instrumentation.uiAutomation.executeShellCommand(command).close()
        packages.forEach { app.categoryResolver.setOverride(it, null) }
        // A dead proxy, not airplane mode: emulators keep their wired link up.
        shell("settings put global http_proxy 127.0.0.1:1")
        try {
            // The process learns of the proxy by broadcast; wait for it rather than for a fixed time.
            val deadline = System.currentTimeMillis() + 15_000
            while (System.getProperty("http.proxyHost") != "127.0.0.1" && System.currentTimeMillis() < deadline) {
                Thread.sleep(100)
            }
            assertEquals("127.0.0.1", System.getProperty("http.proxyHost"))
            // A connection kept from an earlier lookup would skip the proxy.
            app.sharedHttpClient.connectionPool.evictAll()
            app.getSharedPreferences("slate_category_cache", 0).edit().clear().commit()
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                settle(2_000)
                scenario.onActivity {
                    assertTrue(it.findViewById<ViewGroup>(R.id.homeRows).childCount > 0)
                }
                assertTrue(
                    "failures to reach the store are not saved",
                    app.getSharedPreferences("slate_category_cache", 0).all.isEmpty(),
                )
            }
        } finally {
            shell("settings put global http_proxy :0")
        }
    }

    @Test
    fun downOpensAllAppsWhenHomeHasNoRows() {
        val everything = kotlinx.coroutines.runBlocking { app.appRepository.loadInstalledApps(true) }
        app.dockPreferences.setPinnedPackages(emptyList())
        app.dockPreferences.setHiddenPackages(everything.map { it.packageName }.toSet())
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            settle(1_500)
            scenario.onActivity {
                assertEquals(0, it.findViewById<ViewGroup>(R.id.homeRows).childCount)
                assertEquals(R.id.btnNextPhoto, it.currentFocus?.id)
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            settle(500)
            assertAllApps(scenario, open = true)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            settle(500)
            assertAllApps(scenario, open = false)
            scenario.onActivity { assertEquals(R.id.btnNextPhoto, it.currentFocus?.id) }
        }
    }

    /** One auto-repeat of a key that is being held down. */
    private fun pressHeld(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 1))
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        settle(350)
    }

    private fun assertAllApps(scenario: ActivityScenario<HomeActivity>, open: Boolean) = scenario.onActivity {
        val expected = if (open) View.VISIBLE else View.GONE
        assertEquals(expected, it.findViewById<View>(R.id.allAppsOverlay).visibility)
    }

    private fun assertHomeTileFocused(scenario: ActivityScenario<HomeActivity>) = scenario.onActivity {
        val rows = it.findViewById<ViewGroup>(R.id.homeRows)
        assertTrue("focus is back on a home tile", rows.hasFocus())
    }

    private fun settle(ms: Long) {
        instrumentation.waitForIdleSync()
        Thread.sleep(ms)
    }
}
