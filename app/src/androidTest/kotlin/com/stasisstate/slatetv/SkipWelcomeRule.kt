package com.stasisstate.slatetv

import androidx.test.platform.app.InstrumentationRegistry
import com.stasisstate.slatetv.settings.HomeSetupGuide
import org.junit.rules.ExternalResource

/** Keeps the first-launch welcome dialog from covering HomeActivity on a fresh test device. */
class SkipWelcomeRule : ExternalResource() {
    override fun before() {
        HomeSetupGuide.setWelcomeShown(InstrumentationRegistry.getInstrumentation().targetContext)
    }
}
