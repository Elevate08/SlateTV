package com.stasisstate.slatetv.settings

import com.stasisstate.slatetv.settings.HomeSetupGuide.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSetupGuideTest {
    @Test
    fun welcomeShowsOnceAndOnlyWhenNotDefaultHome() {
        assertTrue(HomeSetupGuide.shouldShowWelcome(alreadyShown = false, isDefaultHome = false))
        assertFalse(HomeSetupGuide.shouldShowWelcome(alreadyShown = true, isDefaultHome = false))
        assertFalse(HomeSetupGuide.shouldShowWelcome(alreadyShown = false, isDefaultHome = true))
    }

    @Test
    fun picksStepsForTheDevice() {
        assertEquals(Device.SHIELD, HomeSetupGuide.deviceFor("NVIDIA", "com.google.android.tvlauncher", false))
        assertEquals(Device.GOOGLE_TV, HomeSetupGuide.deviceFor("Google", HomeSetupGuide.GOOGLE_TV_LAUNCHER, false))
        assertEquals(Device.GOOGLE_TV, HomeSetupGuide.deviceFor("Google", "com.example.launcher", true))
        assertEquals(Device.OTHER, HomeSetupGuide.deviceFor("Sony", "com.google.android.tvlauncher", false))
    }

    @Test
    fun neverSuggestsDisablingTheGoogleTvLauncher() {
        val tip = DefaultLauncherHelper.adbTipText("com.stasisstate.slatetv", HomeSetupGuide.GOOGLE_TV_LAUNCHER)
        assertFalse(tip.contains("disable-user"))
        val recovery = DefaultLauncherHelper.adbTipText("com.stasisstate.slatetv", "com.example.recovery", isGoogleTv = true)
        assertFalse(recovery.contains("disable-user"))
    }
}
