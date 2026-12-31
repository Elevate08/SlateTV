package com.stasisstate.slatetv.ui

import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stasisstate.slatetv.settings.DefaultLauncherHelper
import com.stasisstate.slatetv.settings.HomeSetupGuide
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WelcomeInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Before
    fun firstLaunch() {
        assumeFalse("needs a device where Slate TV is not Home", DefaultLauncherHelper.getHomeStatus(context).isActive)
        HomeSetupGuide.setWelcomeShown(context, false)
    }

    @After
    fun restore() = HomeSetupGuide.setWelcomeShown(context)

    @Test
    fun welcomeCoversHomeOnceAndBackSkipsIt() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            SystemClock.sleep(1_500)
            var covered = false
            scenario.onActivity { covered = !it.hasWindowFocus() }
            assertTrue("welcome dialog holds the window", covered)
            assertTrue(HomeSetupGuide.wasWelcomeShown(context))

            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            SystemClock.sleep(800)
            scenario.onActivity {
                assertTrue("Back returns to home", it.hasWindowFocus())
                assertTrue("home focus is restored", it.currentFocus != null)
            }
        }
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            SystemClock.sleep(1_500)
            var covered = true
            scenario.onActivity { covered = !it.hasWindowFocus() }
            assertFalse("not offered a second time", covered)
        }
    }
}
