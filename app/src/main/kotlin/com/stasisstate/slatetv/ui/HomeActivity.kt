package com.stasisstate.slatetv.ui

import android.Manifest
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.stasisstate.slatetv.R
import com.stasisstate.slatetv.SlateApplication
import com.stasisstate.slatetv.apps.AppInfo
import com.stasisstate.slatetv.billing.TipJar
import com.stasisstate.slatetv.calendar.CalendarAgenda
import com.stasisstate.slatetv.calendar.GoogleCalendarSource
import com.stasisstate.slatetv.category.AppCategory
import com.stasisstate.slatetv.category.HomeRow
import com.stasisstate.slatetv.category.groupIntoRows
import com.stasisstate.slatetv.connector.homeassistant.HaStatus
import com.stasisstate.slatetv.connector.homeassistant.HomeAssistantRuntime
import com.stasisstate.slatetv.connector.homeassistant.HomeAssistantSettingsActivity
import com.stasisstate.slatetv.settings.DefaultLauncherHelper
import com.stasisstate.slatetv.settings.HomeSetupGuide
import com.stasisstate.slatetv.settings.LauncherSettings
import com.stasisstate.slatetv.wallpaper.plugins.SlateCollectionPlugin
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.stasisstate.slatetv.shelf.ShelfManager
import com.stasisstate.slatetv.shelf.ShelfPluginRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Slate TV Home Activity.
 *
 * Engineered specifically to eliminate black screens and wake-up lag on Android TV:
 * - Zero Accessibility Service required.
 * - Handles HDMI-CEC display configuration changes in-place without Activity recreation.
 * - Hydrates cached backdrop immediately (< 20ms) with guaranteed non-black gradient underneath.
 * - Automatically restores D-pad focus and retries network sync on wake-up.
 */
class HomeActivity : AppCompatActivity() {

    private val app: SlateApplication
        get() = application as SlateApplication

    private lateinit var backdropRenderer: BackdropRenderer
    private lateinit var hudContainer: ViewGroup
    private lateinit var photoCaptionText: TextView
    private lateinit var offlineBadge: TextView
    private lateinit var homeClock: TextClock
    private lateinit var focusedLabelText: TextView
    private lateinit var homeRows: HomeRowsController
    private lateinit var btnNextPhoto: ImageButton
    private lateinit var btnSettings: ImageButton

    private lateinit var calendarPanel: HomeCalendarPanel
    private val calendarSource by lazy { GoogleCalendarSource(applicationContext) }
    private var calendarAgenda: CalendarAgenda? = null
    private var calendarRefreshJob: Job? = null
    private var calendarInForeground = false

    private val shelfRegistry by lazy { ShelfPluginRegistry(this) }
    private val shelfManager by lazy {
        ShelfManager(lifecycleScope, shelfRegistry) { migratedDisabledShelfIds() }
    }

    /**
     * Returns saved disabled shelf IDs with unambiguous legacy manifest IDs translated to canonical
     * IDs, persisting the migration once the registry has resolved them.
     */
    private fun migratedDisabledShelfIds(): Set<String> {
        val saved = app.launcherPreferences.load().disabledShelfPluginIds
        val migrated = shelfRegistry.migrateDisabledIds(saved)
        if (migrated != saved) {
            app.launcherPreferences.update { it.copy(disabledShelfPluginIds = shelfRegistry.migrateDisabledIds(it.disabledShelfPluginIds)) }
        }
        return migrated
    }
    private lateinit var shelfController: HomeShelfController
    private lateinit var haControls: HomeAssistantControlsPanel

    /** Last home item the user focused; restored on every return to home and across process death. */
    private var rememberedFocus: HomeFocusKey? = null

    /** Last dock tile or pill the user focused; where Down from the shelf / HA row lands. */
    private var lastDockRowFocus: HomeFocusKey? = null

    /** Last item other than the Settings gear the user focused; where Down from the gear returns. */
    private var lastBelowGearFocus: HomeFocusKey? = null

    /** A restore of [rememberedFocus] is outstanding; programmatic focus moves are not recorded meanwhile. */
    private var focusRestorePending = true
    private var initialFocusPlaced = false
    private var dockLoaded = false
    private var restoreRetries = 0
    private var restoreRetryPosted = false
    private var lastUserKeyAt = 0L
    private lateinit var allAppsController: AllAppsOverlayController
    private lateinit var settingsController: SettingsDrawerController
    private lateinit var tipJar: TipJar

    private var allInstalledApps: List<AppInfo> = emptyList()
    private var dockApps: List<AppInfo> = emptyList()
    private var shownRows: List<HomeRow<String>> = emptyList()
    private var regroupPending = false
    private var categoryJob: Job? = null
    private var contextDialog: Dialog? = null
    private var currentSettings: LauncherSettings = LauncherSettings()
    private var isIdleGalleryMode = false
    private var isContextMenuOpen = false
    private var welcomeDialog: WelcomeDialog? = null
    private val isWelcomeOpen: Boolean get() = welcomeDialog != null
    private var reorderingPackageName: String? = null
    private var reorderingLabel: String? = null
    private val dockReorder = DockReorderController()
    private var skipNextResumeShelfRefresh = false
    private var wallpaperCollectJob: Job? = null
    private var tipJarCollectJob: Job? = null
    private var reloadAppsJob: Job? = null

    private val homePickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { onHomePickerResult() }

