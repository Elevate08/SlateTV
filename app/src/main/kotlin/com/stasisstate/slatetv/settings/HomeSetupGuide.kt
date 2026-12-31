package com.stasisstate.slatetv.settings

import android.content.Context

/** What to tell the user about making Slate TV their Home app, per device. Mirrors docs/SETUP.md. */
object HomeSetupGuide {
    const val SETUP_URL = "https://stasisstate.com/slatetv-setup.html"

    internal const val GOOGLE_TV_LAUNCHER = "com.google.android.apps.tv.launcherx"

    internal enum class Device { GOOGLE_TV, SHIELD, OTHER }

    internal fun deviceFor(manufacturer: String, homePackage: String?, hasGoogleTvLauncher: Boolean): Device = when {
        manufacturer.equals("NVIDIA", ignoreCase = true) -> Device.SHIELD
        hasGoogleTvLauncher || homePackage == GOOGLE_TV_LAUNCHER -> Device.GOOGLE_TV
        else -> Device.OTHER
    }

    internal fun device(context: Context, homePackage: String?): Device = deviceFor(
        android.os.Build.MANUFACTURER,
        homePackage,
        runCatching { context.packageManager.getPackageInfo(GOOGLE_TV_LAUNCHER, 0) }.isSuccess,
    )

    /** The welcome screen is offered once, and never to someone who has already set Slate TV as Home. */
    internal fun shouldShowWelcome(alreadyShown: Boolean, isDefaultHome: Boolean): Boolean =
        !alreadyShown && !isDefaultHome

    private const val PREFS = "slate_welcome"
    private const val KEY_SHOWN = "shown"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun wasWelcomeShown(context: Context): Boolean = prefs(context).getBoolean(KEY_SHOWN, false)

    fun setWelcomeShown(context: Context, shown: Boolean = true) {
        prefs(context).edit().putBoolean(KEY_SHOWN, shown).apply()
    }
}
