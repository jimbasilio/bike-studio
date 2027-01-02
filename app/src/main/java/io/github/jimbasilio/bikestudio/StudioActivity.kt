package io.github.jimbasilio.bikestudio

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

private sealed class EditState {
    object None : EditState()
    object Browsing : EditState()
}

class StudioActivity : Activity() {
    private lateinit var prefs: StudioPreferences
    private lateinit var apkInstaller: ApkInstaller
    private val updateExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootPage: LinearLayout? = null
    private var wallpapers: WallpaperPicker? = null
    private var resetDefaultsBtn: TextView? = null
    private var activityResumed = false
    // The finish is known immediately, even while the saved scene is still decoding.
    private var glassLayer = HomeGlass(null)
    internal val glass: HomeGlass? get() = glassLayer.takeIf { wallpapers?.selected?.glass == true }
    // Larger display scales leave less room above the riding overlay. Keep its clearance intact.
    private val compactHome get() = resources.configuration.screenHeightDp < 600
    private var headerSlot: FrameLayout? = null
    private var normalHeader: LinearLayout? = null
    private var editHeader: LinearLayout? = null
    private var footerSlot: FrameLayout? = null
    private var normalFooter: LinearLayout? = null
    private var editFooter: LinearLayout? = null

    private var flywheel: FlywheelView? = null
    private var healthPill: TextView? = null
    private var updatesPill: TextView? = null
    private var headphonesPill: TextView? = null
    private var musicUi: MusicUi? = null
    private var heroContainer: FrameLayout? = null
    private var shelfContainer: LinearLayout? = null
    private var versionLabel: TextView? = null
    private var undoBar: LinearLayout? = null
    private var undoMessage: TextView? = null
    private var undoPreviousConfig: HomeConfig? = null
    private var undoPreviousHeroPackage: String? = null
    private var undoRestoreHero: Boolean = false
    private var undoHadCustomConfig: Boolean = false
    private val hideUndoRunnable = Runnable { dismissUndoBar() }

    private var editState: EditState = EditState.None
    private var draftConfig: HomeConfig? = null
    private var draftHeroPackage: String? = null

    private var installedApps: List<InstalledApp> = emptyList()
    private var healthReport: BikeHealthReport? = null
    private var updateStatuses: List<AppUpdateStatus> = emptyList()
    private var checkingUpdates = false
    private var updateDialog: UpdateDialogController? = null
    private var getAppsDialog: GetAppsDialogController? = null
    private var fetchingInstallPackage: String? = null
    private var getAppsLookupError: String? = null
    private var pendingAuroraTarget: Pair<String, String>? = null
    private var pendingAuroraForMusic: Boolean = false
    private var pendingAuroraPaid: Boolean = false
    private var allAppsOverlay: StudioDialogs.AllAppsHandle? = null
    private var telemetryConsentDialog: android.app.Dialog? = null
    private var reopenRestoreOnResume = false
    private var audioRegistered = false
    private var pkgReceiverRegistered = false
    private var installReceiverRegistered = false

