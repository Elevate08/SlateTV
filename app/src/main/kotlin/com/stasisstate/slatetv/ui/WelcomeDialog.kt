package com.stasisstate.slatetv.ui

import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.stasisstate.slatetv.R
import com.stasisstate.slatetv.connector.immich.QrCodeGenerator
import com.stasisstate.slatetv.settings.DefaultLauncherHelper
import com.stasisstate.slatetv.settings.HomeSetupGuide

/** Fills the shared "scan for the setup guide" block inside [root]. */
internal fun bindSetupQr(root: View) {
    root.findViewById<ImageView>(R.id.setupQrImage).setImageBitmap(QrCodeGenerator.generate(HomeSetupGuide.SETUP_URL))
    root.findViewById<TextView>(R.id.setupQrUrl).text = HomeSetupGuide.SETUP_URL
}

/** First-launch (and on request) explanation of how to make Slate TV the Home app. */
internal class WelcomeDialog(
    private val activity: AppCompatActivity,
    private val onSetDefault: () -> Boolean,
    private val onOpenHomeSettings: () -> Boolean,
    onDismissed: () -> Unit,
) {
    private val dialog = Dialog(activity, R.style.Theme_SlateTV_Dialog)
    private val status: TextView
    private val steps: TextView
    private val setDefault: TextView
    private val openSettings: TextView
    private val skip: TextView
    private val later: TextView

    private var pickerChangedNothing = false

    init {
        val root = activity.layoutInflater.inflate(R.layout.dialog_welcome, null)
        status = root.findViewById(R.id.welcomeStatus)
        steps = root.findViewById(R.id.welcomeSteps)
        setDefault = root.findViewById(R.id.welcomeSetDefault)
        openSettings = root.findViewById(R.id.welcomeOpenSettings)
        skip = root.findViewById(R.id.welcomeSkip)
        later = root.findViewById(R.id.welcomeLater)
        bindSetupQr(root)

        setDefault.setOnClickListener { if (!onSetDefault()) showNoPicker() }
        openSettings.setOnClickListener { if (!onOpenHomeSettings()) showNoPicker() }
        skip.setOnClickListener { dialog.dismiss() }

        dialog.setContentView(root)
        dialog.setOnDismissListener { onDismissed() }
    }

    fun show() {
        refresh()
        dialog.show()
        val width = (WIDTH_DP * activity.resources.displayMetrics.density).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        defaultButton().requestFocus()
    }

    fun dismiss() = dialog.dismiss()

    /** The role request can be refused without showing anything, so say when nothing changed. */
    fun onPickerResult() {
        val home = DefaultLauncherHelper.getHomeStatus(activity)
        pickerChangedNothing = !home.isActive && !home.roleHeld
        refresh()
        if (pickerChangedNothing) openSettings.requestFocus()
    }

    /** Re-reads the Home status; called on return from the system picker or settings. */
    fun refresh() {
        val home = DefaultLauncherHelper.getHomeStatus(activity)
        val device = HomeSetupGuide.device(activity, home.otherLauncherPackage)
        status.setText(
            when {
                home.isActive -> R.string.welcome_status_active
                device == HomeSetupGuide.Device.GOOGLE_TV -> R.string.welcome_status_google_tv
                home.isOverridden -> R.string.welcome_status_overridden
                pickerChangedNothing -> R.string.welcome_status_unchanged
                else -> R.string.welcome_status_inactive
            },
        )
        steps.setText(
            when {
                home.isActive -> R.string.welcome_steps_active
                device == HomeSetupGuide.Device.GOOGLE_TV -> R.string.welcome_steps_google_tv
                home.isOverridden -> R.string.welcome_steps_overridden
                device == HomeSetupGuide.Device.SHIELD -> R.string.welcome_steps_shield
                else -> R.string.welcome_steps_other
            },
        )
        // With the role already held there is nothing left for the role request to do.
        setDefault.visibility = if (home.isActive || home.roleHeld) View.GONE else View.VISIBLE
        openSettings.visibility = if (home.isActive) View.GONE else View.VISIBLE
        skip.setText(if (home.isActive) R.string.welcome_done else R.string.welcome_skip)
        later.visibility = if (home.isActive) View.GONE else View.VISIBLE
        if (dialog.isShowing && dialog.currentFocus?.isShown != true) defaultButton().requestFocus()
    }

    private fun defaultButton(): TextView {
        val home = DefaultLauncherHelper.getHomeStatus(activity)
        // Don't start the user on an action Google TV is known to ignore.
        val ignored = HomeSetupGuide.device(activity, home.otherLauncherPackage) == HomeSetupGuide.Device.GOOGLE_TV
        return when {
            // Overridden: choosing again won't help, so don't start on the settings button either.
            home.isActive || ignored || home.roleHeld -> skip
            else -> setDefault
        }
    }

    private fun showNoPicker() {
        status.setText(R.string.welcome_no_picker)
    }

    private companion object {
        const val WIDTH_DP = 760
    }
}