    private val calendarPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                setShowCalendarEvents(true)
            } else {
                Toast.makeText(this, R.string.calendar_permission_denied, Toast.LENGTH_LONG).show()
            }
        }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val enterIdleRunnable = Runnable { enterIdleGalleryMode() }

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            lifecycleScope.launch {
                reloadApps()
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread {
                offlineBadge.visibility = View.GONE
                app.wallpaperManager.onNetworkRestored()
                shelfManager.refresh()
                HomeAssistantRuntime.reconnectIfIdle()
                app.categoryResolver.onNetworkRestored()
                lookUpCategories()
            }
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            // Fires once DHCP/LAN routing finishes after TV wake-up
            runOnUiThread {
                offlineBadge.visibility = View.GONE
                app.wallpaperManager.onNetworkRestored()
                shelfManager.refresh()
            }
        }

        override fun onLost(network: Network) {
            runOnUiThread {
                updateOfflineIndicator()
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            // HDMI-CEC TV power-on / HDR switch recovery
            backdropRenderer.ensureVisibleAfterWake()
            ensureValidFocus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        rememberedFocus = HomeFocusKey.decode(savedInstanceState?.getStringArrayList(STATE_FOCUS))
        lastDockRowFocus = HomeFocusKey.decode(savedInstanceState?.getStringArrayList(STATE_DOCK_ROW_FOCUS))
        lastBelowGearFocus = HomeFocusKey.decode(savedInstanceState?.getStringArrayList(STATE_BELOW_GEAR_FOCUS))

        bindViews()
        setupTipJar()
        setupDock()
        shelfController = HomeShelfController(findViewById(R.id.homeShelfContainer), lifecycleScope, app.sharedHttpClient)
        lifecycleScope.launch {
            shelfManager.shelves.collect { shelves ->
                val hadFocus = shelfController.hasFocus()
                shelfController.render(shelves)
                if (hadFocus && !shelfController.hasFocus()) restoreDockFocus()
                attemptHomeFocusRestore()
            }
        }
        setupHomeAssistantControls()
        setupActionPills()
        setupOverlays()
        registerBackHandler()
        hudContainer.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus -> onHomeFocusChanged(newFocus) }

        currentSettings = app.launcherPreferences.load()
        applyUiPreferences(currentSettings)

        val metrics = resources.displayMetrics
        app.wallpaperManager.configureDisplay(metrics.widthPixels, metrics.heightPixels)
        app.wallpaperManager.start(currentSettings)

        observeWallpaperState()
        reloadApps()
        registerSystemObservers()
        resetIdleTimer()
        // Only from onCreate, never onResume: it must not pop up after a permission prompt or picker.
        hudContainer.post { showWelcomeOnFirstLaunch() }
    }

    private fun showWelcomeOnFirstLaunch() {
        if (isDestroyed || isFinishing) return
        val show = HomeSetupGuide.shouldShowWelcome(
            alreadyShown = HomeSetupGuide.wasWelcomeShown(this),
            isDefaultHome = DefaultLauncherHelper.getHomeStatus(this).isActive,
        )
        HomeSetupGuide.setWelcomeShown(this)
        if (show) showWelcome()
    }

    private fun showWelcome() {
        if (isWelcomeOpen) return
        welcomeDialog = WelcomeDialog(
            activity = this,
            onSetDefault = ::requestDefaultHome,
            onOpenHomeSettings = ::openHomeSettings,
            onDismissed = {
                welcomeDialog = null
                if (!isDestroyed) {
                    resetIdleTimer()
                    if (regroupPending) regroup()
                    refreshSettingsIfOpen()
                }
            },
        )
        mainHandler.removeCallbacks(enterIdleRunnable)
        welcomeDialog?.show()
    }

    override fun onStart() {
        super.onStart()
        runCatching {
            val dm = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            dm?.registerDisplayListener(displayListener, mainHandler)
        }
        shelfManager.start()
        skipNextResumeShelfRefresh = true
    }

    override fun onStop() {
        runCatching {
            val dm = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            dm?.unregisterDisplayListener(displayListener)
        }
        shelfManager.stop()
        skipNextResumeShelfRefresh = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        calendarInForeground = true
        refreshCalendarEvents()
        exitIdleGalleryMode()
        backdropRenderer.ensureVisibleAfterWake()
        app.wallpaperManager.onResume()
        HomeAssistantRuntime.syncListener()
        val shelfRefreshStarted = skipNextResumeShelfRefresh
        skipNextResumeShelfRefresh = false
        if (!shelfRefreshStarted || settingsController.isVisible) {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    shelfRegistry.refresh()
                }
                if (!shelfRefreshStarted) shelfManager.refresh()
                refreshSettingsIfOpen()
            }
        }
        updateOfflineIndicator()
        ensureValidFocus()
        welcomeDialog?.refresh()
        resetIdleTimer()
        refreshSettingsIfOpen()
    }

    override fun onPause() {
        calendarInForeground = false
        refreshCalendarEvents()
        exitDockReorderMode()
        super.onPause()
        mainHandler.removeCallbacks(enterIdleRunnable)
        app.wallpaperManager.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            backdropRenderer.ensureVisibleAfterWake()
            ensureValidFocus()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshCalendarEvents()
        val metrics = resources.displayMetrics
        app.wallpaperManager.configureDisplay(metrics.widthPixels, metrics.heightPixels)
        backdropRenderer.ensureVisibleAfterWake()
        ensureValidFocus()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home closes any open overlay and restores the calm home screen
        exitDockReorderMode()
        if (allAppsController.isVisible) allAppsController.close()
        if (settingsController.isVisible) settingsController.close()
        exitIdleGalleryMode()
        ensureValidFocus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        rememberedFocus?.let { outState.putStringArrayList(STATE_FOCUS, it.encode()) }
        lastDockRowFocus?.let { outState.putStringArrayList(STATE_DOCK_ROW_FOCUS, it.encode()) }
        lastBelowGearFocus?.let { outState.putStringArrayList(STATE_BELOW_GEAR_FOCUS, it.encode()) }
    }

    override fun onDestroy() {
        super.onDestroy()
        welcomeDialog?.dismiss()
        wallpaperCollectJob?.cancel()
        tipJarCollectJob?.cancel()
        reloadAppsJob?.cancel()
        mainHandler.removeCallbacks(enterIdleRunnable)
        backdropRenderer.releaseDrawables()
        tipJar.release()
        unregisterSystemObservers()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = dispatchHomeKey(event)
        // Clicks run on key UP and can change the focused item's identity without moving focus
        // (e.g. Next Shelf swaps the shelf under the focused button), so re-snapshot afterwards.
        if (event.action == KeyEvent.ACTION_UP) rememberCurrentHomeFocus()
        return handled
    }

    private fun dispatchHomeKey(event: KeyEvent): Boolean {
        if (handleDockReorderKey(event)) return true
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (isIdleGalleryMode) {
                exitIdleGalleryMode()
                resetIdleTimer()
                // Consume wake-up key except Media Next
                if (event.keyCode != KeyEvent.KEYCODE_MEDIA_NEXT) {
                    return true
                }
            } else {
                resetIdleTimer()
                // The user is driving focus now: drop any outstanding restore and remember the item
                // they are acting on (this also catches focus that settled after a posted move).
                lastUserKeyAt = SystemClock.uptimeMillis()
                focusRestorePending = false
                initialFocusPlaced = true
                rememberCurrentHomeFocus()
            }

            if (handleRowKey(event)) return true

            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_CHANNEL_UP,
                -> {
                    showNextPhoto()
                    return true
                }

                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (event.repeatCount == 0 && !allAppsController.isVisible && !settingsController.isVisible) {
                        if (btnSettings.hasFocus()) {
                            enterIdleGalleryMode()
                            return true
                        }
                        if (haControls.hasFocus()) {
                            if (shelfController.requestFocus()) return true
                        } else if (!shelfController.hasFocus()) {
                            if (haControls.requestFocus()) return true
                            if (shelfController.requestFocus()) return true
                        } else if (shelfController.moveVertical(KeyEvent.KEYCODE_DPAD_UP)) {
                            return true
                        }
                        // Above the top row sits the gear; Up again from there enters Gallery Mode.
                        shelfController.clearPendingFocus()
                        btnSettings.requestFocus()
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    // Nothing sits beside the gear; focus search would jump down to a lower row.
                    if (btnSettings.hasFocus()) return true
                    if (shelfController.hasFocus() && shelfController.moveHorizontal(event.keyCode)) return true
                }

                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (btnSettings.hasFocus()) {
                        returnFocusFromGear()
                        return true
                    }
                    if (shelfController.hasFocus() && !allAppsController.isVisible && !settingsController.isVisible) {
                        if (!shelfController.moveVertical(KeyEvent.KEYCODE_DPAD_DOWN) && !haControls.requestFocus()) {
                            restoreDockFocus()
                        }
                        return true
                    }
                    if (haControls.hasFocus() && !allAppsController.isVisible && !settingsController.isVisible) {
                        restoreDockFocus()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** D-pad inside the category rows and between them and the pills. */
    private fun handleRowKey(event: KeyEvent): Boolean {
        if (allAppsController.isVisible || settingsController.isVisible) return false
        if (btnNextPhoto.hasFocus()) {
            return when (event.keyCode) {
                // The pill is on the bottom line, and with no rows it is where focus rests.
                KeyEvent.KEYCODE_DPAD_DOWN -> onDownFromLastRow(event)
                KeyEvent.KEYCODE_DPAD_LEFT -> homeRows.focusLastTile()
                else -> false
            }
        }
        val (row, index) = currentFocus?.let(homeRows::locate) ?: return false
        val move = resolveRowMove(homeRows.rowSizes(), row, index, event.keyCode, homeRows::rememberedIndex)
            ?: return false
        return when (move) {
            // Within a row the list handles it, scrolling as it goes.
            is RowMove.To -> if (move.row == row) false else {
                homeRows.focusTileWhenReady(move.row, move.index)
                true
            }
            RowMove.Pills -> btnNextPhoto.requestFocus()
            RowMove.Stay -> true
            // A held Up stops at the top row instead of running on to the gear and Gallery Mode.
            RowMove.ExitUp -> event.repeatCount > 0
            RowMove.LastRowDown -> onDownFromLastRow(event)
        }
    }

    /** Down below the bottom row opens All Apps; a held Down stops at the bottom row instead. */
    private fun onDownFromLastRow(event: KeyEvent): Boolean {
        if (event.repeatCount == 0 && reorderingPackageName == null) openAllApps()
        return true
    }

    private fun openAllApps() {
        shelfController.clearPendingFocus()
        hudContainer.visibility = View.INVISIBLE
        allAppsController.open()
    }

    private fun registerBackHandler() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBackNavigation()
                }
            },
        )
    }

    private fun handleBackNavigation() {
        when {
            reorderingPackageName != null -> exitDockReorderMode()
            settingsController.isVisible -> settingsController.close()
            allAppsController.isVisible -> allAppsController.close()
            isIdleGalleryMode -> {
                exitIdleGalleryMode()
                resetIdleTimer()
            }
            else -> enterIdleGalleryMode()
        }
    }

    private fun bindViews() {
        val layerA = findViewById<ImageView>(R.id.backdropLayerA)
        val layerB = findViewById<ImageView>(R.id.backdropLayerB)
        val portraitForeground = findViewById<ImageView>(R.id.portraitForeground)
        val dimView = findViewById<View>(R.id.backdropDimView)
        backdropRenderer = BackdropRenderer(layerA, layerB, portraitForeground, dimView)

        hudContainer = findViewById(R.id.hudContainer)
        photoCaptionText = findViewById(R.id.photoCaptionText)
        offlineBadge = findViewById(R.id.offlineBadge)
        homeClock = findViewById(R.id.homeClock)
        calendarPanel = HomeCalendarPanel(findViewById(R.id.homeCalendarPanel))
        focusedLabelText = findViewById(R.id.focusedLabelText)
        btnNextPhoto = findViewById(R.id.btnNextPhoto)
        btnSettings = findViewById(R.id.btnSettings)
    }

    private fun setupDock() {
        homeRows = HomeRowsController(
            viewport = findViewById(R.id.homeRowsViewport),
            container = findViewById(R.id.homeRows),
            newAdapter = ::newDockAdapter,
        )
        hudContainer.viewTreeObserver.addOnGlobalLayoutListener { fitRows() }
    }

    private fun newDockAdapter() = AppDockAdapter(
        squareIcons = currentSettings.squareIcons,
        onAppClick = { info ->
            if (reorderingPackageName != null) exitDockReorderMode() else launchApp(info)
        },
        onAppLongClick = { info ->
            if (reorderingPackageName == null) showAppContextMenu(info, fromDock = true)
        },
        onAppFocused = { info ->
            val reordering = reorderingPackageName
            setFocusedLabel(
                if (reordering != null) DockReorderController.prompt(reorderingLabel ?: info.label) else info.label,
            )
        },
    )

    /** Sizes the row window to what is free below the clock and calendar (at least one row). */
    private fun fitRows() {
        val rowHeight = homeRows.rowHeight()
        if (rowHeight == 0 || hudContainer.height == 0) return
        fun used(id: Int): Int {
            val view = findViewById<View>(id)
            if (view.visibility == View.GONE) return 0
            val margins = view.layoutParams as ViewGroup.MarginLayoutParams
            return view.height + margins.topMargin + margins.bottomMargin
        }
        val available = hudContainer.height - hudContainer.paddingTop - hudContainer.paddingBottom -
            used(R.id.homeTopColumn) - used(R.id.homeShelfContainer) - used(R.id.homeAssistantControls) -
            used(R.id.focusedLabelText) - dp(8)
        val count = rowsThatFit(available, rowHeight)
        // Not from inside the layout pass: a requestLayout made there is dropped.
        hudContainer.post { homeRows.setVisibleRows(count) }
    }

    private fun categoryOf(info: AppInfo): AppCategory =
        app.categoryResolver.categoryOf(info.packageName, info.systemCategory)

    private fun submitRows(onSubmitted: () -> Unit = {}) {
        val rows = groupIntoRows(dockApps, ::categoryOf)
        shownRows = rows.map { row -> HomeRow(row.category, row.apps.map { it.packageName }) }
        regroupPending = false
        homeRows.submit(rows)
        onSubmitted()
    }

    /** Moves tiles whose category changed, keeping focus on the same app. Held while one is being moved. */
    private fun regroup() {
        if (reorderingPackageName != null || isContextMenuOpen) {
            regroupPending = true
            return
        }
        val rows = groupIntoRows(dockApps, ::categoryOf)
        if (rows.map { row -> HomeRow(row.category, row.apps.map { it.packageName }) } == shownRows) {
            regroupPending = false
            return
        }
        // Moving a focused tile drops focus; the framework's pick is not the user's.
        focusRestorePending = true
        submitRows { hudContainer.post { ensureValidFocus() } }
    }

    private fun applyCategoryLookupSetting() {
        if (currentSettings.playCategoryLookup) {
            app.categoryResolver.onNetworkRestored()
            lookUpCategories()
        } else {
            categoryJob?.cancel()
        }
    }

    /** Asks the Play Store about shown apps we can't place, one at a time, off the drawing path. */
    private fun lookUpCategories() {
        if (categoryJob?.isActive == true) return
        val resolver = app.categoryResolver
        categoryJob = lifecycleScope.launch {
            while (true) {
                val next = dockApps.firstOrNull { resolver.needsLookup(it.packageName) } ?: break
                if (resolver.lookup(next.packageName)) regroup()
            }
        }
    }

    private fun setupActionPills() {
        configurePill(btnNextPhoto, "Next Photo") {
            showNextPhoto()
        }
        configurePill(btnSettings, "Settings") {
            shelfController.clearPendingFocus()
            hudContainer.visibility = View.INVISIBLE
            tipJar.connect()
            settingsController.open(app.wallpaperManager.state.value.lastSyncStatus)
        }
    }

    private fun showNextPhoto() {
        if (currentSettings.isWallpaperFixed) {
            Toast.makeText(this, "Wallpaper is fixed. Change it in Settings.", Toast.LENGTH_SHORT).show()
        } else {
            app.wallpaperManager.requestNext(forceFresh = true)
        }
    }

    private fun showWallpaperMenu() {
        val settings = app.launcherPreferences.load()
        val current = settings.wallpaperId.takeIf { settings.isWallpaperFixed }
        val showingCollection = settings.activePluginId == SlateCollectionPlugin.PLUGIN_ID
        fun choose(id: String) {
            val updated = app.launcherPreferences.update {
                it.copy(activePluginId = SlateCollectionPlugin.PLUGIN_ID, wallpaperId = id)
            }
            currentSettings = updated
            app.wallpaperManager.applySettings(updated, pluginChanged = true)
            refreshSettingsIfOpen()
        }
        val wallpapers = SlateCollectionPlugin.WALLPAPERS
        val entries = listOf<SlateCollectionPlugin.Wallpaper?>(null) + wallpapers
        showOptionsDialog(
            title = "Wallpaper",
            options = entries.map { wallpaper ->
                val selected = showingCollection && current == wallpaper?.id
                ((if (selected) "✓  " else "") + (wallpaper?.name ?: "Cycle all")) to { choose(wallpaper?.id.orEmpty()) }
            },
            focusIndex = entries.indexOfFirst { it?.id == current }.coerceAtLeast(0),
            icons = entries.map { it?.let(::wallpaperThumbnail) },
        )
    }

    private fun wallpaperThumbnail(wallpaper: SlateCollectionPlugin.Wallpaper): Drawable? = runCatching {
        val options = BitmapFactory.Options().apply { inSampleSize = 16 }
        val bitmap = assets.open(wallpaper.assetPath).use { BitmapFactory.decodeStream(it, null, options) }
        bitmap?.let { BitmapDrawable(resources, it).apply { setBounds(0, 0, dp(80), dp(45)) } }
    }.getOrNull()

    private fun configurePill(button: ImageButton, label: String, onClick: () -> Unit) {
        button.setColorFilter(Color.WHITE)
        button.setOnClickListener { onClick() }
        button.setOnFocusChangeListener { v, hasFocus ->
            val scale = if (hasFocus) 1.12f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(120L).start()
            button.setColorFilter(if (hasFocus) Color.parseColor("#0A0D12") else Color.WHITE)
            if (hasFocus) {
                setFocusedLabel(label)
            }
        }
    }

    private fun setupOverlays() {
        allAppsController = AllAppsOverlayController(
            overlayView = findViewById(R.id.allAppsOverlay),
            recyclerView = findViewById(R.id.allAppsRecyclerView),
            onLaunchApp = { launchApp(it) },
            onAppContextAction = { showAppContextMenu(it, fromDock = false) },
            onClosed = {
                showHudAndRestoreFocus()
            },
        )

        settingsController = SettingsDrawerController(
            context = this,
            scope = lifecycleScope,
            overlayView = findViewById(R.id.settingsOverlay),
            itemsContainer = findViewById(R.id.settingsItemsContainer),
            statusSummaryView = findViewById(R.id.settingsStatusSummary),
            preferences = app.launcherPreferences,
            pluginRegistry = app.pluginRegistry,
            shelfRegistry = shelfRegistry,
            appRepository = app.appRepository,
            dockPreferences = app.dockPreferences,
            diskCache = app.diskCache,
            onSettingsChanged = { updated, pluginChanged, appsChanged ->
                if (currentSettings.disabledShelfPluginIds != updated.disabledShelfPluginIds) {
                    shelfManager.refresh()
                }
                val lookupToggled = currentSettings.playCategoryLookup != updated.playCategoryLookup
                currentSettings = updated
                if (lookupToggled) applyCategoryLookupSetting()
                applyUiPreferences(updated)
                app.wallpaperManager.applySettings(updated, pluginChanged)
                if (appsChanged) reloadApps()
            },
            onClearCache = {
                app.diskCache.clear()
                Toast.makeText(this, "Photo cache cleared", Toast.LENGTH_SHORT).show()
            },
            onTipSelected = { productId ->
                tipJar.launch(this, productId)
            },
            onManageDefaultHome = { showDefaultLauncherDialog() },
            onShowWelcome = { showWelcome() },
            calendarStatus = ::calendarSettingsStatus,
            onCalendarSettingClicked = ::onCalendarSettingClicked,
            homeAssistantStatus = ::homeAssistantSettingsStatus,
            onHomeAssistantClicked = {
                runCatching {
                    startActivity(Intent(this, HomeAssistantSettingsActivity::class.java))
                }
            },
            onClosed = {
                showHudAndRestoreFocus()
            },
            onChooseWallpaper = ::showWallpaperMenu,
        )
    }

    private fun setupHomeAssistantControls() {
        haControls = HomeAssistantControlsPanel(
            container = findViewById(R.id.homeAssistantControls),
            scope = lifecycleScope,
            onFocusLabel = { setFocusedLabel(it) },
            onDialogOpen = { open ->
                isContextMenuOpen = open
                if (open) {
                    mainHandler.removeCallbacks(enterIdleRunnable)
                } else {
                    resetIdleTimer()
                    if (regroupPending) regroup()
                }
            },
        )
        lifecycleScope.launch {
            combine(HomeAssistantRuntime.config, HomeAssistantRuntime.entities) { config, entities -> config to entities }
                .collect { (config, entities) ->
                    val hadFocus = haControls.hasFocus()
                    haControls.render(config, entities)
                    if (hadFocus && !haControls.hasFocus()) restoreDockFocus()
                    attemptHomeFocusRestore()
                }
        }
        lifecycleScope.launch {
            HomeAssistantRuntime.status.collect {
                if (::settingsController.isInitialized) refreshSettingsIfOpen()
            }
        }
    }

    private fun homeAssistantSettingsStatus(): String {
        val config = HomeAssistantRuntime.config.value
        return when (HomeAssistantRuntime.status.value) {
            HaStatus.NotConfigured -> getString(R.string.ha_settings_not_configured)
            HaStatus.Connecting -> getString(R.string.ha_settings_connecting)
            HaStatus.Connected -> getString(
                R.string.ha_settings_connected,
                resources.getQuantityString(R.plurals.ha_settings_controls, config.homeEntityIds.size, config.homeEntityIds.size),
                resources.getQuantityString(R.plurals.ha_settings_doorbells, config.doorbells.size, config.doorbells.size),
            )
            HaStatus.AuthFailed -> getString(R.string.ha_settings_auth_failed)
            is HaStatus.Disconnected -> getString(R.string.ha_settings_offline)
        }
    }

    private fun calendarSettingsStatus(): Int = when {
        !calendarSource.isProviderAvailable() -> R.string.calendar_setting_unsupported
        !currentSettings.showCalendarEvents -> R.string.calendar_setting_off
        !calendarSource.hasReadPermission() -> R.string.calendar_setting_permission_required
        else -> when (val agenda = calendarAgenda) {
            null -> R.string.calendar_setting_on
            CalendarAgenda.PermissionRequired -> R.string.calendar_setting_permission_required
            CalendarAgenda.Unavailable -> R.string.calendar_setting_unavailable
            CalendarAgenda.NoSyncedCalendars -> R.string.calendar_setting_not_synced
            CalendarAgenda.MultipleAccounts -> R.string.calendar_setting_multiple_accounts
            is CalendarAgenda.Ready -> if (agenda.events.isEmpty()) {
                R.string.calendar_setting_no_events
            } else {
                R.string.calendar_setting_on
            }
        }
    }

    private fun onCalendarSettingClicked() {
        when {
            currentSettings.showCalendarEvents -> setShowCalendarEvents(false)
            !calendarSource.isProviderAvailable() -> {
                Toast.makeText(this, R.string.calendar_provider_missing, Toast.LENGTH_SHORT).show()
            }
            calendarSource.hasReadPermission() -> setShowCalendarEvents(true)
            else -> {
                runCatching { calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR) }
                    .onFailure {
                        Toast.makeText(this, R.string.calendar_permission_prompt_unavailable, Toast.LENGTH_LONG).show()
                    }
            }
        }
    }

    private fun setShowCalendarEvents(show: Boolean) {
        currentSettings = app.launcherPreferences.update { it.copy(showCalendarEvents = show) }
        refreshCalendarEvents()
        refreshSettingsIfOpen()
    }

    private fun refreshCalendarEvents() {
        calendarRefreshJob?.cancel()
        calendarRefreshJob = null
        if (!calendarInForeground || !currentSettings.showCalendarEvents) {
            showCalendarAgenda(null)
            return
        }
        calendarRefreshJob = lifecycleScope.launch {
            while (isActive) {
                val agenda = calendarSource.readUpcoming()
                ensureActive()
                showCalendarAgenda(
                    if (agenda is CalendarAgenda.Ready && !calendarSource.hasReadPermission()) {
                        CalendarAgenda.PermissionRequired
                    } else {
                        agenda
                    },
                )
                delay(60_000L)
            }
        }
    }

    private fun showCalendarAgenda(agenda: CalendarAgenda?) {
        val previous = calendarAgenda
        calendarAgenda = agenda
        val events = (agenda as? CalendarAgenda.Ready)?.events.orEmpty()
        calendarPanel.render(events)
        val statusChanged = previous?.javaClass != agenda?.javaClass ||
            (previous is CalendarAgenda.Ready && previous.events.isEmpty() != events.isEmpty())
        if (agenda != null && statusChanged) {
            refreshSettingsIfOpen()
        }
    }

    private fun launchHomePicker(intents: List<Intent>): Boolean =
        intents.any { runCatching { homePickerLauncher.launch(it) }.isSuccess }

    private fun onHomePickerResult() {
        refreshSettingsIfOpen()
        val welcome = welcomeDialog
        if (welcome != null) {
            welcome.onPickerResult()
        } else if (DefaultLauncherHelper.getHomeStatus(this).isActive) {
            Toast.makeText(this, "Slate TV is your Default Home launcher", Toast.LENGTH_SHORT).show()
        } else {
            showDefaultLauncherDialog()
        }
    }

    private fun refreshSettingsIfOpen() {
        if (settingsController.isVisible) settingsController.rebuild(app.wallpaperManager.state.value.lastSyncStatus)
    }

    private fun showDefaultLauncherDialog() {
        DefaultLauncherHelper.showDefaultLauncherDialog(
            activity = this,
            onSetDefault = ::requestDefaultHome,
            onOpenHomeSettings = ::openHomeSettings,
        )
    }

    private fun requestDefaultHome(): Boolean {
        val roleIntent = DefaultLauncherHelper.buildRequestHomeRoleIntent(this)
        return launchHomePicker(listOfNotNull(roleIntent) + DefaultLauncherHelper.buildHomeSettingsFallbackIntents())
    }

    private fun openHomeSettings(): Boolean =
        launchHomePicker(DefaultLauncherHelper.buildHomeSettingsFallbackIntents())

    private fun setupTipJar() {
        tipJar = TipJar(this) { message ->
            runOnUiThread {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
        tipJarCollectJob?.cancel()
        tipJarCollectJob = lifecycleScope.launch {
            tipJar.state.collect { state ->
                if (::settingsController.isInitialized) {
                    settingsController.updateTipJarState(state)
                }
            }
        }
    }

    private fun observeWallpaperState() {
        wallpaperCollectJob?.cancel()
        wallpaperCollectJob = lifecycleScope.launch {
            app.wallpaperManager.state.collect { uiState ->
                uiState.backdrop?.let { backdrop ->
                    backdropRenderer.render(backdrop, animate = true)
                    val subtitle = backdrop.subtitle
                    if (currentSettings.showCaption && !subtitle.isNullOrBlank()) {
                        photoCaptionText.text = subtitle
                        photoCaptionText.visibility = View.VISIBLE
                    } else {
                        photoCaptionText.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun applyUiPreferences(settings: LauncherSettings) {
        backdropRenderer.setDimPercent(settings.backdropDimPercent)
        homeRows.setSquareIcons(settings.squareIcons)
        allAppsController.setSquareIcons(settings.squareIcons)
        homeClock.visibility = if (settings.showClock) View.VISIBLE else View.GONE
        val currentSubtitle = app.wallpaperManager.state.value.backdrop?.subtitle
        photoCaptionText.visibility =
            if (settings.showCaption && !currentSubtitle.isNullOrBlank()) View.VISIBLE else View.GONE
        if (settings.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        resetIdleTimer()
    }

    private fun reloadApps() {
        reloadAppsJob?.cancel()
        reloadAppsJob = lifecycleScope.launch {
            val loaded = app.appRepository.loadInstalledApps(currentSettings.showSideloadedApps)
            if (isDestroyed || isFinishing) return@launch
            allInstalledApps = loaded
            dockLoaded = true
            app.dockPreferences.seedDefaultsIfNeeded(loaded.map { it.packageName })

            val hidden = app.dockPreferences.getHiddenPackages()
            val visibleApps = loaded.filterNot { it.packageName in hidden }
            val byPkg = visibleApps.associateBy { it.packageName }

            val pinnedOrder = app.dockPreferences.getPinnedPackages()
            val loadedDock = pinnedOrder.mapNotNull { byPkg[it] }
                .ifEmpty { visibleApps.take(6) }
            dockApps = loadedDock

            val reordering = reorderingPackageName
            if (reordering != null && loadedDock.none { it.packageName == reordering }) {
                exitDockReorderMode()
            }
            submitRows {
                reorderingPackageName?.let { pkg ->
                    dockReorder.syncOrder(homeRows.packagesInRowOf(pkg))
                    homeRows.setReorderingPackage(pkg)
                    homeRows.focusPackage(pkg)
                }
            }
            allAppsController.updateApps(visibleApps, pinnedOrder.toSet())
            if (reorderingPackageName == null) {
                hudContainer.post { ensureValidFocus() }
            }
            lookUpCategories()
        }
    }

    private fun launchApp(appInfo: AppInfo) {
        runCatching {
            val intent = Intent(appInfo.launchIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }.onFailure {
            Toast.makeText(this, "Cannot open ${appInfo.label}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAppContextMenu(appInfo: AppInfo, fromDock: Boolean) {
        val pinned = app.dockPreferences.getPinnedPackages()
        val isPinned = appInfo.packageName in pinned
        val options = mutableListOf<Pair<String, () -> Unit>>()

        if (fromDock && isPinned) {
            options += "Move / Reorder" to { enterDockReorderMode(appInfo) }
            options += "Unpin from Home" to {
                app.dockPreferences.unpin(appInfo.packageName)
                reloadApps()
            }
        } else {
            options += (if (isPinned) "Unpin from Home" else "Pin to Home") to {
                if (isPinned) app.dockPreferences.unpin(appInfo.packageName)
                else app.dockPreferences.pin(appInfo.packageName)
                reloadApps()
            }
        }

        if (fromDock || isPinned) {
            options += "Category: ${categoryOf(appInfo).title}" to { showCategoryMenu(appInfo) }
        }

        options += "Hide App" to {
            app.dockPreferences.hide(appInfo.packageName)
            reloadApps()
        }

        options += "App Info" to {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${appInfo.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
            Unit
        }

        showOptionsDialog(appInfo.label, options)
    }

    private fun showCategoryMenu(appInfo: AppInfo) {
        val current = app.categoryResolver.overrideFor(appInfo.packageName)
        fun choose(category: AppCategory?) {
            app.categoryResolver.setOverride(appInfo.packageName, category)
            regroup()
            lookUpCategories()
        }
        val choices = listOf<AppCategory?>(null) + AppCategory.entries
        showOptionsDialog(
            title = "Category for ${appInfo.label}",
            options = choices.map { category ->
                val mark = if (category == current) "✓  " else ""
                (mark + (category?.title ?: "Automatic")) to { choose(category) }
            },
            focusIndex = choices.indexOf(current),
        )
    }

    private fun showOptionsDialog(
        title: String,
        options: List<Pair<String, () -> Unit>>,
        focusIndex: Int = 0,
        icons: List<Drawable?> = emptyList(),
    ) {
        val dlg = Dialog(this, R.style.Theme_SlateTV_Dialog)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@HomeActivity, R.drawable.bg_dialog_surface)
            setPadding(dp(24), dp(20), dp(24), dp(20))
        }
        root.addView(TextView(this).apply {
            text = title
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(12))
        })

        val rows = options.mapIndexed { index, (label, action) ->
            TextView(this).apply {
                text = label
                icons.getOrNull(index)?.let {
                    setCompoundDrawablesRelative(it, null, null, null)
                    compoundDrawablePadding = dp(12)
                    gravity = Gravity.CENTER_VERTICAL
                }
                textSize = 15f
                setTextColor(Color.WHITE)
                background = ContextCompat.getDrawable(this@HomeActivity, R.drawable.bg_settings_row)
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    contextDialog = null
                    isContextMenuOpen = false
                    dlg.dismiss()
                    resetIdleTimer()
                    action()
                    if (regroupPending && !isContextMenuOpen) regroup()
                }
            }.also(root::addView)
        }

        dlg.setContentView(
            ScrollView(this).apply {
                layoutParams = ViewGroup.LayoutParams(dp(340), ViewGroup.LayoutParams.WRAP_CONTENT)
                addView(root)
            },
        )
        contextDialog = dlg
        isContextMenuOpen = true
        mainHandler.removeCallbacks(enterIdleRunnable)
        dlg.setOnDismissListener {
            // Choosing an option already cleared this; only Back arrives here as the current dialog.
            if (contextDialog !== dlg) return@setOnDismissListener
            contextDialog = null
            isContextMenuOpen = false
            resetIdleTimer()
            if (regroupPending) regroup()
        }
        dlg.show()
        rows.getOrNull(focusIndex)?.requestFocus()
    }

    private fun handleDockReorderKey(event: KeyEvent): Boolean {
        return when (val result = dockReorder.onKey(event.keyCode, event.action, event.repeatCount)) {
            DockReorderController.KeyResult.Ignore -> false
            DockReorderController.KeyResult.Consume -> {
                reorderingPackageName?.let { focusDockPackage(it) }
                true
            }
            is DockReorderController.KeyResult.Moved -> {
                val pkg = reorderingPackageName ?: return true
                val delta = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                app.dockPreferences.movePinnedWithin(pkg, delta, homeRows.packagesInRowOf(pkg))
                val persisted = app.dockPreferences.getPinnedPackages().filter { it in dockReorder.order }
                if (persisted != dockReorder.order) dockReorder.syncOrder(persisted)
                if (!dockReorder.active || reorderingPackageName !in persisted) {
                    exitDockReorderMode()
                } else {
                    publishDockOrder(pkg)
                }
                true
            }
            is DockReorderController.KeyResult.Exit -> {
                exitDockReorderMode()
                true
            }
        }
    }

    private fun enterDockReorderMode(appInfo: AppInfo) {
        if (appInfo.packageName !in app.dockPreferences.getPinnedPackages()) return
        if (!dockReorder.enter(appInfo.packageName, homeRows.packagesInRowOf(appInfo.packageName))) return
        reorderingPackageName = appInfo.packageName
        reorderingLabel = appInfo.label
        homeRows.setReorderingPackage(appInfo.packageName)
        setFocusedLabel(DockReorderController.prompt(appInfo.label))
        mainHandler.removeCallbacks(enterIdleRunnable)
        homeRows.focusPackage(appInfo.packageName)
    }

    private fun exitDockReorderMode() {
        val pkg = reorderingPackageName ?: return
        val label = reorderingLabel
        reorderingPackageName = null
        reorderingLabel = null
        dockReorder.exit()
        if (::homeRows.isInitialized) {
            homeRows.setReorderingPackage(null)
            setFocusedLabel(label.orEmpty())
            focusDockPackage(pkg)
            if (regroupPending) regroup()
        }
        if (::settingsController.isInitialized) resetIdleTimer()
    }

    /**
     * Rebuilds the rows from the persisted pin order and the apps already loaded,
     * then locks focus on [packageName] at its new position.
     */
    private fun publishDockOrder(packageName: String) {
        val byPackage = dockApps.associateBy { it.packageName }
        val updated = app.dockPreferences.getPinnedPackages().mapNotNull { byPackage[it] }
        if (updated.isNotEmpty()) dockApps = updated
        submitRows { homeRows.focusPackage(packageName) }
        reorderingLabel?.let { setFocusedLabel(DockReorderController.prompt(it)) }
    }

    private fun focusDockPackage(packageName: String) = homeRows.focusPackage(packageName)

    private fun enterIdleGalleryMode() {
        if (isIdleGalleryMode || isContextMenuOpen || isWelcomeOpen || reorderingPackageName != null ||
            allAppsController.isVisible || settingsController.isVisible
        ) {
            return
        }
        isIdleGalleryMode = true
        shelfController.clearPendingFocus()
        hudContainer.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        hudContainer.clearFocus()
        hudContainer.animate()
            .alpha(0f)
            .setDuration(420L)
            .withEndAction {
                if (isIdleGalleryMode) {
                    hudContainer.visibility = View.INVISIBLE
                }
            }
            .start()
    }

    private fun exitIdleGalleryMode() {
        if (!isIdleGalleryMode && hudContainer.alpha >= 0.99f && hudContainer.visibility == View.VISIBLE) return
        isIdleGalleryMode = false
        // Re-enabling the HUD lets the framework auto-focus its first focusable; that is not a user choice.
        focusRestorePending = true
        hudContainer.animate().cancel()
        hudContainer.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        if (!allAppsController.isVisible && !settingsController.isVisible) {
            hudContainer.visibility = View.VISIBLE
        }
        hudContainer.animate().alpha(1f).setDuration(180L).start()
        ensureValidFocus()
    }

    private fun resetIdleTimer() {
        mainHandler.removeCallbacks(enterIdleRunnable)
        val idleSec = currentSettings.idleGallerySeconds
        if (idleSec > 0 && !isContextMenuOpen && !isWelcomeOpen && reorderingPackageName == null &&
            !allAppsController.isVisible && !settingsController.isVisible
        ) {
            mainHandler.postDelayed(enterIdleRunnable, idleSec * 1_000L)
        }
    }

    /** Moves focus from the shelf / HA row back down to the dock tile or pill the user last used. */
    private fun restoreDockFocus() {
        shelfController.clearPendingFocus()
        // A render while stopped must not move focus; the next return to home restores it.
        if (!isHomeWindowVisible()) return
        if (!focusDockRow(lastDockRowFocus) && !homeRows.focusTile(0, 0)) {
            btnNextPhoto.requestFocus()
        }
    }

    /** Down from the gear: back to the row the user came up from, else the top-most row left. */
    private fun returnFocusFromGear() {
        val returned = when (val key = lastBelowGearFocus) {
            is HomeFocusKey.ShelfCard, is HomeFocusKey.ShelfAction ->
                shelfController.restoreFocus(key) != ShelfCardFocus.UNAVAILABLE
            is HomeFocusKey.HaTile -> haControls.restoreFocus(key)
            else -> focusDockRow(key)
        }
        if (!returned && !shelfController.requestFocus() && !haControls.requestFocus()) restoreDockFocus()
    }

    /**
     * Updates the wrap_content label under the dock. Focus can land during a layout pass (the dock
     * RecyclerView hands focus to a child in dispatchLayoutStep3); a requestLayout made then is
     * dropped once the ancestors finish laying out, leaving the label at its old width (blank or
     * ellipsized), so re-request it after the pass.
     */
    private fun setFocusedLabel(text: CharSequence) {
        focusedLabelText.text = text
        if (focusedLabelText.isInLayout) focusedLabelText.post { focusedLabelText.requestLayout() }
    }

    /** After an overlay closes: show the HUD and put focus back where the user left it. */
    private fun showHudAndRestoreFocus() {
        // Showing the HUD makes the framework auto-focus its first focusable (the first dock tile);
        // mark the restore pending first so that pick isn't remembered as the user's.
        focusRestorePending = true
        hudContainer.visibility = View.VISIBLE
        ensureValidFocus()
    }

    /** Re-focuses whatever the user last had focused on home (see [attemptHomeFocusRestore]). */
    private fun ensureValidFocus() {
        focusRestorePending = true
        restoreRetries = 0
        attemptHomeFocusRestore()
    }

    /**
     * Focus can only be judged while the window is showing: once stopped the decor view is
     * INVISIBLE, so every view reports !isShown and any "repair" would wrongly move focus.
     */
    private fun isHomeWindowVisible(): Boolean =
        lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && window.decorView.isShown

    private fun isHomeFocusBlocked(): Boolean =
        allAppsController.isVisible || settingsController.isVisible || isIdleGalleryMode

    private fun attemptHomeFocusRestore() {
        if (!focusRestorePending || !isHomeWindowVisible()) return
        val reordering = reorderingPackageName
        if (reordering != null) {
            focusRestorePending = false
            focusDockPackage(reordering)
            return
        }
        if (isHomeFocusBlocked()) return

        val key = rememberedFocus
        val current = currentFocus?.takeIf { it.isShown }?.let(::focusKeyFor)
        if (current != null && (key?.sameItem(current) ?: initialFocusPlaced)) {
            completeHomeFocusRestore(current)
            return
        }
        when (key) {
            is HomeFocusKey.ShelfCard, is HomeFocusKey.ShelfAction -> when (shelfController.restoreFocus(key)) {
                ShelfCardFocus.FOCUSED -> return completeHomeFocusRestore(currentFocus?.let(::focusKeyFor))
                ShelfCardFocus.PENDING -> return // the card focuses after layout; the listener completes
                ShelfCardFocus.UNAVAILABLE -> Unit
            }
            HomeFocusKey.SettingsGear -> if (btnSettings.requestFocus()) {
                return completeHomeFocusRestore(key)
            }
            is HomeFocusKey.HaTile -> if (haControls.restoreFocus(key)) {
                return completeHomeFocusRestore(currentFocus?.let(::focusKeyFor))
            }
            else -> Unit
        }
        // Dock row: the remembered tile/pill itself, otherwise the dock spot the user came from.
        // A missing shelf/HA target keeps the restore pending in case its row is still loading.
        val inDockRow = key == null || key is HomeFocusKey.Dock || key is HomeFocusKey.Pill
        if (focusDockRow(if (inDockRow) key else lastDockRowFocus) && inDockRow) {
            completeHomeFocusRestore(currentFocus?.let(::focusKeyFor))
        }
    }

    private fun completeHomeFocusRestore(focused: HomeFocusKey?) {
        focusRestorePending = false
        initialFocusPlaced = true
        focused?.let(::recordHomeFocus)
    }

    /** Focuses the dock-row target for [key]; false if the dock isn't loaded or laid out yet (a retry is posted). */
    private fun focusDockRow(key: HomeFocusKey?): Boolean {
        if (!dockLoaded) return false
        return when (val target = resolveDockRowTarget(homeRows.apps.map { it.packageName }, key)) {
            is DockRowTarget.Pill -> btnNextPhoto.requestFocus()
            is DockRowTarget.Item -> homeRows.focusFlat(target.index).also { focused ->
                if (!focused) scheduleHomeFocusRetry()
            }
        }
    }

    private fun scheduleHomeFocusRetry() {
        if (restoreRetryPosted || restoreRetries >= MAX_FOCUS_RETRIES) return
        restoreRetryPosted = true
        restoreRetries++
        hudContainer.post {
            restoreRetryPosted = false
            attemptHomeFocusRestore()
        }
    }

    private fun focusKeyFor(view: View): HomeFocusKey? = when (view) {
        btnNextPhoto -> HomeFocusKey.Pill(HomeFocusKey.PILL_NEXT_PHOTO)
        btnSettings -> HomeFocusKey.SettingsGear
        else -> homeRows.locate(view)?.let { (row, index) ->
            homeRows.appAt(row, index)?.let { HomeFocusKey.Dock(it.packageName, homeRows.flatIndex(row, index)) }
        } ?: shelfController.focusKeyFor(view) ?: haControls.focusKeyFor(view)
    }

    /**
     * Global focus listener. Only focus the user drove (a D-pad press just now, home window
     * focused) is remembered: not the framework's default or fallback picks when a focused view
     * is removed, focus moves while stopped or behind a dialog, or our own restore fallbacks.
     */
    private fun onHomeFocusChanged(newFocus: View?) {
        if (newFocus == null) return
        homeRows.onTileFocused(newFocus)
        if (!isHomeWindowVisible() || isHomeFocusBlocked()) return
        val key = focusKeyFor(newFocus) ?: return
        if (focusRestorePending) {
            if (rememberedFocus?.sameItem(key) == true) completeHomeFocusRestore(key)
            return
        }
        if (hasWindowFocus() && SystemClock.uptimeMillis() - lastUserKeyAt < USER_FOCUS_WINDOW_MS) recordHomeFocus(key)
    }

    /** Remembers the currently focused home item, if the user is the one driving focus right now. */
    private fun rememberCurrentHomeFocus() {
        if (focusRestorePending || !hasWindowFocus() || !isHomeWindowVisible() || isHomeFocusBlocked()) return
        currentFocus?.let(::focusKeyFor)?.let(::recordHomeFocus)
    }

    private fun recordHomeFocus(key: HomeFocusKey) {
        rememberedFocus = key
        if (key != HomeFocusKey.SettingsGear) lastBelowGearFocus = key
        if (key is HomeFocusKey.Dock || key is HomeFocusKey.Pill) lastDockRowFocus = key
    }

    private fun updateOfflineIndicator() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val active = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(active)
        val connected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        offlineBadge.visibility = if (connected) View.GONE else View.VISIBLE
    }

    private fun registerSystemObservers() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageChangeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.registerDefaultNetworkCallback(networkCallback)
        }
    }

    private fun unregisterSystemObservers() {
        runCatching { unregisterReceiver(packageChangeReceiver) }
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(networkCallback)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val STATE_FOCUS = "home_focus"
        const val STATE_DOCK_ROW_FOCUS = "home_dock_row_focus"
        const val STATE_BELOW_GEAR_FOCUS = "home_below_gear_focus"
        const val MAX_FOCUS_RETRIES = 5
        const val USER_FOCUS_WINDOW_MS = 1_000L
    }
}