    private val audioWatch = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = updateHeadphones()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = updateHeadphones()
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshState()
            refreshCachedUpdates()
        }
    }

    private val installResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent != null) {
                apkInstaller.handleInstallBroadcast(this@StudioActivity, intent)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = StudioPreferences(this)
        apkInstaller = ApkInstaller(
            context = this,
            prefs = prefs,
            onStateChanged = { progress ->
                when (progress) {
                    is InstallProgress.Succeeded -> {
                        StudioAnalytics.trackAppInstall(
                            this,
                            progress.packageName,
                            isUpdate = progress.isUpdate,
                            result = "succeeded",
                        )
                        refreshState()
                        refreshCachedUpdates()
                        if (progress.packageName == AppCatalog.PKG_AURORA) {
                            val pending = pendingAuroraTarget
                            val forMusic = pendingAuroraForMusic
                            val paidApp = pendingAuroraPaid
                            if (pending != null) {
                                pendingAuroraTarget = null
                                pendingAuroraForMusic = false
                                pendingAuroraPaid = false
                                getAppsDialog?.dialog?.dismiss()
                                openPackageInAurora(pending.first, pending.second, forMusic, paidApp)
                            }
                        }
                    }
                    is InstallProgress.Failed -> {
                        StudioAnalytics.trackAppInstall(
                            this,
                            progress.packageName,
                            isUpdate = progress.isUpdate,
                            result = if (progress.cancelled) "cancelled" else "failed",
                        )
                    }
                    else -> {}
                }
                renderUpdatesUi()
                musicUi?.installChanged()
            },
            onBatchComplete = {
                refreshState()
                refreshCachedUpdates()
                renderUpdatesUi()
            },
        )
        registerInstallReceiver()

        window.statusBarColor = StudioTheme.BG_BOT
        window.navigationBarColor = StudioTheme.BG_BOT

        if (prefs.recordLaunchAndCheckSafeMode()) {
            renderSafeMode()
            StudioAnalytics.trackSafeModeEntered(this, "crash_loop")
            return
        }

        try {
            buildMainLayout()
            refreshState()
            refreshCachedUpdates()
            prefs.markLaunchHealthy()
            StudioAnalytics.init(this)
            if (!SelfUpdateReceiver.isFreshPendingSelfUpdate(
                    prefs.pendingSelfUpdateNonce,
                    prefs.pendingSelfUpdateTimestampMs,
                    System.currentTimeMillis(),
                )
            ) {
                UpdateApkProvider.cleanupStagedSelfUpdates(this)
            }
            handleSelfInstallIntent(intent, fromColdStart = true)
        } catch (ex: Exception) {
            renderSafeMode(ex.message)
            StudioAnalytics.trackSafeModeEntered(this, "startup_error")
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSelfInstallIntent(intent, fromColdStart = false)
    }

    private fun handleSelfInstallIntent(intent: Intent?, fromColdStart: Boolean) {
        if (intent == null || !ApkInstaller.isSelfInstallResultIntent(intent)) return
        val copy = Intent(intent)
        ApkInstaller.clearSelfInstallResultExtras(intent)
        if (fromColdStart) {
            val receivedNonce = copy.getStringExtra(ApkInstaller.EXTRA_SELF_UPDATE_NONCE)
            val receivedSessionId = copy.getIntExtra(
                PackageInstaller.EXTRA_SESSION_ID,
                PackageInstaller.SessionInfo.INVALID_ID,
            )
            if (!ApkInstaller.isValidSelfUpdateColdStart(
                    expectedNonce = prefs.pendingSelfUpdateNonce,
                    receivedNonce = receivedNonce,
                    expectedSessionId = prefs.pendingSelfUpdateSessionId,
                    receivedSessionId = receivedSessionId,
                )
            ) {
                return
            }
            val status = copy.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                @Suppress("DEPRECATION")
                val confirmIntent = copy.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirmIntent != null) {
                    ApkInstaller.stripGrantUriFlags(confirmIntent)
                    try {
                        startActivity(confirmIntent)
                    } catch (_: Exception) {
                        prefs.clearPendingSelfUpdate()
                    }
                } else {
                    prefs.clearPendingSelfUpdate()
                }
                return
            }
            prefs.clearPendingSelfUpdate()
            val targetPkg = copy.getStringExtra(ApkInstaller.EXTRA_TARGET_PACKAGE)
            val version = copy.getStringExtra(ApkInstaller.EXTRA_TARGET_VERSION)
            ApkInstaller.formatSelfUpdateToast(status, targetPkg, packageName, version)?.let { msg ->
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
            return
        }
        apkInstaller.handleInstallBroadcast(this, copy)
    }

    override fun onStart() {
        super.onStart()
        musicUi?.player?.start()
    }

    override fun onStop() {
        musicUi?.player?.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        flywheel?.setAnimating(editState == EditState.None && wallpapers?.selected?.flywheel != false)
        if (!audioRegistered) {
            getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(audioWatch, null)
            audioRegistered = true
        }
        if (!pkgReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            registerReceiver(packageReceiver, filter)
            pkgReceiverRegistered = true
        }
        SelfUpdateReceiver.cancelUpdateNotification(this)
        val completedSelfVersion = prefs.consumeCompletedSelfUpdateVersion()
        if (completedSelfVersion != null) {
            UpdateApkProvider.cleanupStagedSelfUpdates(this)
            Toast.makeText(this, SelfUpdateReceiver.formatNotificationTitle(completedSelfVersion), Toast.LENGTH_LONG).show()
            StudioAnalytics.trackAppInstall(this, packageName, isUpdate = true, result = "succeeded")
        }
        if (apkInstaller.clearSelfUpdateHandoffOnResume()) {
            UpdateApkProvider.cleanupStagedSelfUpdates(this)
        }
        refreshState()
        updateHeadphones()
        musicUi?.player?.refresh()
        refreshCachedUpdates()
        maybeAutoCheckUpdates()
        renderUpdatesUi()
        reportSessionStartIfReady()
        if (reopenRestoreOnResume) {
            reopenRestoreOnResume = false
            healthReport?.let { openBikeHealth(it, focusReturnToStock = true) }
        } else if (!maybeShowTelemetryConsent()) {
            musicUi?.maybeOfferSetup()
        }
    }

    override fun onPause() {
        activityResumed = false
        flywheel?.setAnimating(false)
        if (audioRegistered) {
            getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(audioWatch)
            audioRegistered = false
        }
        if (pkgReceiverRegistered) {
            unregisterReceiver(packageReceiver)
            pkgReceiverRegistered = false
        }
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            HomePhoto.clearCache()
        }
    }

    override fun onDestroy() {
        wallpapers?.close()
        musicUi?.close()
        mainHandler.removeCallbacks(hideUndoRunnable)
        if (installReceiverRegistered) {
            unregisterReceiver(installResultReceiver)
            installReceiverRegistered = false
        }
        updateDialog?.dialog?.dismiss()
        updateDialog = null
        getAppsDialog?.dialog?.dismiss()
        getAppsDialog = null
        telemetryConsentDialog?.dismiss()
        telemetryConsentDialog = null
        allAppsOverlay?.dismiss(false)
        allAppsOverlay = null
        apkInstaller.shutdown()
        updateExecutor.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (allAppsOverlay?.isOpen() == true) {
            allAppsOverlay?.dismiss(true)
            return
        }
        when (editState) {
            is EditState.Browsing -> exitCustomize(save = false)
            is EditState.None -> {
                // Stay on the HOME launcher when Back is pressed.
            }
        }
    }

    private fun buildMainLayout() {
        val side = StudioTheme.dp(this, if (compactHome) 24 else 52)
        val page = StudioTheme.column(this).apply {
            setPadding(
                side,
                StudioTheme.dp(this@StudioActivity, if (compactHome) 14 else 26),
                side,
                StudioTheme.dp(this@StudioActivity, StudioTheme.BOTTOM_HUD_CLEARANCE_DP),
            )
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(StudioTheme.BG_TOP, StudioTheme.BG_MID, StudioTheme.BG_BOT),
            )
        }
        rootPage = page

        // Top hardware / status header (swaps cleanly to Customize toolbar in edit mode)
        val header = StudioTheme.row(this)
        val brand = StudioTheme.label(this, "BIKE STUDIO", 20f, StudioTheme.LAVENDER, bold = true).apply {
            letterSpacing = 0.19f
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(brand, LinearLayout.LayoutParams(-2, StudioTheme.dp(this, 56)))
        musicUi = MusicUi(this, prefs, { installedApps }, apkInstaller, ::handleGetMusicApp, ::installMusicApp) { app ->
            val intent = AppCatalog.launchIntent(packageManager, app)
            if (intent != null) openIntent(intent, app.label)
            else Toast.makeText(this, "${app.label} couldn't open", Toast.LENGTH_SHORT).show()
        }.also { it.attach(header) }

        headphonesPill = headerPill("Headphones", StudioTheme.WHITE) {
            openIntent(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "Bluetooth settings",
            )
        }
        // A long Bluetooth name shouldn't crowd out Music.
        headphonesPill?.maxWidth = StudioTheme.dp(this, 200)
        header.addView(
            headphonesPill,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 56)).apply {
                rightMargin = StudioTheme.dp(this@StudioActivity, 12)
            },
        )

        updatesPill = headerPill("Updates", StudioTheme.WHITE) {
            openUpdatesDialog()
        }
        header.addView(
            updatesPill,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 56)).apply {
                rightMargin = StudioTheme.dp(this@StudioActivity, 12)
            },
        )

        healthPill = headerPill("Bike Status", StudioTheme.MUTED) {
            healthReport?.let { openBikeHealth(it, focusReturnToStock = false) }
        }
        header.addView(
            healthPill,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 56)).apply {
                rightMargin = StudioTheme.dp(this@StudioActivity, 20)
            },
        )

        val clock = TextClock(this).apply {
            setTextColor(StudioTheme.MUTED)
            textSize = 19f
            gravity = Gravity.CENTER_VERTICAL
            format12Hour = if (compactHome) "h:mm a" else "EEE, MMM d  ·  h:mm a"
            format24Hour = if (compactHome) "HH:mm" else "EEE, MMM d  ·  HH:mm"
        }
        header.addView(clock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 56)))
        normalHeader = header

        val editHdr = StudioTheme.row(this).apply { visibility = View.GONE }
        editHeader = editHdr

        val hdrSlot = FrameLayout(this).apply {
            addView(header, FrameLayout.LayoutParams(-1, -2))
            addView(editHdr, FrameLayout.LayoutParams(-1, -2))
        }
        headerSlot = hdrSlot
        page.addView(hdrSlot)

        // Main two-zone grid: Left Ride Hero (~60%) + Right Pinned App Shelf (~40%)
        val grid = StudioTheme.row(this).apply {
            gravity = Gravity.FILL_VERTICAL
        }
        heroContainer = FrameLayout(this).apply {
            background = StudioTheme.surface(this@StudioActivity, StudioTheme.HERO_TOP, StudioTheme.HERO_BOT, StudioTheme.PURPLE, 30)
            clipToOutline = true
        }
        grid.addView(heroContainer, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.48f))

        shelfContainer = StudioTheme.column(this)
        grid.addView(
            shelfContainer,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                leftMargin = StudioTheme.dp(this@StudioActivity, 20)
            },
        )

        page.addView(
            grid,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = StudioTheme.dp(this@StudioActivity, if (compactHome) 10 else 18)
                bottomMargin = topMargin
            },
        )

        // Clean bottom footer above HUD safe zone (swaps to contextual edit bar in Customize mode)
        val footer = StudioTheme.row(this)

        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
        val isDebuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val versionText = when {
            versionName.isEmpty() -> "Bike Studio"
            isDebuggable -> "Bike Studio v$versionName-debug"
            else -> "Bike Studio v$versionName"
        }
        val leftSlot = FrameLayout(this)
        val verLabel = StudioTheme.label(this, versionText, 16f, StudioTheme.VERSION_LABEL, singleLine = true).apply {
            isClickable = false
            isFocusable = false
        }
        versionLabel = verLabel
        leftSlot.addView(
            verLabel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.CENTER_VERTICAL,
            ),
        )

        undoBar = StudioTheme.row(this).apply {
            visibility = View.INVISIBLE
            alpha = 0f
            background = StudioTheme.surface(
                this@StudioActivity,
                StudioTheme.HERO_TOP,
                StudioTheme.CARD_BOT,
                StudioTheme.YELLOW,
                16,
                strokeDp = 2,
            )
            setPadding(StudioTheme.dp(this@StudioActivity, 18), 0, StudioTheme.dp(this@StudioActivity, 10), 0)
        }
        undoMessage = StudioTheme.label(this, "", 16f, StudioTheme.WHITE, singleLine = true)
        undoBar?.addView(
            undoMessage,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = StudioTheme.dp(this@StudioActivity, 14)
            },
        )
        val undoBtn = StudioTheme.label(this, "Undo", 16f, StudioTheme.INK, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(this@StudioActivity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 12)
            setPadding(StudioTheme.dp(this@StudioActivity, 16), 0, StudioTheme.dp(this@StudioActivity, 16), 0)
            StudioTheme.bindTouch(this@StudioActivity, this, 12) {
                val prev = undoPreviousConfig
                if (prev != null) {
                    if (undoRestoreHero) {
                        prefs.primaryHeroPackage = undoPreviousHeroPackage
                    }
                    if (undoHadCustomConfig) {
                        prefs.saveHomeConfig(prev)
                    } else {
                        prefs.clearCustomHomeConfig()
                    }
                    dismissUndoBar()
                    refreshState()
                }
            }
        }
        undoBar?.addView(undoBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 36)))
        leftSlot.addView(
            undoBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                StudioTheme.dp(this, 50),
                Gravity.START or Gravity.CENTER_VERTICAL,
            ),
        )
        footer.addView(
            leftSlot,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 50)),
        )
        footer.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val customize = footerTool("Customize", subtle = true) { enterCustomize() }
        footer.addView(customize)
        normalFooter = footer

        val editFtr = StudioTheme.row(this).apply { visibility = View.GONE }
        editFooter = editFtr

        val ftrSlot = FrameLayout(this).apply {
            addView(footer, FrameLayout.LayoutParams(-1, -2))
            addView(editFtr, FrameLayout.LayoutParams(-1, -2))
        }
        footerSlot = ftrSlot
        page.addView(ftrSlot)

        setContentView(page)
        val classic = page.background
        val classicHeadphones = headphonesPill?.background
        val classicCustomize = customize.background
        wallpapers?.close()
        wallpapers = WallpaperPicker(page) { appearance, image ->
            glassLayer = HomeGlass(image)
            page.background = image?.wallpaper() ?: classic
            allAppsOverlay?.refreshWallpaper()
            brand.setTextColor(if (image != null) StudioTheme.WHITE else StudioTheme.LAVENDER)
            clock.setTextColor(if (image != null) StudioTheme.WHITE else StudioTheme.MUTED)
            verLabel.setTextColor(if (image != null) StudioTheme.WHITE else StudioTheme.VERSION_LABEL)
            customize.setTextColor(homeText(StudioTheme.MUTED))
            customize.background = if (appearance.glass) StudioTheme.glassTool(this, 14) else classicCustomize
            headphonesPill?.background = if (appearance.glass) StudioTheme.glassTool(this, 14) else classicHeadphones
            musicUi?.setGlass(appearance.glass)
            renderUpdatesUi()
            healthReport?.let { renderHome(it) }
        }
        wallpapers?.select(prefs.homeAppearance)
    }

    private fun refreshState() {
        val previousApps = installedApps
        installedApps = AppCatalog.discoverInstalled(this)
        prefs.migrateStreamPins(installedApps, packageManager)
        // OpenPelo can enable or disable aliases while the All Apps grid is visible.
        if (allAppsOverlay?.isOpen() == true &&
            previousApps.map { it.launchKey } != installedApps.map { it.launchKey }
        ) {
            allAppsOverlay?.dismiss(animated = false)
            openAllApps()
        }
        musicUi?.appsChanged()
        val report = BikeHealth.inspect(this, prefs)
        healthReport = report
        renderHome(report)
    }

    private fun renderHome(report: BikeHealthReport) {
        val (pillText, pillAccent) = BikeHealth.topBarStatus(report)
        healthPill?.apply {
            text = pillText
            setTextColor(pillAccent)
            setLabelIcon(R.drawable.ic_status_dot)
            background = if (glass != null) StudioTheme.glassTool(this@StudioActivity, 14, pillAccent)
            else StudioTheme.surface(
                this@StudioActivity,
                StudioTheme.TOOL_TOP,
                StudioTheme.TOOL_BOT,
                pillAccent,
                14,
            )
        }

        if (editState == EditState.None) {
            rebuildHero(report)
            rebuildShelf()
        } else {
            renderCustomizeUi(animate = false)
        }
    }

    private fun enterCustomize() {
        dismissUndoBar(animated = false)
        draftHeroPackage = prefs.primaryHeroPackage
        draftConfig = currentHomeConfig(draftHeroPackage)
        editState = EditState.Browsing
        renderCustomizeUi(animate = true)
    }

    private fun exitCustomize(save: Boolean) {
        if (save) {
            // Picking a wallpaper alone must leave automatically selected favorites automatic.
            if (draftHeroPackage != prefs.primaryHeroPackage || draftConfig != currentHomeConfig()) {
                prefs.primaryHeroPackage = draftHeroPackage
                draftConfig?.let { prefs.saveHomeConfig(it) }
            }
            wallpapers?.let { prefs.homeAppearance = it.selected }
        } else {
            wallpapers?.select(prefs.homeAppearance)
        }
        draftConfig = null
        draftHeroPackage = null
        editState = EditState.None
        rootPage?.let { TransitionManager.beginDelayedTransition(it) }
        normalHeader?.visibility = View.VISIBLE
        editHeader?.visibility = View.GONE
        normalFooter?.visibility = View.VISIBLE
        editFooter?.visibility = View.GONE
        heroContainer?.alpha = 1f
        healthReport?.let { rebuildHero(it) }
        rebuildShelf()
    }

    private fun renderCustomizeUi(animate: Boolean) {
        val config = draftConfig ?: currentHomeConfig(draftHeroPackage).also { draftConfig = it }
        if (animate) {
            rootPage?.let { TransitionManager.beginDelayedTransition(it) }
        }
        normalHeader?.visibility = View.GONE
        editHeader?.visibility = View.VISIBLE
        normalFooter?.visibility = View.GONE
        editFooter?.visibility = View.VISIBLE

        rebuildEditHeader(config)
        healthReport?.let { rebuildHero(it, editing = true) }
        rebuildEditShelf(config)
        rebuildEditFooter()
    }

    private fun rebuildEditHeader(config: HomeConfig) {
        val bar = editHeader ?: return
        bar.removeAllViews()

        val titleCol = StudioTheme.column(this)
        titleCol.addView(StudioTheme.label(this, "Customize Home", 22f, StudioTheme.WHITE, bold = true))
        titleCol.addView(
            StudioTheme.label(
                this,
                getString(R.string.home_customize_hint),
                14f,
                if (wallpapers?.selected?.wallpaper == HomeWallpaper.CLASSIC) StudioTheme.MUTED else StudioTheme.WHITE,
                singleLine = true,
            ),
        )
        bar.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        // Explicit 3-app (2x2) vs 5-app (2x3) layout switcher — zero magic reflow
        val layoutRow = StudioTheme.row(this).apply {
            background = StudioTheme.surface(this@StudioActivity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 14)
            setPadding(StudioTheme.dp(this@StudioActivity, 4), StudioTheme.dp(this@StudioActivity, 4), StudioTheme.dp(this@StudioActivity, 4), StudioTheme.dp(this@StudioActivity, 4))
        }
        for (layout in HomeLayout.values()) {
            val active = config.layout == layout
            val seg = StudioTheme.label(
                this,
                layout.label,
                15f,
                if (active) StudioTheme.INK else StudioTheme.SUBTITLE,
                bold = true,
            ).apply {
                setLabelIcon(if (layout == HomeLayout.THREE_APPS) R.drawable.ic_grid else R.drawable.ic_grid_six)
                gravity = Gravity.CENTER
                background = if (active) {
                    StudioTheme.surface(this@StudioActivity, StudioTheme.LAVENDER, StudioTheme.LAVENDER, StudioTheme.LAVENDER, 10)
                } else {
                    null
                }
                setPadding(StudioTheme.dp(this@StudioActivity, 16), 0, StudioTheme.dp(this@StudioActivity, 16), 0)
            }
            StudioTheme.bindTouch(this, seg, 10) {
                if (config.layout != layout) {
                    draftConfig = config.copy(layout = layout)
                    editState = EditState.Browsing
                    renderCustomizeUi(animate = true)
                }
            }
            layoutRow.addView(seg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 38)))
        }
        bar.addView(
            layoutRow,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 46)).apply {
                rightMargin = StudioTheme.dp(this@StudioActivity, 16)
            },
        )

        val cancelBtn = headerPill("Cancel", StudioTheme.SUBTITLE) { exitCustomize(save = false) }
        bar.addView(
            cancelBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 46)).apply {
                rightMargin = StudioTheme.dp(this@StudioActivity, 10)
            },
        )

        val saveBtn = StudioTheme.label(this, "Save", 17f, StudioTheme.INK, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(this@StudioActivity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 14)
            setPadding(StudioTheme.dp(this@StudioActivity, 24), 0, StudioTheme.dp(this@StudioActivity, 24), 0)
        }
        StudioTheme.bindTouch(this, saveBtn, 14) { exitCustomize(save = true) }
        bar.addView(saveBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 46)))
    }

    private fun rebuildEditShelf(config: HomeConfig) {
        val shelf = shelfContainer ?: return
        shelf.removeAllViews()

        val byKey = installedApps.associateBy { it.launchKey }
        val compactGrid = config.layout == HomeLayout.THREE_APPS
        val cells = mutableListOf<View>()

        config.visibleSlots().forEachIndexed { slotIdx, key ->
            val app = key?.let { byKey[it] }
            cells.add(editableSlotTile(slotIdx, app, large = compactGrid, config = config))
        }
        cells.add(allAppsTile(large = compactGrid, lockedForEdit = true))

        val rows = cells.chunked(2)
        rows.forEachIndexed { rIdx, pair ->
            val row = StudioTheme.row(this)
            pair.forEachIndexed { cIdx, tile ->
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (cIdx > 0) leftMargin = StudioTheme.dp(this@StudioActivity, 16)
                }
                row.addView(tile, lp)
            }
            val rowLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                if (rIdx < rows.lastIndex) bottomMargin = StudioTheme.dp(this@StudioActivity, 16)
            }
            shelf.addView(row, rowLp)
        }
    }

    private fun editableSlotTile(
        slotIdx: Int,
        app: InstalledApp?,
        large: Boolean,
        config: HomeConfig,
    ): FrameLayout {
        val wrapper = FrameLayout(this)

        if (app == null) {
            val emptyCard = StudioTheme.column(this).apply {
                gravity = Gravity.CENTER
                background = glass?.card(this, 24) ?: StudioTheme.dashedSurface(
                    this@StudioActivity,
                    StudioTheme.TOOL_TOP,
                    StudioTheme.TOOL_BOT,
                    StudioTheme.PURPLE,
                    24,
                    strokeDp = 2,
                )
                addView(addAppLabel(if (large) 20f else 18f, homeText(StudioTheme.LAVENDER)))
            }
            wrapper.addView(emptyCard, FrameLayout.LayoutParams(-1, -1))
        } else {
            val content = buildAppTileVisual(app, large)
            wrapper.addView(content, FrameLayout.LayoutParams(-1, -1))

            val badge = StudioTheme.icon(this, R.drawable.ic_edit, StudioTheme.LAVENDER).apply {
                background = StudioTheme.surface(this@StudioActivity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.CARD_STROKE, 10)
            }
            wrapper.addView(
                badge,
                FrameLayout.LayoutParams(StudioTheme.dp(this, 30), StudioTheme.dp(this, 30), Gravity.TOP or Gravity.END).apply {
                    topMargin = StudioTheme.dp(this@StudioActivity, 12)
                    rightMargin = StudioTheme.dp(this@StudioActivity, 12)
                },
            )
        }

        val onEditTileTap: () -> Unit = {
            openSlotPickerForCustomize(slotIdx, app, config)
        }
        StudioTheme.bindTouch(this, wrapper, 24, onEditTileTap)
        StudioTheme.bindLongPress(wrapper, "Edit tile", onEditTileTap)
        return wrapper
    }

    private fun rebuildEditFooter() {
        val bar = editFooter ?: return
        if (wallpapers?.isAttachedTo(bar) != true) {
            bar.removeAllViews()
            wallpapers?.addTo(bar)
            val reset = footerTool("Reset to defaults", subtle = true) {
                draftHeroPackage = null
                val autoHero = activeHeroPackage(null)
                draftConfig = HomeConfig.fromOrdered(
                    AppCatalog.defaultPinned(installedApps, heroPackage = autoHero),
                    HomeLayout.THREE_APPS,
                )
                wallpapers?.select(HomeAppearance())
                renderCustomizeUi(animate = true)
            }
            resetDefaultsBtn = reset
            bar.addView(reset)
        } else {
            wallpapers?.syncControls()
        }
        resetDefaultsBtn?.apply {
            setTextColor(homeText(StudioTheme.MUTED))
            background = if (glass != null) StudioTheme.glassTool(this@StudioActivity, 14)
            else StudioTheme.surface(
                this@StudioActivity,
                StudioTheme.BG_BOT,
                StudioTheme.BG_BOT,
                StudioTheme.TOOL_STROKE,
                14,
            )
        }
    }

    private fun resolveActiveHero(heroPref: String? = prefs.primaryHeroPackage): HeroResolution =
        AppCatalog.resolveHero(
            preferredHeroPackage = heroPref,
            preferredOpenRide = prefs.preferredOpenRide,
            installed = installedApps,
            apiLevel = Build.VERSION.SDK_INT,
        )

    private fun activeHeroPackage(heroPref: String? = prefs.primaryHeroPackage): String? =
        (resolveActiveHero(heroPref) as? HeroResolution.Resolved)?.app?.launchKey

    private fun applyHeroToConfig(selectedPkg: String?, config: HomeConfig): HomeConfig {
        val newResolvedPkg = activeHeroPackage(selectedPkg)
        val excluded = AppCatalog.heroExcludedPackages(newResolvedPkg)
        if (excluded.isEmpty()) return config
        val cleanedSlots = config.slots.map { slotPkg -> if (slotPkg in excluded) null else slotPkg }
        return config.copy(slots = cleanedSlots)
    }

    private fun openSlotPickerForCustomize(slotIdx: Int, currentApp: InstalledApp?, config: HomeConfig) {
        val heroPkg = activeHeroPackage(draftHeroPackage)
        val candidates = AppCatalog.shelfCandidates(
            installedApps,
            excludePackages = emptySet(),
            heroPackage = heroPkg,
        )
        val onHome = config.visibleSlots().filterNotNull().toSet()
        val title = if (currentApp != null) "Change ${currentApp.label}" else "Add an app"
        StudioDialogs.showSlotAppPicker(
            activity = this,
            title = title,
            subtitle = "Choose an app for this spot. Picking an app already on Home swaps their spots.",
            candidates = candidates,
            currentPackage = currentApp?.launchKey,
            onHomePackages = onHome,
            showRemove = currentApp != null,
            onPick = { picked ->
                draftConfig = config.assignSlot(slotIdx, picked.launchKey)
                renderCustomizeUi(animate = true)
            },
            onRemove = {
                draftConfig = config.withSlot(slotIdx, null)
                renderCustomizeUi(animate = true)
            },
        )
    }

    private fun openHeroPickerForCustomize(config: HomeConfig) {
        StudioDialogs.showHeroPicker(
            activity = this,
            candidates = AppCatalog.primaryHeroCandidates(installedApps),
            selectedHeroPackage = draftHeroPackage,
        ) { selectedPkg ->
            draftHeroPackage = selectedPkg
            draftConfig = applyHeroToConfig(selectedPkg, config)
            renderCustomizeUi(animate = true)
        }
    }

    private fun openSlotPickerForHome(currentApp: InstalledApp?, slotIdx: Int) {
        val current = currentHomeConfig()
        val heroPkg = activeHeroPackage()
        val candidates = AppCatalog.shelfCandidates(
            installedApps,
            excludePackages = emptySet(),
            heroPackage = heroPkg,
        )
        val onHome = current.visibleSlots().filterNotNull().toSet()
        val title = if (currentApp != null) "Change ${currentApp.label}" else "Add an app"
        StudioDialogs.showSlotAppPicker(
            activity = this,
            title = title,
            subtitle = "Choose an app for this spot. Picking an app already on Home swaps their spots.",
            candidates = candidates,
            currentPackage = currentApp?.launchKey,
            onHomePackages = onHome,
            showRemove = currentApp != null,
            onPick = { picked ->
                val hadCustom = prefs.hasCustomHomeConfig()
                val wasOnHome = picked.launchKey in onHome
                prefs.saveHomeConfig(current.assignSlot(slotIdx, picked.launchKey))
                val msg = when {
                    currentApp == null -> "Added ${picked.label} to Home"
                    wasOnHome -> "Swapped ${currentApp.label} and ${picked.label}"
                    else -> "Replaced ${currentApp.label} with ${picked.label}"
                }
                showUndoBar(msg, previousConfig = current, hadCustomConfig = hadCustom)
                refreshState()
            },
            onRemove = {
                if (currentApp != null) {
                    val hadCustom = prefs.hasCustomHomeConfig()
                    prefs.saveHomeConfig(current.withSlot(slotIdx, null))
                    showUndoBar("Removed ${currentApp.label} from Home", previousConfig = current, hadCustomConfig = hadCustom)
                    refreshState()
                }
            },
        )
    }

    private fun openHeroPickerForHome() {
        val current = currentHomeConfig()
        val previousHero = prefs.primaryHeroPackage
        val hadCustom = prefs.hasCustomHomeConfig()
        StudioDialogs.showHeroPicker(
            activity = this,
            candidates = AppCatalog.primaryHeroCandidates(installedApps),
            selectedHeroPackage = previousHero,
        ) { selectedPkg ->
            if (selectedPkg == previousHero) return@showHeroPicker
            prefs.primaryHeroPackage = selectedPkg
            val nextConfig = applyHeroToConfig(selectedPkg, current)
            if (nextConfig != current) {
                prefs.saveHomeConfig(nextConfig)
            }
            val label = if (selectedPkg == null) {
                "Automatic"
            } else {
                installedApps.firstOrNull { it.launchKey == selectedPkg }?.label ?: "new app"
            }
            showUndoBar(
                "Main card set to $label",
                previousConfig = current,
                hadCustomConfig = hadCustom,
                previousHeroPackage = previousHero,
                restoreHero = true,
            )
            refreshState()
        }
    }

    private fun rebuildHero(
        report: BikeHealthReport,
        editing: Boolean = false,
        heroSelected: Boolean = false,
    ) {
        val hero = heroContainer ?: return
        hero.removeAllViews()
        hero.alpha = if (editing && !heroSelected) 0.92f else 1f
        hero.background = glass?.card(hero, 30, clear = true) ?: StudioTheme.surface(
            this,
            StudioTheme.HERO_TOP,
            StudioTheme.HERO_BOT,
            if (heroSelected) StudioTheme.YELLOW else StudioTheme.PURPLE,
            30,
            strokeDp = if (heroSelected) 2 else 1,
        )
        if (wallpapers?.selected?.flywheel != false) {
            val wheel = flywheel ?: FlywheelView(this).also { flywheel = it }
            (wheel.parent as? ViewGroup)?.removeView(wheel)
            wheel.setContentAlpha(if (glass != null) 0.72f else 1f)
            wheel.setAnimating(activityResumed && !editing)
            hero.addView(wheel, FrameLayout.LayoutParams(-1, -1))
        } else {
            flywheel?.setAnimating(false)
        }

        val content = StudioTheme.column(this).apply {
            gravity = Gravity.BOTTOM
            setPadding(
                StudioTheme.dp(this@StudioActivity, if (compactHome) 24 else 36),
                StudioTheme.dp(this@StudioActivity, if (compactHome) 12 else 30),
                StudioTheme.dp(this@StudioActivity, if (compactHome) 24 else 36),
                StudioTheme.dp(this@StudioActivity, if (compactHome) 16 else 34),
            )
        }

        val resolution = resolveActiveHero(if (editing) draftHeroPackage else prefs.primaryHeroPackage)

        val headingRow = StudioTheme.row(this)
        when (resolution) {
            is HeroResolution.Resolved -> {
                val app = resolution.app
                val iconDrawable = app.icon ?: try {
                    packageManager.getApplicationIcon(app.packageName)
                } catch (_: Exception) {
                    null
                }
                if (iconDrawable != null) {
                    headingRow.addView(
                        ImageView(this).apply {
                            setImageDrawable(iconDrawable)
                            if (glass != null) StudioTheme.frameIcon(this)
                        },
                        LinearLayout.LayoutParams(StudioTheme.dp(this, 50), StudioTheme.dp(this, 50)).apply {
                            rightMargin = StudioTheme.dp(this@StudioActivity, 14)
                        },
                    )
                }
                val titleSize = when {
                    compactHome -> 38f
                    app.label.length > 11 -> 52f
                    else -> 62f
                }
                headingRow.addView(StudioTheme.label(this, app.label, titleSize, StudioTheme.WHITE, bold = true, singleLine = true))
                if (resolution.isOpenRideBeta) {
                    val betaBadge = StudioTheme.label(this, "BETA", 15f, StudioTheme.LAVENDER, bold = true).apply {
                        gravity = Gravity.CENTER
                        letterSpacing = 0.12f
                        background = StudioTheme.surface(
                            this@StudioActivity,
                            StudioTheme.TOOL_TOP,
                            StudioTheme.TOOL_BOT,
                            StudioTheme.LAVENDER,
                            10,
                        )
                        setPadding(
                            StudioTheme.dp(this@StudioActivity, 12),
                            StudioTheme.dp(this@StudioActivity, 5),
                            StudioTheme.dp(this@StudioActivity, 12),
                            StudioTheme.dp(this@StudioActivity, 5),
                        )
                    }
                    headingRow.addView(
                        betaBadge,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            leftMargin = StudioTheme.dp(this@StudioActivity, 14)
                            gravity = Gravity.CENTER_VERTICAL
                        },
                    )
                }
                content.addView(headingRow)
                content.addView(StudioTheme.label(this, resolution.subtitle, if (compactHome) 17f else 22f, homeText(StudioTheme.SUBTITLE)))

                val actions = StudioTheme.row(this).apply {
                    setPadding(0, StudioTheme.dp(this@StudioActivity, if (compactHome) 10 else 26), 0, 0)
                }
                val cta = StudioTheme.label(this, resolution.ctaLabel, 21f, StudioTheme.INK, bold = true).apply {
                    setLabelIcon(R.drawable.ic_arrow_right, atEnd = true)
                    gravity = Gravity.CENTER
                    background = StudioTheme.surface(this@StudioActivity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 18)
                    setPadding(StudioTheme.dp(this@StudioActivity, 26), 0, StudioTheme.dp(this@StudioActivity, 26), 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                actions.addView(
                    cta,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, if (compactHome) 48 else 60)),
                )
                content.addView(actions)
            }

            is HeroResolution.ChoosePrimary -> {
                headingRow.addView(StudioTheme.label(this, "Choose main card", if (compactHome) 34f else 48f, StudioTheme.WHITE, bold = true))
                content.addView(headingRow)
                content.addView(
                    StudioTheme.label(this, "Pick your go-to riding or streaming app for this spot.", if (compactHome) 16f else 21f, homeText(StudioTheme.SUBTITLE)),
                )
                val actions = StudioTheme.row(this).apply {
                    setPadding(0, StudioTheme.dp(this@StudioActivity, if (compactHome) 10 else 26), 0, 0)
                }
                val cta = StudioTheme.label(this, "Choose App", 21f, StudioTheme.INK, bold = true).apply {
                    setLabelIcon(R.drawable.ic_arrow_right, atEnd = true)
                    gravity = Gravity.CENTER
                    background = StudioTheme.surface(this@StudioActivity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 18)
                    setPadding(StudioTheme.dp(this@StudioActivity, 26), 0, StudioTheme.dp(this@StudioActivity, 26), 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                actions.addView(
                    cta,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, if (compactHome) 48 else 60)),
                )
                content.addView(actions)
            }
        }

        hero.addView(content, FrameLayout.LayoutParams(-1, -1))
        if (editing) {
            val changePill = StudioTheme.label(
                this,
                if (heroSelected) "Choosing main card" else "Change main card",
                15f,
                StudioTheme.YELLOW,
                bold = true,
            ).apply {
                setLabelIcon(if (heroSelected) R.drawable.ic_check else R.drawable.ic_edit)
                gravity = Gravity.CENTER
                background = StudioTheme.surface(
                    this@StudioActivity,
                    StudioTheme.TOOL_TOP,
                    StudioTheme.TOOL_BOT,
                    StudioTheme.YELLOW,
                    12,
                    strokeDp = if (heroSelected) 2 else 1,
                )
                setPadding(
                    StudioTheme.dp(this@StudioActivity, 16),
                    StudioTheme.dp(this@StudioActivity, 8),
                    StudioTheme.dp(this@StudioActivity, 16),
                    StudioTheme.dp(this@StudioActivity, 8),
                )
            }
            hero.addView(
                changePill,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                    topMargin = StudioTheme.dp(this@StudioActivity, 20)
                    leftMargin = StudioTheme.dp(this@StudioActivity, 24)
                },
            )
            val openHeroModal: () -> Unit = {
                val cfg = draftConfig ?: currentHomeConfig(draftHeroPackage)
                openHeroPickerForCustomize(cfg)
            }
            StudioTheme.bindTouch(this, hero, 30, openHeroModal)
            StudioTheme.bindLongPress(hero, "Edit main card", openHeroModal)
        } else {
            when (resolution) {
                is HeroResolution.Resolved -> {
                    val app = resolution.app
                    hero.contentDescription = "${app.label}, ${resolution.ctaLabel}"
                    StudioTheme.bindTouch(this, hero, 30) {
                        val intent = AppCatalog.launchIntent(packageManager, app)
                        if (intent != null) {
                            StudioAnalytics.trackHeroLaunched(this, app)
                            openIntent(intent, app.label)
                        } else {
                            Toast.makeText(this, "${app.label} couldn't open", Toast.LENGTH_SHORT).show()
                        }
                    }
                    StudioTheme.bindLongPress(hero) {
                        openQuickActions(app, QuickActionSurface.HERO, slotIdx = null)
                    }
                }
                is HeroResolution.ChoosePrimary -> {
                    hero.contentDescription = "Choose main card"
                    hero.setOnLongClickListener(null)
                    hero.isLongClickable = false
                    StudioTheme.bindTouch(this, hero, 30) {
                        openHeroPickerForHome()
                    }
                }
            }
        }
    }

    private fun rebuildShelf() {
        val shelf = shelfContainer ?: return
        shelf.removeAllViews()

        val config = currentHomeConfig()
        val byKey = installedApps.associateBy { it.launchKey }
        val compactGrid = config.layout == HomeLayout.THREE_APPS

        val cells = mutableListOf<View>()
        config.visibleSlots().forEachIndexed { slotIdx, key ->
            val app = key?.let { byKey[it] }
            if (app != null) {
                cells.add(appGridTile(app, slotIdx, large = compactGrid))
            } else {
                cells.add(emptyHomeSlotTile(slotIdx, large = compactGrid))
            }
        }
        cells.add(allAppsTile(large = compactGrid, lockedForEdit = false))

        val rows = cells.chunked(2)
        rows.forEachIndexed { rIdx, pair ->
            val row = StudioTheme.row(this)
            pair.forEachIndexed { cIdx, tile ->
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (cIdx > 0) leftMargin = StudioTheme.dp(this@StudioActivity, 16)
                }
                row.addView(tile, lp)
            }
            val rowLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                if (rIdx < rows.lastIndex) bottomMargin = StudioTheme.dp(this@StudioActivity, 16)
            }
            shelf.addView(row, rowLp)
        }
    }

    private fun homeText(classicColor: Int) = if (glass == null) classicColor else StudioTheme.WHITE

    private fun buildAppTileVisual(app: InstalledApp, large: Boolean): LinearLayout =
        shelfCard(
            large, app.label, app.subtitle, app.accentColor,
            app.icon?.let { ImageView(this).apply { setImageDrawable(it) } },
        )

    /** Favorites and All Apps use the same glass, icon sizes and label spacing in both layouts. */
    private fun shelfCard(
        large: Boolean,
        title: String,
        subtitle: String?,
        titleColor: Int,
        icon: ImageView?,
        allApps: Boolean = false,
    ): LinearLayout {
        fun dp(value: Int) = StudioTheme.dp(this, value)
        val vertical = large && !compactHome
        val tile = if (vertical) StudioTheme.column(this) else StudioTheme.row(this)
        tile.gravity = Gravity.CENTER_VERTICAL
        tile.background = glass?.card(tile, 24) ?: StudioTheme.surface(
            this,
            if (allApps) StudioTheme.TOOL_TOP else StudioTheme.CARD_TOP,
            StudioTheme.CARD_BOT,
            if (allApps) StudioTheme.TOOL_STROKE else StudioTheme.CARD_STROKE,
            24,
        )
        val editing = editState != EditState.None
        when {
            vertical -> tile.setPadding(dp(26), dp(20), dp(24), dp(20))
            compactHome -> tile.setPadding(dp(10), dp(4), dp(if (editing) 42 else 10), dp(4))
            else -> tile.setPadding(dp(20), dp(12), dp(if (editing) 42 else 16), dp(12))
        }

        if (icon != null) {
            if (glass != null) StudioTheme.frameIcon(icon)
            val size = dp(if (vertical) 54 else if (compactHome) 36 else 44)
            val width = if (vertical && allApps && glass == null) LinearLayout.LayoutParams.WRAP_CONTENT else size
            tile.addView(icon, LinearLayout.LayoutParams(width, size).apply {
                if (vertical) bottomMargin = dp(14) else rightMargin = dp(if (compactHome) 8 else 14)
            })
        }
        val labels = if (vertical) tile else StudioTheme.column(this).also {
            tile.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        val titleSize = if (vertical) 24f else if (compactHome) 16f else 21f
        labels.addView(
            StudioTheme.label(this, title, titleSize, homeText(titleColor), bold = true, singleLine = true),
        )
        if (subtitle != null) {
            labels.addView(
                StudioTheme.label(this, subtitle, if (vertical) 15f else 13f, homeText(StudioTheme.MUTED), singleLine = true).apply {
                    if (vertical) setPadding(0, dp(2), 0, 0)
                },
            )
        }
        return tile
    }

    private fun appGridTile(app: InstalledApp, slotIdx: Int, large: Boolean): LinearLayout {
        val tile = buildAppTileVisual(app, large)
        tile.contentDescription = app.label
        StudioTheme.bindTouch(this, tile, 24) {
            val intent = AppCatalog.launchIntent(packageManager, app)
            if (intent != null) {
                openIntent(intent, app.label)
            } else {
                Toast.makeText(this, "${app.label} couldn't open", Toast.LENGTH_SHORT).show()
            }
        }
        StudioTheme.bindLongPress(tile) { openQuickActions(app, QuickActionSurface.TILE, slotIdx) }
        return tile
    }

    private fun addAppLabel(sp: Float, color: Int): TextView =
        StudioTheme.label(this, "Add app", sp, color, bold = true).apply {
            setLabelIcon(R.drawable.ic_add)
            // Center the icon and text together inside the full-size touch target.
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

    private fun emptyHomeSlotTile(slotIdx: Int, large: Boolean): LinearLayout =
        StudioTheme.column(this).apply {
            gravity = Gravity.CENTER
            background = glass?.card(this, 24) ?: StudioTheme.dashedSurface(
                this@StudioActivity,
                StudioTheme.TOOL_TOP,
                StudioTheme.TOOL_BOT,
                StudioTheme.TOOL_STROKE,
                24,
                strokeDp = 1,
            )
            addView(addAppLabel(if (large) 19f else 17f, homeText(StudioTheme.MUTED)))
            StudioTheme.bindTouch(this@StudioActivity, this, 24) {
                openSlotPickerForHome(currentApp = null, slotIdx = slotIdx)
            }
        }

    private fun openQuickActions(app: InstalledApp, surface: QuickActionSurface, slotIdx: Int?) {
        val current = currentHomeConfig()
        val heroPkg = activeHeroPackage()
        val hasReplacements = surface == QuickActionSurface.TILE && AppCatalog.shelfCandidates(
            installedApps,
            excludePackages = emptySet(),
            heroPackage = heroPkg,
        ).any { it.launchKey != app.launchKey }
        val actions = QuickActions.forSurface(
            surface = surface,
            pkg = app.launchKey,
            config = current,
            heroPackage = heroPkg,
            hasReplacements = hasReplacements,
        )
        StudioDialogs.showAppQuickActions(
            activity = this,
            app = app,
            surface = surface,
            actions = actions,
            onAction = { action ->
                if (surface == QuickActionSurface.ALL_APPS) {
                    allAppsOverlay?.dismiss(animated = false)
                }
                when (action) {
                    QuickAction.CHANGE_MAIN_CARD -> openHeroPickerForHome()
                    QuickAction.REPLACE -> if (slotIdx != null) openSlotPickerForHome(app, slotIdx)
                    QuickAction.ADD_TO_HOME -> {
                        val emptyIdx = current.visibleSlots().indexOfFirst { it == null }
                        if (emptyIdx >= 0) {
                            val hadCustom = prefs.hasCustomHomeConfig()
                            prefs.saveHomeConfig(current.withSlot(emptyIdx, app.launchKey))
                            showUndoBar(
                                "Added ${app.label} to Home",
                                previousConfig = current,
                                hadCustomConfig = hadCustom,
                            )
                            refreshState()
                        } else {
                            enterCustomize()
                            Toast.makeText(this, "Home is full — tap any tile to replace it", Toast.LENGTH_LONG).show()
                        }
                    }
                    QuickAction.REMOVE -> {
                        if (slotIdx != null) {
                            val hadCustom = prefs.hasCustomHomeConfig()
                            prefs.saveHomeConfig(current.withSlot(slotIdx, null))
                            showUndoBar(
                                "Removed ${app.label} from Home",
                                previousConfig = current,
                                hadCustomConfig = hadCustom,
                            )
                            refreshState()
                        }
                    }
                    QuickAction.CUSTOMIZE -> enterCustomize()
                    QuickAction.APP_SETTINGS -> openAppInfo(app.packageName, app.label)
                }
            },
        )
    }

    private fun openAppInfo(pkg: String, label: String) {
        openIntent(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", pkg, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            "$label App Info",
        )
    }

    private fun currentHomeConfig(heroPref: String? = prefs.primaryHeroPackage): HomeConfig {
        val heroPkg = activeHeroPackage(heroPref)
        val defaults = AppCatalog.defaultPinned(installedApps, heroPackage = heroPkg)
        val installedSet = installedApps.map { it.launchKey }.toSet()
        return prefs.loadHomeConfig(defaults).sanitized(installedSet)
    }

    private fun showUndoBar(
        message: String,
        previousConfig: HomeConfig,
        hadCustomConfig: Boolean,
        previousHeroPackage: String? = null,
        restoreHero: Boolean = false,
    ) {
        mainHandler.removeCallbacks(hideUndoRunnable)
        undoPreviousConfig = previousConfig
        undoHadCustomConfig = hadCustomConfig
        undoPreviousHeroPackage = previousHeroPackage
        undoRestoreHero = restoreHero
        undoMessage?.text = message
        versionLabel?.animate()?.cancel()
        versionLabel?.animate()?.alpha(0f)?.setDuration(150L)?.start()
        undoBar?.apply {
            animate().cancel()
            visibility = View.VISIBLE
            animate().alpha(1f).setDuration(150L).start()
        }
        mainHandler.postDelayed(hideUndoRunnable, 8_000L)
    }

    private fun dismissUndoBar(animated: Boolean = true) {
        mainHandler.removeCallbacks(hideUndoRunnable)
        undoPreviousConfig = null
        undoPreviousHeroPackage = null
        undoRestoreHero = false
        val bar = undoBar
        val ver = versionLabel
        if (!animated) {
            bar?.animate()?.cancel()
            bar?.alpha = 0f
            bar?.visibility = View.INVISIBLE
            ver?.animate()?.cancel()
            ver?.alpha = 1f
        } else {
            bar?.animate()?.cancel()
            bar?.animate()?.alpha(0f)?.setDuration(150L)?.withEndAction {
                bar.visibility = View.INVISIBLE
            }?.start()
            ver?.animate()?.cancel()
            ver?.animate()?.alpha(1f)?.setDuration(150L)?.start()
        }
    }

    private fun openAllApps() {
        allAppsOverlay = StudioDialogs.showAllApps(
            activity = this,
            apps = installedApps,
            onLaunch = { app ->
                val intent = AppCatalog.launchIntent(packageManager, app)
                if (intent != null) openIntent(intent, app.label)
            },
            onLongPress = { app -> openQuickActions(app, QuickActionSurface.ALL_APPS, slotIdx = null) },
            onGetApps = { handleGetApps() },
            glassProvider = { glass },
        )
    }

    private fun allAppsTile(large: Boolean, lockedForEdit: Boolean = false): View {
        val inner = shelfCard(
            large, "All Apps", "${installedApps.size} installed", StudioTheme.SUBTITLE,
            StudioTheme.icon(this, R.drawable.ic_grid, homeText(StudioTheme.MUTED)),
            allApps = true,
        )

        if (!lockedForEdit) {
            StudioTheme.bindTouch(this, inner, 24, ::openAllApps)
            return inner
        }

        inner.alpha = if (glass == null) 0.72f else 0.92f
        return FrameLayout(this).apply {
            addView(inner, FrameLayout.LayoutParams(-1, -1))
            val lock = StudioTheme.icon(this@StudioActivity, R.drawable.ic_lock, StudioTheme.MUTED).apply {
                contentDescription = "Locked"
                background = StudioTheme.surface(this@StudioActivity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 10)
            }
            addView(
                lock,
                FrameLayout.LayoutParams(StudioTheme.dp(this@StudioActivity, 30), StudioTheme.dp(this@StudioActivity, 30), Gravity.TOP or Gravity.END).apply {
                    topMargin = StudioTheme.dp(this@StudioActivity, 12)
                    rightMargin = StudioTheme.dp(this@StudioActivity, 12)
                },
            )
        }
    }

    private fun reportSessionStartIfReady() {
        val report = healthReport ?: return
        StudioAnalytics.onHomeResumed(
            context = this,
            report = report,
            homeConfig = currentHomeConfig(),
            appearance = prefs.homeAppearance,
            includeBetaUpdates = prefs.includeBetaUpdates,
        )
    }

    private fun maybeShowTelemetryConsent(): Boolean {
        if (rootPage == null) return false
        if (prefs.telemetryConsent != TelemetryConsent.UNASKED) return false
        if (editState != EditState.None) return false
        if (telemetryConsentDialog?.isShowing == true) return true
        if (updateDialog?.dialog?.isShowing == true || allAppsOverlay?.isOpen() == true) return false
        telemetryConsentDialog = StudioDialogs.showTelemetryConsent(
            activity = this,
            onShare = {
                telemetryConsentDialog = null
                prefs.telemetryConsent = TelemetryConsent.GRANTED
                StudioAnalytics.setConsent(true)
                reportSessionStartIfReady()
                StudioAnalytics.trackTelemetryEnabled(this, "first_run")
            },
            onDecline = {
                telemetryConsentDialog = null
                prefs.telemetryConsent = TelemetryConsent.DECLINED
                StudioAnalytics.setConsent(false)
            },
            onShowWhatsCollected = {
                StudioDialogs.showTelemetryInfo(this)
            },
        )
        return true
    }

    private fun openBikeHealth(report: BikeHealthReport, focusReturnToStock: Boolean) {
        StudioDialogs.showBikeHealth(
            activity = this,
            report = report,
            preferredOpenRide = prefs.preferredOpenRide,
            focusReturnToStock = focusReturnToStock,
            telemetryEnabled = prefs.telemetryEnabled,
            onToggleTelemetry = { enabled ->
                if (enabled) {
                    prefs.telemetryConsent = TelemetryConsent.GRANTED
                    StudioAnalytics.setConsent(true)
                    reportSessionStartIfReady()
                    StudioAnalytics.trackTelemetryEnabled(this, "bike_status")
                } else {
                    prefs.telemetryConsent = TelemetryConsent.DECLINED
                    StudioAnalytics.setConsent(false)
                }
            },
            onShowTelemetryInfo = {
                StudioDialogs.showTelemetryInfo(this)
            },
            onOpenHomeSettings = {
                openIntent(Intent(Settings.ACTION_HOME_SETTINGS), "Home screen settings")
            },
            onOpenPelotonAppInfo = { pkg ->
                reopenRestoreOnResume = true
                Toast.makeText(this, "Tap Enable, then press Back to finish Step 2", Toast.LENGTH_LONG).show()
                openIntent(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", pkg, null),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    "Android app settings",
                )
            },
            onOpenGrupetto = {
                report.preferredGrupettoPackage?.let { pkg ->
                    launchPackage(pkg, "com.spop.poverlay.MainActivity", report.grupettoLabel)
                }
            },
            onOpenSystemSettings = {
                openIntent(Intent(Settings.ACTION_SETTINGS), "Android Settings")
            },
            onOpenStorageSettings = { openStorageSettings() },
            onOpenAfferFreeInfo = { openAppInfo(AppCatalog.PKG_AFFERFREE, "AfferFree") },
            onOpenUpdates = { openUpdatesDialog() },
            onOpenGetApps = { handleGetApps() },
        )
    }

    private fun openStorageSettings() {
        try {
            startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
        } catch (_: Exception) {
            openIntent(Intent(Settings.ACTION_SETTINGS), "Storage Settings")
        }
    }

    private fun requestUninstallApp(app: InstalledApp) {
        val pkg = app.packageName.trim()
        val appInfo = try {
            packageManager.getApplicationInfo(pkg, 0)
        } catch (_: Exception) {
            null
        }
        if (!ApkInstaller.canOfferUninstall(pkg, packageName, isSystemApp = app.isSystemApp, appInfo = appInfo)) return
        try {
            startActivity(
                Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null)),
            )
        } catch (_: Exception) {
            openAppInfo(pkg, app.label)
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag") // API 33+ passes RECEIVER_NOT_EXPORTED; else branch is API < 33 only
    private fun registerInstallReceiver() {
        if (installReceiverRegistered) return
        val filter = IntentFilter(ApkInstaller.ACTION_INSTALL_RESULT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(installResultReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(installResultReceiver, filter)
        }
        installReceiverRegistered = true
    }

    private fun refreshCachedUpdates() {
        updateStatuses = AppUpdateEngine.loadCachedStatuses(this, prefs)
        apkInstaller.reconcilePackageState()
        renderUpdatesUi()
    }

    private fun maybeAutoCheckUpdates() {
        val elapsed = System.currentTimeMillis() - prefs.lastUpdateCheckMs
        if (prefs.lastUpdateCheckMs == 0L || elapsed >= AppUpdateEngine.AUTO_CHECK_INTERVAL_MS) {
            triggerUpdateCheck()
        }
    }

    private fun reloadCachedPreservingErrors(previous: List<AppUpdateStatus>): List<AppUpdateStatus> {
        val errorsByPkg = previous.mapNotNull { s -> s.error?.let { s.app.packageName to it } }.toMap()
        return AppUpdateEngine.loadCachedStatuses(this, prefs).map { status ->
            val err = errorsByPkg[status.app.packageName]
            if (err != null && status.error == null) status.copy(error = err) else status
        }
    }

    private fun triggerUpdateCheck(manual: Boolean = false) {
        if (checkingUpdates) return
        val startedWithBetas = prefs.includeBetaUpdates
        checkingUpdates = true
        renderUpdatesUi()
        updateExecutor.execute {
            val fresh = AppUpdateEngine.checkInstalledApps(
                context = this,
                prefs = prefs,
                includePrereleases = startedWithBetas,
                refreshCatalog = manual,
            )
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                checkingUpdates = false
                updateStatuses = if (prefs.includeBetaUpdates == startedWithBetas) {
                    fresh
                } else {
                    // Beta toggle changed while check was in flight; re-evaluate cached raw releases immediately.
                    reloadCachedPreservingErrors(fresh)
                }
                if (manual) {
                    StudioAnalytics.classifyUpdateErrorKind(fresh.mapNotNull { it.errorKind })?.let { reason ->
                        StudioAnalytics.trackUpdateCheckFailed(this, reason)
                    }
                }
                renderUpdatesUi()
            }
        }
    }

    private fun openUpdatesDialog() {
        updateDialog?.dialog?.dismiss()
        updateDialog = UpdateDialogController(
            activity = this,
            prefs = prefs,
            onCheckNow = {
                apkInstaller.clearTerminalState()
                triggerUpdateCheck(manual = true)
            },
            onSelectOpenRideVariant = { variant ->
                prefs.preferredOpenRide = variant
                refreshState()
                renderUpdatesUi()
            },
            onRequestInstallPermission = {
                openIntent(apkInstaller.unknownSourcesSettingsIntent(), "Install unknown apps setting")
            },
            onUpdateOne = { status ->
                apkInstaller.startSingle(status)
            },
            onUpdateAll = { statuses ->
                apkInstaller.startBatch(statuses)
            },
            onToggleBetaUpdates = { enabled ->
                prefs.includeBetaUpdates = enabled
                updateStatuses = reloadCachedPreservingErrors(updateStatuses)
                apkInstaller.reconcilePackageState()
                renderUpdatesUi()
            },
            onGetApps = {
                handleGetApps()
            },
            onFreeUpSpace = {
                handleGetApps(openFreeUpSpace = true)
            },
            onDismissProgress = {
                if (apkInstaller.clearTerminalState()) {
                    renderUpdatesUi()
                }
            },
            onDismissed = {
                updateDialog = null
                apkInstaller.clearTerminalState()
            },
        )
        renderUpdatesUi()
        // Opening Updates is an explicit request for current info: always refresh live.
        if (!checkingUpdates) {
            triggerUpdateCheck()
        }
    }

    private fun renderUpdatesUi() {
        val available = updateStatuses.count { it.hasUpdate }
        updatesPill?.apply {
            if (available > 0) {
                text = if (available == 1) "1 update" else "$available updates"
                setTextColor(StudioTheme.YELLOW)
                setLabelIcon(R.drawable.ic_arrow_up)
                background = if (glass != null) StudioTheme.glassTool(this@StudioActivity, 14, StudioTheme.YELLOW)
                else StudioTheme.surface(
                    this@StudioActivity,
                    StudioTheme.HERO_TOP,
                    StudioTheme.TOOL_BOT,
                    StudioTheme.YELLOW,
                    14,
                )
            } else {
                text = "Updates"
                setTextColor(StudioTheme.WHITE)
                setLabelIcon(null)
                background = if (glass != null) StudioTheme.glassTool(this@StudioActivity, 14)
                else StudioTheme.surface(
                    this@StudioActivity,
                    StudioTheme.TOOL_TOP,
                    StudioTheme.TOOL_BOT,
                    StudioTheme.TOOL_STROKE,
                    14,
                )
            }
        }
        updateDialog?.render(
            statuses = updateStatuses,
            report = healthReport,
            checking = checkingUpdates,
            progress = apkInstaller.currentState,
            canInstall = apkInstaller.canRequestPackageInstalls(),
        )
        renderGetAppsUi()
    }

    private fun renderGetAppsUi() {
        getAppsDialog?.render(
            catalogApps = CatalogStore.loadEffectiveApps(this, prefs),
            installedApps = installedApps,
            updateStatuses = updateStatuses,
            progress = apkInstaller.currentState,
            fetchingPackage = fetchingInstallPackage,
            lookupError = getAppsLookupError,
            canInstall = apkInstaller.canRequestPackageInstalls(),
            pendingAuroraLabel = pendingAuroraTarget?.second,
            pendingAuroraPaid = pendingAuroraPaid,
            storage = BikeHealth.inspectStorage(prefs),
        )
    }

    private fun handleGetApps(
        pendingTarget: Pair<String, String>? = null,
        forMusic: Boolean = false,
        paidApp: Boolean = false,
        openFreeUpSpace: Boolean = false,
    ) {
        getAppsDialog?.dialog?.dismiss()
        getAppsLookupError = null
        if (pendingTarget != null) {
            pendingAuroraTarget = pendingTarget
            pendingAuroraForMusic = forMusic
            pendingAuroraPaid = paidApp
        } else {
            pendingAuroraTarget = null
            pendingAuroraForMusic = false
            pendingAuroraPaid = false
        }
        getAppsDialog = GetAppsDialogController(
            activity = this,
            prefs = prefs,
            onRequestInstallPermission = {
                openIntent(apkInstaller.unknownSourcesSettingsIntent(), "Install unknown apps setting")
            },
            onInstallApp = { app ->
                installCatalogApp(app)
            },
            onOpenApp = { app ->
                if (app.packageName == AppCatalog.PKG_AURORA) {
                    launchAppStore(app)
                } else {
                    launchPackage(app.packageName, app.activityName, app.label)
                }
            },
            onRemoveApp = { app ->
                requestUninstallApp(app)
            },
            onOpenInAurora = { pkg, label, isPaid ->
                openPackageInAurora(pkg, label, forMusic = false, paidApp = isPaid)
            },
            onSetPendingAuroraTarget = { pkg, label, isPaid ->
                pendingAuroraTarget = pkg to label
                pendingAuroraForMusic = false
                pendingAuroraPaid = isPaid
                renderGetAppsUi()
            },
            onOpenUpdates = {
                openUpdatesDialog()
            },
            onOpenStorageSettings = {
                openStorageSettings()
            },
            onDismissProgress = {
                getAppsLookupError = null
                if (apkInstaller.clearTerminalState()) {
                    renderUpdatesUi()
                } else {
                    renderGetAppsUi()
                }
            },
            onDismissed = {
                getAppsDialog = null
                getAppsLookupError = null
                apkInstaller.clearTerminalState()
            },
        )
        renderGetAppsUi()
        if (openFreeUpSpace) {
            getAppsDialog?.openFreeUpSpaceSheet()
        }
    }

    private fun installCatalogApp(app: TrackedApp) {
        if (fetchingInstallPackage != null || apkInstaller.isBusy()) return
        getAppsLookupError = null
        apkInstaller.clearTerminalState()
        fetchingInstallPackage = app.packageName
        renderGetAppsUi()
        Thread {
            val effective = CatalogStore.resolveApp(this, prefs, app.packageName)
            val status = if (effective == null) {
                AppUpdateStatus(
                    app = app,
                    installedVersion = "",
                    installedVersionCode = 0L,
                    latestRelease = null,
                    newerReleases = emptyList(),
                    error = "${app.displayName} is not currently available to install.",
                    isInstalled = false,
                )
            } else {
                AppUpdateEngine.fetchForFirstInstall(effective)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                fetchingInstallPackage = null
                val error = status.error
                when {
                    error != null -> {
                        getAppsLookupError = "${app.displayName}: $error"
                        renderGetAppsUi()
                    }
                    apkInstaller.isBusy() -> {
                        getAppsLookupError = "Another app is still installing. Please try again when it's done."
                        renderGetAppsUi()
                    }
                    else -> {
                        apkInstaller.startSingle(status)
                        renderGetAppsUi()
                    }
                }
            }
        }.start()
    }

    private fun openPackageInAurora(
        packageName: String,
        label: String,
        forMusic: Boolean,
        paidApp: Boolean = false,
    ) {
        val aurora = installedApps.firstOrNull { it.packageName == AppCatalog.PKG_AURORA }
        if (aurora == null) {
            handleGetApps(pendingTarget = packageName to label, forMusic = forMusic, paidApp = paidApp)
            return
        }
        val service = MusicService(name = label, packageName = packageName, appLabel = label)
        showAuroraGuide(aurora, forMusic = forMusic, service = service, paidApp = paidApp)
    }

    /** Mainstream music apps come from Aurora Store; offer 1-tap Aurora install if not installed yet. */
    private fun handleGetMusicApp(service: MusicService?) {
        val aurora = installedApps.firstOrNull { it.packageName == AppCatalog.PKG_AURORA }
        if (aurora == null) {
            handleGetApps(
                pendingTarget = service?.let { it.packageName to it.appLabel },
                forMusic = true,
            )
        } else {
            showAuroraGuide(aurora, forMusic = true, service = service)
        }
    }

    private fun showAuroraGuide(
        store: InstalledApp,
        forMusic: Boolean,
        service: MusicService? = null,
        paidApp: Boolean = false,
    ) {
        StudioDialogs.showAuroraGuide(this, forMusic, service?.appLabel, paidApp = paidApp) {
            prefs.auroraGuideShown = true
            if (service == null) {
                launchAppStore(store)
            } else {
                if (forMusic) prefs.musicSetupTarget = service.packageName
                openIntent(
                    Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${service.packageName}"))
                        .setPackage(store.packageName)
                        // Start fresh: otherwise Android can bring Aurora back on a different app's page.
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    store.label,
                )
            }
        }
    }

    /** Resolves the effective catalog entry off the main thread, then hands it to the shared installer. */
    private fun installMusicApp(app: TrackedApp, onError: (String) -> Unit) {
        Thread {
            val effective = CatalogStore.resolveApp(this, prefs, app.packageName)
            val status = if (effective == null) {
                AppUpdateStatus(
                    app = app,
                    installedVersion = "",
                    installedVersionCode = 0L,
                    latestRelease = null,
                    newerReleases = emptyList(),
                    error = "${app.displayName} is not currently available to install.",
                    isInstalled = false,
                )
            } else {
                AppUpdateEngine.fetchForFirstInstall(effective)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val error = status.error
                when {
                    error != null -> onError(error)
                    apkInstaller.isBusy() -> onError("Another app is still installing. Please try again when it's done.")
                    else -> apkInstaller.startSingle(status)
                }
            }
        }.start()
    }

    private fun launchAppStore(store: InstalledApp) {
        if (store.packageName == AppCatalog.PKG_AURORA && !prefs.auroraGuideShown) {
            showAuroraGuide(store, forMusic = false)
            return
        }
        Toast.makeText(
            this,
            "Opening ${store.label} — press Home anytime to return",
            Toast.LENGTH_LONG,
        ).show()
        launchPackage(store.packageName, store.activityName, store.label)
    }

    private fun updateHeadphones() {
        val pill = headphonesPill ?: return
        val devices = getSystemService(AudioManager::class.java)
            ?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .orEmpty()
        val btName = devices
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            ?.productName
            ?.toString()
            ?.takeIf { it.isNotBlank() }
        pill.text = btName ?: "Headphones"
        pill.setTextColor(if (btName == null) StudioTheme.WHITE else StudioTheme.GREEN)
        pill.setLabelIcon(R.drawable.ic_headphones)
    }

    private fun headerPill(text: String, color: Int, onClick: () -> Unit): TextView =
        StudioTheme.label(this, text, 16f, color, bold = true, singleLine = true).apply {
            gravity = Gravity.CENTER
            background = if (glass != null) StudioTheme.glassTool(this@StudioActivity, 14)
            else StudioTheme.surface(this@StudioActivity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 14)
            setPadding(StudioTheme.dp(this@StudioActivity, 18), 0, StudioTheme.dp(this@StudioActivity, 18), 0)
            StudioTheme.bindTouch(this@StudioActivity, this, 14, onClick)
        }

    private fun footerTool(title: String, subtle: Boolean = false, onClick: () -> Unit): TextView =
        StudioTheme.label(this, title, if (subtle) 15f else 17f, if (subtle) StudioTheme.MUTED else StudioTheme.WHITE).apply {
            gravity = Gravity.CENTER
            if (glass != null) setTextColor(StudioTheme.WHITE)
            background = if (glass != null) StudioTheme.glassTool(this@StudioActivity, 14)
            else StudioTheme.surface(
                this@StudioActivity,
                if (subtle) StudioTheme.BG_BOT else StudioTheme.TOOL_TOP,
                if (subtle) StudioTheme.BG_BOT else StudioTheme.TOOL_BOT,
                if (subtle) 0xff2b2238.toInt() else StudioTheme.TOOL_STROKE,
                14,
            )
            setPadding(StudioTheme.dp(this@StudioActivity, if (subtle) 16 else 20), 0, StudioTheme.dp(this@StudioActivity, if (subtle) 16 else 20), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                StudioTheme.dp(this@StudioActivity, 50),
            ).apply { leftMargin = StudioTheme.dp(this@StudioActivity, 12) }
            StudioTheme.bindTouch(this@StudioActivity, this, 14, onClick)
        }

    private fun launchPackage(pkg: String, activityName: String?, label: String) {
        val intent = if (activityName != null) {
            Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkg, activityName))
        } else {
            packageManager.getLaunchIntentForPackage(pkg)
        }
        if (intent == null) {
            Toast.makeText(this, "$label is not installed", Toast.LENGTH_SHORT).show()
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        openIntent(intent, label)
    }

    private fun openIntent(intent: Intent, name: String) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "$name couldn't open", Toast.LENGTH_SHORT).show()
        }
    }

    /** Bulletproof static fallback if Bike Studio ever crashes twice within 15 seconds. */
    private fun renderSafeMode(reason: String? = null) {
        val box = StudioTheme.column(this).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(StudioTheme.BG_BOT)
            setPadding(StudioTheme.dp(this@StudioActivity, 64), 0, StudioTheme.dp(this@StudioActivity, 64), 0)
        }
        box.addView(StudioTheme.label(this, "Bike Studio Safe Mode", 34f, StudioTheme.YELLOW, bold = true))
        box.addView(
            StudioTheme.label(
                this,
                reason ?: "Bike Studio had trouble loading. You can safely open Settings or switch back to Peloton.",
                18f,
                StudioTheme.SUBTITLE,
            ).apply { setPadding(0, StudioTheme.dp(this@StudioActivity, 12), 0, StudioTheme.dp(this@StudioActivity, 24)) },
        )
        val row = StudioTheme.row(this)
        row.addView(footerTool("Retry Bike Studio") {
            prefs.markLaunchHealthy()
            recreate()
        })
        row.addView(footerTool("Android Settings") {
            openIntent(Intent(Settings.ACTION_SETTINGS), "Settings")
        })
        row.addView(footerTool("Switch Home Screen") {
            openIntent(Intent(Settings.ACTION_HOME_SETTINGS), "Home Settings")
        })
        row.addView(footerTool("Enable Peloton") {
            openIntent(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", AppCatalog.PKG_PELOTON_ACTIVITY, null),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "Peloton App Info",
            )
        })
        box.addView(row)
        setContentView(box)
    }
}
