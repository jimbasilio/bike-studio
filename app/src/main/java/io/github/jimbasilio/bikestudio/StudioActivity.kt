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
    object PickingHero : EditState()
    data class Selected(val slot: Int) : EditState()
    data class Picking(val slot: Int) : EditState()
    data class Swapping(val fromSlot: Int) : EditState()
}

class StudioActivity : Activity() {
    private lateinit var prefs: StudioPreferences
    private lateinit var apkInstaller: ApkInstaller
    private val updateExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootPage: LinearLayout? = null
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
    private var heroContainer: FrameLayout? = null
    private var shelfContainer: LinearLayout? = null
    private var undoBar: LinearLayout? = null
    private var undoMessage: TextView? = null
    private var undoPreviousConfig: HomeConfig? = null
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
    private var allAppsOverlay: StudioDialogs.AllAppsHandle? = null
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
                if (progress is InstallProgress.Succeeded) {
                    refreshState()
                    refreshCachedUpdates()
                }
                renderUpdatesUi()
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
            return
        }

        try {
            buildMainLayout()
            refreshState()
            refreshCachedUpdates()
            prefs.markLaunchHealthy()
            handleSelfInstallIntent(intent, fromColdStart = true)
        } catch (ex: Exception) {
            renderSafeMode(ex.message)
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

    override fun onResume() {
        super.onResume()
        flywheel?.setAnimating(true)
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
        refreshState()
        updateHeadphones()
        refreshCachedUpdates()
        maybeAutoCheckUpdates()
        renderUpdatesUi()
        if (reopenRestoreOnResume) {
            reopenRestoreOnResume = false
            healthReport?.let { openBikeHealth(it, focusReturnToStock = true) }
        }
    }

    override fun onPause() {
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

    override fun onDestroy() {
        mainHandler.removeCallbacks(hideUndoRunnable)
        if (installReceiverRegistered) {
            unregisterReceiver(installResultReceiver)
            installReceiverRegistered = false
        }
        updateDialog?.dialog?.dismiss()
        updateDialog = null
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
            is EditState.Picking, is EditState.PickingHero, is EditState.Swapping, is EditState.Selected -> {
                editState = EditState.Browsing
                renderCustomizeUi(animate = true)
            }
            is EditState.Browsing -> exitCustomize(save = false)
            is EditState.None -> {
                // Stay on the HOME launcher when Back is pressed.
            }
        }
    }

    private fun buildMainLayout() {
        val page = StudioTheme.column(this).apply {
            setPadding(
                StudioTheme.dp(this@StudioActivity, 52),
                StudioTheme.dp(this@StudioActivity, 26),
                StudioTheme.dp(this@StudioActivity, 52),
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
        }
        header.addView(brand, LinearLayout.LayoutParams(0, StudioTheme.dp(this, 50), 1f))

        headphonesPill = headerPill("🎧  Headphones", StudioTheme.WHITE) {
            openIntent(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "Bluetooth settings",
            )
        }
        header.addView(
            headphonesPill,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 44)).apply {
                rightMargin = StudioTheme.dp(this@StudioActivity, 12)
            },
        )

        updatesPill = headerPill("Updates", StudioTheme.WHITE) {
            openUpdatesDialog()
        }
        header.addView(
            updatesPill,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 44)).apply {
                rightMargin = StudioTheme.dp(this@StudioActivity, 12)
            },
        )

        healthPill = headerPill("●  Bike Status", StudioTheme.MUTED) {
            healthReport?.let { openBikeHealth(it, focusReturnToStock = false) }
        }
        header.addView(
            healthPill,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 44)).apply {
                rightMargin = StudioTheme.dp(this@StudioActivity, 20)
            },
        )

        val clock = TextClock(this).apply {
            setTextColor(StudioTheme.MUTED)
            textSize = 19f
            gravity = Gravity.CENTER_VERTICAL
            format12Hour = "EEE, MMM d  ·  h:mm a"
            format24Hour = "EEE, MMM d  ·  HH:mm"
        }
        header.addView(clock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 50)))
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
                topMargin = StudioTheme.dp(this@StudioActivity, 18)
                bottomMargin = StudioTheme.dp(this@StudioActivity, 18)
            },
        )

        // Clean bottom footer above HUD safe zone (swaps to contextual edit bar in Customize mode)
        val footer = StudioTheme.row(this)

        undoBar = StudioTheme.row(this).apply {
            visibility = View.INVISIBLE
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
        footer.addView(
            undoBar,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 50)),
        )
        footer.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        footer.addView(footerTool("Customize", subtle = true) {
            enterCustomize()
        })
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
    }

    private fun refreshState() {
        installedApps = AppCatalog.discoverInstalled(packageManager)
        val report = BikeHealth.inspect(this, prefs)
        healthReport = report

        val (pillText, pillAccent) = BikeHealth.topBarStatus(report)
        healthPill?.apply {
            text = pillText
            setTextColor(pillAccent)
            background = StudioTheme.surface(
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

    private fun enterCustomize(initialPickingSlot: Int? = null, pickHero: Boolean = false) {
        dismissUndoBar()
        draftHeroPackage = prefs.primaryHeroPackage
        draftConfig = currentHomeConfig(draftHeroPackage)
        editState = when {
            pickHero -> EditState.PickingHero
            initialPickingSlot != null -> EditState.Picking(initialPickingSlot)
            else -> EditState.Browsing
        }
        renderCustomizeUi(animate = true)
    }

    private fun exitCustomize(save: Boolean) {
        if (save) {
            prefs.primaryHeroPackage = draftHeroPackage
            draftConfig?.let { prefs.saveHomeConfig(it) }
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
        heroContainer?.background = StudioTheme.surface(this, StudioTheme.HERO_TOP, StudioTheme.HERO_BOT, StudioTheme.PURPLE, 30)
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
        val picking = editState as? EditState.Picking
        if (picking != null) {
            heroContainer?.alpha = 1f
            heroContainer?.background = StudioTheme.surface(this, StudioTheme.HERO_TOP, StudioTheme.HERO_BOT, StudioTheme.PURPLE, 30)
            rebuildHeroAppPicker(picking.slot, config)
            rebuildEditShelf(config)
        } else if (editState is EditState.PickingHero) {
            healthReport?.let { rebuildHero(it, editing = true, heroSelected = true) }
            rebuildHeroPrimaryPicker(config)
        } else {
            healthReport?.let { rebuildHero(it, editing = true, heroSelected = false) }
            rebuildEditShelf(config)
        }
        rebuildEditFooter(config)
    }

    private fun rebuildEditHeader(config: HomeConfig) {
        val bar = editHeader ?: return
        bar.removeAllViews()

        val titleCol = StudioTheme.column(this)
        titleCol.addView(StudioTheme.label(this, "Customize Home", 22f, StudioTheme.WHITE, bold = true))
        val hint = when (val st = editState) {
            is EditState.Browsing -> "Tap any tile or the big left card to change it, or pick 3 apps / 5 apps."
            is EditState.PickingHero -> "Choose your primary app on the right, or pick Automatic."
            is EditState.Selected -> "Choose an action below, or tap another tile."
            is EditState.Picking -> "Choose an app on the left for the highlighted spot."
            is EditState.Swapping -> {
                val byPkg = installedApps.associateBy { it.packageName }
                val label = config.slots.getOrNull(st.fromSlot)?.let { byPkg[it]?.label } ?: "this app"
                "Tap any other spot to move or swap $label."
            }
            is EditState.None -> ""
        }
        titleCol.addView(StudioTheme.label(this, hint, 14f, StudioTheme.MUTED, singleLine = true))
        bar.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        // Explicit 3-app (2x2) vs 5-app (2x3) layout switcher — zero magic reflow
        val layoutRow = StudioTheme.row(this).apply {
            background = StudioTheme.surface(this@StudioActivity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 14)
            setPadding(StudioTheme.dp(this@StudioActivity, 4), StudioTheme.dp(this@StudioActivity, 4), StudioTheme.dp(this@StudioActivity, 4), StudioTheme.dp(this@StudioActivity, 4))
        }
        for (layout in HomeLayout.values()) {
            val active = config.layout == layout
            val glyph = if (layout == HomeLayout.THREE_APPS) "⊞  " else "▦  "
            val seg = StudioTheme.label(
                this,
                "$glyph${layout.label}",
                15f,
                if (active) StudioTheme.INK else StudioTheme.SUBTITLE,
                bold = true,
            ).apply {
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

    private fun rebuildHeroAppPicker(targetSlot: Int, config: HomeConfig) {
        val hero = heroContainer ?: return
        flywheel?.setAnimating(false)
        hero.removeAllViews()
        hero.setOnClickListener(null)
        hero.isClickable = false
        hero.foreground = null

        val panel = StudioTheme.column(this).apply {
            setPadding(
                StudioTheme.dp(this@StudioActivity, 28),
                StudioTheme.dp(this@StudioActivity, 24),
                StudioTheme.dp(this@StudioActivity, 28),
                StudioTheme.dp(this@StudioActivity, 24),
            )
        }

        val top = StudioTheme.row(this).apply {
            setPadding(0, 0, 0, StudioTheme.dp(this@StudioActivity, 16))
        }
        val titleCol = StudioTheme.column(this)
        titleCol.addView(StudioTheme.label(this, "Choose an app", 26f, StudioTheme.WHITE, bold = true))
        titleCol.addView(
            StudioTheme.label(this, "Tap an app to put it in the highlighted spot.", 15f, StudioTheme.MUTED).apply {
                setPadding(0, StudioTheme.dp(this@StudioActivity, 2), 0, 0)
            },
        )
        top.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val closePicker = StudioTheme.label(this, "✕", 18f, StudioTheme.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(this@StudioActivity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 14)
        }
        StudioTheme.bindTouch(this, closePicker, 14) {
            editState = EditState.Browsing
            renderCustomizeUi(animate = true)
        }
        top.addView(closePicker, LinearLayout.LayoutParams(StudioTheme.dp(this, 46), StudioTheme.dp(this, 46)))
        panel.addView(top)

        val visibleUsed = config.visibleSlots()
            .mapIndexedNotNull { idx, pkg -> if (idx != targetSlot) pkg else null }
            .toSet()
        val activeHeroPkg = activeHeroPackage(draftHeroPackage)
        val candidates = AppCatalog.shelfCandidates(
            installedApps,
            excludePackages = visibleUsed,
            heroPackage = activeHeroPkg,
        )

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = true }
        val listCol = StudioTheme.column(this)

        if (candidates.isEmpty()) {
            listCol.addView(
                StudioTheme.label(this, "Every eligible app is already on your Home screen.", 18f, StudioTheme.MUTED).apply {
                    setPadding(0, StudioTheme.dp(this@StudioActivity, 20), 0, 0)
                },
            )
        } else {
            val cols = 3
            candidates.chunked(cols).forEach { chunk ->
                val row = StudioTheme.row(this)
                for (i in 0 until cols) {
                    val lp = LinearLayout.LayoutParams(0, StudioTheme.dp(this, 108), 1f).apply {
                        if (i > 0) leftMargin = StudioTheme.dp(this@StudioActivity, 12)
                        bottomMargin = StudioTheme.dp(this@StudioActivity, 12)
                    }
                    if (i < chunk.size) {
                        val app = chunk[i]
                        val card = StudioTheme.column(this).apply {
                            gravity = Gravity.CENTER_VERTICAL
                            background = StudioTheme.surface(
                                this@StudioActivity,
                                StudioTheme.CARD_TOP,
                                StudioTheme.CARD_BOT,
                                StudioTheme.CARD_STROKE,
                                18,
                            )
                            setPadding(
                                StudioTheme.dp(this@StudioActivity, 16),
                                StudioTheme.dp(this@StudioActivity, 12),
                                StudioTheme.dp(this@StudioActivity, 14),
                                StudioTheme.dp(this@StudioActivity, 12),
                            )
                        }
                        if (app.icon != null) {
                            card.addView(
                                ImageView(this).apply { setImageDrawable(app.icon) },
                                LinearLayout.LayoutParams(StudioTheme.dp(this, 40), StudioTheme.dp(this, 40)).apply {
                                    bottomMargin = StudioTheme.dp(this@StudioActivity, 8)
                                },
                            )
                        }
                        card.addView(StudioTheme.label(this, app.label, 17f, app.accentColor, bold = true, singleLine = true))
                        StudioTheme.bindTouch(this, card, 18) {
                            draftConfig = config.withSlot(targetSlot, app.packageName)
                            editState = EditState.Browsing
                            renderCustomizeUi(animate = true)
                        }
                        row.addView(card, lp)
                    } else {
                        row.addView(View(this), lp)
                    }
                }
                listCol.addView(row)
            }
        }
        scroll.addView(listCol)
        panel.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        hero.addView(panel, FrameLayout.LayoutParams(-1, -1))
    }

    private fun rebuildEditShelf(config: HomeConfig) {
        val shelf = shelfContainer ?: return
        shelf.removeAllViews()

        val byPkg = installedApps.associateBy { it.packageName }
        val compactGrid = config.layout == HomeLayout.THREE_APPS
        val cells = mutableListOf<View>()

        config.visibleSlots().forEachIndexed { slotIdx, pkg ->
            val app = pkg?.let { byPkg[it] }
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
        val st = editState
        val isSelected = (st is EditState.Selected && st.slot == slotIdx) ||
            (st is EditState.Picking && st.slot == slotIdx) ||
            (st is EditState.Swapping && st.fromSlot == slotIdx)
        val isSwapTarget = st is EditState.Swapping && st.fromSlot != slotIdx

        val wrapper = FrameLayout(this)

        if (app == null) {
            val strokeColor = when {
                isSelected -> StudioTheme.YELLOW
                isSwapTarget -> StudioTheme.CYAN
                else -> StudioTheme.PURPLE
            }
            val labelText = when {
                st is EditState.Picking && st.slot == slotIdx -> "＋  Add here"
                isSwapTarget -> "⇄  Move here"
                else -> "＋  Add app"
            }
            val labelColor = when {
                isSelected -> StudioTheme.YELLOW
                isSwapTarget -> StudioTheme.CYAN
                else -> StudioTheme.LAVENDER
            }
            val emptyCard = StudioTheme.column(this).apply {
                gravity = Gravity.CENTER
                background = StudioTheme.dashedSurface(
                    this@StudioActivity,
                    if (isSelected) StudioTheme.HERO_TOP else StudioTheme.TOOL_TOP,
                    StudioTheme.TOOL_BOT,
                    strokeColor,
                    24,
                    strokeDp = 2,
                )
                addView(
                    StudioTheme.label(this@StudioActivity, labelText, if (large) 20f else 18f, labelColor, bold = true).apply {
                        gravity = Gravity.CENTER
                    },
                )
            }
            wrapper.addView(emptyCard, FrameLayout.LayoutParams(-1, -1))
        } else {
            val borderColor = when {
                isSelected -> StudioTheme.YELLOW
                isSwapTarget -> StudioTheme.CYAN
                else -> StudioTheme.CARD_STROKE
            }
            val borderWidth = if (isSelected || isSwapTarget) 2 else 1
            val content = buildAppTileVisual(app, large, borderColor, borderWidth, selectedTint = isSelected)
            wrapper.addView(content, FrameLayout.LayoutParams(-1, -1))

            val badgeText = when {
                st is EditState.Swapping && st.fromSlot == slotIdx -> "✓"
                isSwapTarget -> "⇄"
                isSelected -> "✓"
                else -> "✎"
            }
            val badgeColor = when {
                isSelected -> StudioTheme.YELLOW
                isSwapTarget -> StudioTheme.CYAN
                else -> StudioTheme.LAVENDER
            }
            val badge = StudioTheme.label(this, badgeText, 14f, badgeColor, bold = true).apply {
                gravity = Gravity.CENTER
                background = StudioTheme.surface(this@StudioActivity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, borderColor, 10)
            }
            wrapper.addView(
                badge,
                FrameLayout.LayoutParams(StudioTheme.dp(this, 30), StudioTheme.dp(this, 30), Gravity.TOP or Gravity.END).apply {
                    topMargin = StudioTheme.dp(this@StudioActivity, 12)
                    rightMargin = StudioTheme.dp(this@StudioActivity, 12)
                },
            )
        }

        StudioTheme.bindTouch(this, wrapper, 24) {
            when (val cur = editState) {
                is EditState.Swapping -> {
                    if (cur.fromSlot == slotIdx) {
                        editState = EditState.Browsing
                    } else {
                        draftConfig = config.swapSlots(cur.fromSlot, slotIdx)
                        editState = EditState.Browsing
                    }
                    renderCustomizeUi(animate = true)
                }
                is EditState.Selected -> {
                    editState = when {
                        cur.slot == slotIdx -> EditState.Browsing
                        app == null -> EditState.Picking(slotIdx)
                        else -> EditState.Selected(slotIdx)
                    }
                    renderCustomizeUi(animate = true)
                }
                is EditState.Picking -> {
                    editState = if (cur.slot == slotIdx) EditState.Browsing else EditState.Picking(slotIdx)
                    renderCustomizeUi(animate = true)
                }
                is EditState.Browsing, is EditState.PickingHero -> {
                    editState = if (app == null) EditState.Picking(slotIdx) else EditState.Selected(slotIdx)
                    renderCustomizeUi(animate = true)
                }
                is EditState.None -> Unit
            }
        }
        return wrapper
    }

    private fun rebuildEditFooter(config: HomeConfig) {
        val bar = editFooter ?: return
        bar.removeAllViews()

        val byPkg = installedApps.associateBy { it.packageName }
        when (val st = editState) {
            is EditState.Selected -> {
                val app = config.slots.getOrNull(st.slot)?.let { byPkg[it] }
                val actionCard = StudioTheme.row(this).apply {
                    background = StudioTheme.surface(
                        this@StudioActivity,
                        StudioTheme.CARD_TOP,
                        StudioTheme.CARD_BOT,
                        StudioTheme.YELLOW,
                        18,
                        strokeDp = 2,
                    )
                    setPadding(
                        StudioTheme.dp(this@StudioActivity, 20),
                        StudioTheme.dp(this@StudioActivity, 8),
                        StudioTheme.dp(this@StudioActivity, 14),
                        StudioTheme.dp(this@StudioActivity, 8),
                    )
                }
                if (app?.icon != null) {
                    actionCard.addView(
                        ImageView(this).apply { setImageDrawable(app.icon) },
                        LinearLayout.LayoutParams(StudioTheme.dp(this, 34), StudioTheme.dp(this, 34)).apply {
                            rightMargin = StudioTheme.dp(this@StudioActivity, 12)
                        },
                    )
                }
                actionCard.addView(
                    StudioTheme.label(this, app?.label ?: "Selected tile", 18f, StudioTheme.WHITE, bold = true, singleLine = true),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )

                val replaceBtn = editActionPill("Replace app", StudioTheme.YELLOW, StudioTheme.INK) {
                    editState = EditState.Picking(st.slot)
                    renderCustomizeUi(animate = true)
                }
                actionCard.addView(replaceBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 44)).apply {
                    rightMargin = StudioTheme.dp(this@StudioActivity, 10)
                })

                val swapBtn = editActionPill("⇄  Swap", StudioTheme.TOOL_TOP, StudioTheme.CYAN) {
                    editState = EditState.Swapping(st.slot)
                    renderCustomizeUi(animate = true)
                }
                actionCard.addView(swapBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 44)).apply {
                    rightMargin = StudioTheme.dp(this@StudioActivity, 10)
                })

                val removeBtn = editActionPill("Remove", StudioTheme.TOOL_TOP, StudioTheme.RED) {
                    draftConfig = config.withSlot(st.slot, null)
                    editState = EditState.Browsing
                    renderCustomizeUi(animate = true)
                }
                actionCard.addView(removeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 44)).apply {
                    rightMargin = StudioTheme.dp(this@StudioActivity, 10)
                })

                val closeBtn = editActionPill("✕", StudioTheme.TOOL_TOP, StudioTheme.MUTED) {
                    editState = EditState.Browsing
                    renderCustomizeUi(animate = true)
                }
                actionCard.addView(closeBtn, LinearLayout.LayoutParams(StudioTheme.dp(this, 44), StudioTheme.dp(this, 44)))

                bar.addView(actionCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(this, 60)))
            }

            is EditState.Swapping -> {
                val label = config.slots.getOrNull(st.fromSlot)?.let { byPkg[it]?.label } ?: "tile"
                bar.addView(
                    StudioTheme.label(this, "⇄  Tap any other spot on the grid to place $label.", 16f, StudioTheme.CYAN, bold = true),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                bar.addView(
                    editActionPill("Cancel swap", StudioTheme.TOOL_TOP, StudioTheme.WHITE) {
                        editState = EditState.Browsing
                        renderCustomizeUi(animate = true)
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 46)),
                )
            }

            is EditState.Picking -> {
                bar.addView(
                    StudioTheme.label(this, "Tap an app on the left to put it in the highlighted spot.", 16f, StudioTheme.SUBTITLE),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                bar.addView(
                    editActionPill("Back", StudioTheme.TOOL_TOP, StudioTheme.WHITE) {
                        editState = EditState.Browsing
                        renderCustomizeUi(animate = true)
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 46)),
                )
            }

            else -> {
                bar.addView(
                    StudioTheme.label(this, "Tap the big left card to change your primary app.  All Apps stays bottom-right.", 15f, StudioTheme.MUTED),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                bar.addView(footerTool("Reset to defaults", subtle = true) {
                    draftHeroPackage = null
                    val autoHero = activeHeroPackage(null)
                    draftConfig = HomeConfig.fromOrdered(
                        AppCatalog.defaultPinned(installedApps, heroPackage = autoHero),
                        HomeLayout.THREE_APPS,
                    )
                    editState = EditState.Browsing
                    renderCustomizeUi(animate = true)
                })
            }
        }
    }

    private fun editActionPill(text: String, bgColor: Int, textColor: Int, onClick: () -> Unit): TextView =
        StudioTheme.label(this, text, 16f, textColor, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(this@StudioActivity, bgColor, bgColor, StudioTheme.TOOL_STROKE, 14)
            setPadding(StudioTheme.dp(this@StudioActivity, 18), 0, StudioTheme.dp(this@StudioActivity, 18), 0)
            StudioTheme.bindTouch(this@StudioActivity, this, 14, onClick)
        }

    private fun resolveActiveHero(heroPref: String? = prefs.primaryHeroPackage): HeroResolution =
        AppCatalog.resolveHero(
            preferredHeroPackage = heroPref,
            preferredOpenRide = prefs.preferredOpenRide,
            installed = installedApps,
            apiLevel = Build.VERSION.SDK_INT,
        )

    private fun activeHeroPackage(heroPref: String? = prefs.primaryHeroPackage): String? =
        (resolveActiveHero(heroPref) as? HeroResolution.Resolved)?.app?.packageName

    private fun applyHeroSelection(selectedPkg: String?, config: HomeConfig) {
        draftHeroPackage = selectedPkg
        val newResolvedPkg = activeHeroPackage(selectedPkg)
        val excluded = AppCatalog.heroExcludedPackages(newResolvedPkg)
        var nextConfig = config
        if (excluded.isNotEmpty()) {
            // Remove the newly promoted hero app from any right-shelf slot so it never appears twice
            val cleanedSlots = config.slots.map { slotPkg -> if (slotPkg in excluded) null else slotPkg }
            nextConfig = config.copy(slots = cleanedSlots)
        }
        draftConfig = nextConfig
        editState = EditState.Browsing
        renderCustomizeUi(animate = true)
    }

    private fun rebuildHeroPrimaryPicker(config: HomeConfig) {
        val shelf = shelfContainer ?: return
        shelf.removeAllViews()

        val panel = StudioTheme.column(this).apply {
            background = StudioTheme.surface(
                this@StudioActivity,
                StudioTheme.MODAL_BG,
                StudioTheme.BG_BOT,
                StudioTheme.YELLOW,
                24,
                strokeDp = 2,
            )
            setPadding(
                StudioTheme.dp(this@StudioActivity, 22),
                StudioTheme.dp(this@StudioActivity, 18),
                StudioTheme.dp(this@StudioActivity, 22),
                StudioTheme.dp(this@StudioActivity, 18),
            )
        }

        val top = StudioTheme.row(this).apply {
            setPadding(0, 0, 0, StudioTheme.dp(this@StudioActivity, 12))
        }
        val titleCol = StudioTheme.column(this)
        titleCol.addView(StudioTheme.label(this, "Choose primary app", 22f, StudioTheme.WHITE, bold = true))
        titleCol.addView(
            StudioTheme.label(this, "Opens when you tap the big left card.", 14f, StudioTheme.MUTED).apply {
                setPadding(0, StudioTheme.dp(this@StudioActivity, 2), 0, 0)
            },
        )
        top.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val closeBtn = StudioTheme.label(this, "✕", 17f, StudioTheme.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(this@StudioActivity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 12)
        }
        StudioTheme.bindTouch(this, closeBtn, 12) {
            editState = EditState.Browsing
            renderCustomizeUi(animate = true)
        }
        top.addView(closeBtn, LinearLayout.LayoutParams(StudioTheme.dp(this, 42), StudioTheme.dp(this, 42)))
        panel.addView(top)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = true }
        val listCol = StudioTheme.column(this)

        // First option: Automatic
        val isAutoSelected = draftHeroPackage == null
        listCol.addView(
            primaryPickerRow(
                label = "✨  Automatic",
                meta = "Default",
                icon = null,
                selected = isAutoSelected,
            ) {
                applyHeroSelection(null, config)
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = StudioTheme.dp(this@StudioActivity, 8)
            },
        )

        val candidates = AppCatalog.primaryHeroCandidates(installedApps)
        for (app in candidates) {
            val isSelected = draftHeroPackage != null && (
                draftHeroPackage == app.packageName ||
                    (AppCatalog.isOpenRidePackage(draftHeroPackage!!) && AppCatalog.isOpenRidePackage(app.packageName))
                )
            val displayLabel = if (AppCatalog.isOpenRidePackage(app.packageName)) "OpenRide" else app.label
            val meta = app.subtitle ?: app.category.title
            listCol.addView(
                primaryPickerRow(
                    label = displayLabel,
                    meta = meta,
                    icon = app.icon,
                    selected = isSelected,
                ) {
                    applyHeroSelection(app.packageName, config)
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(this@StudioActivity, 8)
                },
            )
        }

        scroll.addView(listCol)
        panel.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        shelf.addView(panel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
    }

    private fun primaryPickerRow(
        label: String,
        meta: String,
        icon: android.graphics.drawable.Drawable?,
        selected: Boolean,
        onClick: () -> Unit,
    ): LinearLayout {
        val row = StudioTheme.row(this).apply {
            background = StudioTheme.surface(
                this@StudioActivity,
                if (selected) StudioTheme.HERO_TOP else StudioTheme.CARD_TOP,
                StudioTheme.CARD_BOT,
                if (selected) StudioTheme.YELLOW else StudioTheme.CARD_STROKE,
                14,
                strokeDp = if (selected) 2 else 1,
            )
            setPadding(
                StudioTheme.dp(this@StudioActivity, 14),
                StudioTheme.dp(this@StudioActivity, 11),
                StudioTheme.dp(this@StudioActivity, 14),
                StudioTheme.dp(this@StudioActivity, 11),
            )
        }
        if (icon != null) {
            row.addView(
                ImageView(this).apply { setImageDrawable(icon) },
                LinearLayout.LayoutParams(StudioTheme.dp(this, 30), StudioTheme.dp(this, 30)).apply {
                    rightMargin = StudioTheme.dp(this@StudioActivity, 12)
                },
            )
        }
        row.addView(
            StudioTheme.label(
                this,
                label,
                16f,
                if (selected) StudioTheme.YELLOW else StudioTheme.WHITE,
                bold = true,
                singleLine = true,
            ),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        row.addView(
            StudioTheme.label(
                this,
                if (selected) "✓  Selected" else meta,
                13f,
                if (selected) StudioTheme.YELLOW else StudioTheme.MUTED,
                bold = selected,
                singleLine = true,
            ),
        )
        StudioTheme.bindTouch(this, row, 14, onClick)
        return row
    }

    private fun rebuildHero(
        report: BikeHealthReport,
        editing: Boolean = false,
        heroSelected: Boolean = false,
    ) {
        val hero = heroContainer ?: return
        val existingWheel = flywheel ?: FlywheelView(this).also { flywheel = it }
        (existingWheel.parent as? FrameLayout)?.removeView(existingWheel)
        hero.removeAllViews()
        hero.alpha = if (editing && !heroSelected) 0.92f else 1f
        hero.background = StudioTheme.surface(
            this,
            StudioTheme.HERO_TOP,
            StudioTheme.HERO_BOT,
            if (heroSelected) StudioTheme.YELLOW else StudioTheme.PURPLE,
            30,
            strokeDp = if (heroSelected) 2 else 1,
        )
        existingWheel.setAnimating(!editing)
        hero.addView(existingWheel, FrameLayout.LayoutParams(-1, -1))

        val content = StudioTheme.column(this).apply {
            gravity = Gravity.BOTTOM
            setPadding(
                StudioTheme.dp(this@StudioActivity, 36),
                StudioTheme.dp(this@StudioActivity, 30),
                StudioTheme.dp(this@StudioActivity, 36),
                StudioTheme.dp(this@StudioActivity, 34),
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
                        ImageView(this).apply { setImageDrawable(iconDrawable) },
                        LinearLayout.LayoutParams(StudioTheme.dp(this, 50), StudioTheme.dp(this, 50)).apply {
                            rightMargin = StudioTheme.dp(this@StudioActivity, 14)
                        },
                    )
                }
                val titleSize = if (app.label.length > 11) 52f else 62f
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
                content.addView(StudioTheme.label(this, resolution.subtitle, 22f, StudioTheme.SUBTITLE))

                val actions = StudioTheme.row(this).apply {
                    setPadding(0, StudioTheme.dp(this@StudioActivity, 26), 0, 0)
                }
                val cta = StudioTheme.label(this, resolution.ctaLabel, 21f, StudioTheme.INK, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = StudioTheme.surface(this@StudioActivity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 18)
                    setPadding(StudioTheme.dp(this@StudioActivity, 26), 0, StudioTheme.dp(this@StudioActivity, 26), 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                actions.addView(
                    cta,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 60)),
                )
                content.addView(actions)
            }

            is HeroResolution.ChoosePrimary -> {
                headingRow.addView(StudioTheme.label(this, "Choose primary app", 48f, StudioTheme.WHITE, bold = true))
                content.addView(headingRow)
                content.addView(
                    StudioTheme.label(this, "Pick your go-to riding or streaming app for this spot.", 21f, StudioTheme.SUBTITLE),
                )
                val actions = StudioTheme.row(this).apply {
                    setPadding(0, StudioTheme.dp(this@StudioActivity, 26), 0, 0)
                }
                val cta = StudioTheme.label(this, "Choose App  →", 21f, StudioTheme.INK, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = StudioTheme.surface(this@StudioActivity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 18)
                    setPadding(StudioTheme.dp(this@StudioActivity, 26), 0, StudioTheme.dp(this@StudioActivity, 26), 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                actions.addView(
                    cta,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 60)),
                )
                content.addView(actions)
            }
        }

        hero.addView(content, FrameLayout.LayoutParams(-1, -1))
        if (editing) {
            val changePill = StudioTheme.label(
                this,
                if (heroSelected) "✓  Choosing primary app" else "✎  Change primary app",
                15f,
                StudioTheme.YELLOW,
                bold = true,
            ).apply {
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
            hero.setOnLongClickListener(null)
            hero.isLongClickable = false
            StudioTheme.bindTouch(this, hero, 30) {
                editState = if (editState is EditState.PickingHero) EditState.Browsing else EditState.PickingHero
                renderCustomizeUi(animate = true)
            }
        } else {
            when (resolution) {
                is HeroResolution.Resolved -> {
                    val app = resolution.app
                    hero.contentDescription = "${app.label}, ${resolution.ctaLabel}"
                    StudioTheme.bindTouch(this, hero, 30) {
                        val intent = AppCatalog.launchIntent(packageManager, app)
                        if (intent != null) {
                            openIntent(intent, app.label)
                        } else {
                            Toast.makeText(this, "${app.label} couldn't open", Toast.LENGTH_SHORT).show()
                        }
                    }
                    StudioTheme.bindLongPress(hero) {
                        openAppInfo(app.packageName, app.label)
                    }
                }
                is HeroResolution.ChoosePrimary -> {
                    hero.contentDescription = "Choose primary app"
                    hero.setOnLongClickListener(null)
                    hero.isLongClickable = false
                    StudioTheme.bindTouch(this, hero, 30) {
                        enterCustomize(pickHero = true)
                    }
                }
            }
        }
    }

    private fun rebuildShelf() {
        val shelf = shelfContainer ?: return
        shelf.removeAllViews()

        val config = currentHomeConfig()
        val byPkg = installedApps.associateBy { it.packageName }
        val compactGrid = config.layout == HomeLayout.THREE_APPS

        val cells = mutableListOf<View>()
        config.visibleSlots().forEachIndexed { slotIdx, pkg ->
            val app = pkg?.let { byPkg[it] }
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

    private fun buildAppTileVisual(
        app: InstalledApp,
        large: Boolean,
        strokeColor: Int = StudioTheme.CARD_STROKE,
        strokeDp: Int = 1,
        selectedTint: Boolean = false,
    ): LinearLayout {
        val topBg = if (selectedTint) StudioTheme.HERO_TOP else StudioTheme.CARD_TOP
        if (large) {
            val tile = StudioTheme.column(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = StudioTheme.surface(
                    this@StudioActivity,
                    topBg,
                    StudioTheme.CARD_BOT,
                    strokeColor,
                    24,
                    strokeDp = strokeDp,
                )
                setPadding(
                    StudioTheme.dp(this@StudioActivity, 26),
                    StudioTheme.dp(this@StudioActivity, 20),
                    StudioTheme.dp(this@StudioActivity, 24),
                    StudioTheme.dp(this@StudioActivity, 20),
                )
            }
            if (app.icon != null) {
                val iv = ImageView(this).apply { setImageDrawable(app.icon) }
                tile.addView(
                    iv,
                    LinearLayout.LayoutParams(StudioTheme.dp(this, 54), StudioTheme.dp(this, 54)).apply {
                        bottomMargin = StudioTheme.dp(this@StudioActivity, 14)
                    },
                )
            }
            tile.addView(StudioTheme.label(this, app.label, 24f, app.accentColor, bold = true, singleLine = true))
            app.subtitle?.let { sub ->
                tile.addView(
                    StudioTheme.label(this, sub, 15f, StudioTheme.MUTED, singleLine = true).apply {
                        setPadding(0, StudioTheme.dp(this@StudioActivity, 2), 0, 0)
                    },
                )
            }
            return tile
        }

        val tile = StudioTheme.row(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = StudioTheme.surface(
                this@StudioActivity,
                topBg,
                StudioTheme.CARD_BOT,
                strokeColor,
                24,
                strokeDp = strokeDp,
            )
            setPadding(
                StudioTheme.dp(this@StudioActivity, 20),
                StudioTheme.dp(this@StudioActivity, 12),
                StudioTheme.dp(this@StudioActivity, 16),
                StudioTheme.dp(this@StudioActivity, 12),
            )
        }
        if (app.icon != null) {
            val iv = ImageView(this).apply { setImageDrawable(app.icon) }
            tile.addView(
                iv,
                LinearLayout.LayoutParams(StudioTheme.dp(this, 44), StudioTheme.dp(this, 44)).apply {
                    rightMargin = StudioTheme.dp(this@StudioActivity, 14)
                },
            )
        }
        val textCol = StudioTheme.column(this).apply {
            addView(StudioTheme.label(this@StudioActivity, app.label, 21f, app.accentColor, bold = true, singleLine = true))
            app.subtitle?.let { sub ->
                addView(StudioTheme.label(this@StudioActivity, sub, 13f, StudioTheme.MUTED, singleLine = true))
            }
        }
        tile.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return tile
    }

    private fun appGridTile(app: InstalledApp, slotIdx: Int, large: Boolean): LinearLayout {
        val tile = buildAppTileVisual(app, large)
        StudioTheme.bindTouch(this, tile, 24) {
            val intent = AppCatalog.launchIntent(packageManager, app)
            if (intent != null) {
                openIntent(intent, app.label)
            } else {
                Toast.makeText(this, "${app.label} couldn't open", Toast.LENGTH_SHORT).show()
            }
        }
        StudioTheme.bindLongPress(tile) { openTileQuickActions(app, slotIdx) }
        return tile
    }

    private fun emptyHomeSlotTile(slotIdx: Int, large: Boolean): LinearLayout =
        StudioTheme.column(this).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.dashedSurface(
                this@StudioActivity,
                StudioTheme.TOOL_TOP,
                StudioTheme.TOOL_BOT,
                StudioTheme.TOOL_STROKE,
                24,
                strokeDp = 1,
            )
            addView(
                StudioTheme.label(this@StudioActivity, "＋  Add app", if (large) 19f else 17f, StudioTheme.MUTED, bold = true).apply {
                    gravity = Gravity.CENTER
                },
            )
            StudioTheme.bindTouch(this@StudioActivity, this, 24) {
                enterCustomize(initialPickingSlot = slotIdx)
            }
        }

    private fun openTileQuickActions(app: InstalledApp, slotIdx: Int) {
        val current = currentHomeConfig()
        val used = current.visibleSlots().filterNotNull().toSet()
        val replacements = AppCatalog.shelfCandidates(
            installedApps,
            excludePackages = used,
            heroPackage = activeHeroPackage(),
        ).filter { it.category != AppCategory.TOOLS }
        StudioDialogs.showTileQuickActions(
            activity = this,
            app = app,
            replacements = replacements,
            onReplace = { replacement ->
                prefs.saveHomeConfig(current.withSlot(slotIdx, replacement.packageName))
                dismissUndoBar()
                refreshState()
            },
            onAppInfo = { openAppInfo(app.packageName, app.label) },
            onRemove = {
                val hadCustom = prefs.hasCustomHomeConfig()
                prefs.saveHomeConfig(current.withSlot(slotIdx, null))
                showUndoBar("Removed ${app.label} from Home", previousConfig = current, hadCustomConfig = hadCustom)
                refreshState()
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
        val installedSet = installedApps.map { it.packageName }.toSet()
        return prefs.loadHomeConfig(defaults).sanitized(installedSet)
    }

    private fun showUndoBar(message: String, previousConfig: HomeConfig, hadCustomConfig: Boolean) {
        mainHandler.removeCallbacks(hideUndoRunnable)
        undoPreviousConfig = previousConfig
        undoHadCustomConfig = hadCustomConfig
        undoMessage?.text = message
        undoBar?.visibility = View.VISIBLE
        mainHandler.postDelayed(hideUndoRunnable, 8_000L)
    }

    private fun dismissUndoBar() {
        mainHandler.removeCallbacks(hideUndoRunnable)
        undoPreviousConfig = null
        undoBar?.visibility = View.INVISIBLE
    }

    private fun allAppsTile(large: Boolean, lockedForEdit: Boolean = false): View {
        val inner: LinearLayout = if (large) {
            StudioTheme.column(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = StudioTheme.surface(
                    this@StudioActivity,
                    StudioTheme.TOOL_TOP,
                    StudioTheme.CARD_BOT,
                    StudioTheme.TOOL_STROKE,
                    24,
                )
                setPadding(
                    StudioTheme.dp(this@StudioActivity, 26),
                    StudioTheme.dp(this@StudioActivity, 20),
                    StudioTheme.dp(this@StudioActivity, 24),
                    StudioTheme.dp(this@StudioActivity, 20),
                )
                addView(
                    StudioTheme.label(this@StudioActivity, "⊞", 40f, StudioTheme.MUTED, bold = true).apply {
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    },
                    LinearLayout.LayoutParams(StudioTheme.dp(this@StudioActivity, 54), StudioTheme.dp(this@StudioActivity, 54)).apply {
                        bottomMargin = StudioTheme.dp(this@StudioActivity, 14)
                    },
                )
                addView(StudioTheme.label(this@StudioActivity, "All Apps", 24f, StudioTheme.SUBTITLE, bold = true, singleLine = true))
                addView(
                    StudioTheme.label(this@StudioActivity, "${installedApps.size} installed", 15f, StudioTheme.MUTED, singleLine = true).apply {
                        setPadding(0, StudioTheme.dp(this@StudioActivity, 2), 0, 0)
                    },
                )
            }
        } else {
            StudioTheme.row(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = StudioTheme.surface(
                    this@StudioActivity,
                    StudioTheme.TOOL_TOP,
                    StudioTheme.CARD_BOT,
                    StudioTheme.TOOL_STROKE,
                    24,
                )
                setPadding(
                    StudioTheme.dp(this@StudioActivity, 20),
                    StudioTheme.dp(this@StudioActivity, 12),
                    StudioTheme.dp(this@StudioActivity, 16),
                    StudioTheme.dp(this@StudioActivity, 12),
                )
                addView(
                    StudioTheme.label(this@StudioActivity, "⊞", 32f, StudioTheme.MUTED, bold = true).apply {
                        gravity = Gravity.CENTER
                    },
                    LinearLayout.LayoutParams(StudioTheme.dp(this@StudioActivity, 44), StudioTheme.dp(this@StudioActivity, 44)).apply {
                        rightMargin = StudioTheme.dp(this@StudioActivity, 14)
                    },
                )
                val textCol = StudioTheme.column(this@StudioActivity).apply {
                    addView(StudioTheme.label(this@StudioActivity, "All Apps", 21f, StudioTheme.SUBTITLE, bold = true, singleLine = true))
                    addView(StudioTheme.label(this@StudioActivity, "${installedApps.size} installed", 13f, StudioTheme.MUTED, singleLine = true))
                }
                addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        }

        if (!lockedForEdit) {
            StudioTheme.bindTouch(this, inner, 24) {
                allAppsOverlay = StudioDialogs.showAllApps(
                    activity = this@StudioActivity,
                    apps = installedApps,
                    onLaunch = { app ->
                        val intent = AppCatalog.launchIntent(packageManager, app)
                        if (intent != null) openIntent(intent, app.label)
                    },
                    onAppInfo = { app -> openAppInfo(app.packageName, app.label) },
                    onGetApps = { handleGetApps() },
                )
            }
            return inner
        }

        inner.alpha = 0.72f
        return FrameLayout(this).apply {
            addView(inner, FrameLayout.LayoutParams(-1, -1))
            val lock = StudioTheme.label(this@StudioActivity, "🔒", 13f, StudioTheme.MUTED).apply {
                gravity = Gravity.CENTER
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

    private fun openBikeHealth(report: BikeHealthReport, focusReturnToStock: Boolean) {
        StudioDialogs.showBikeHealth(
            activity = this,
            report = report,
            preferredOpenRide = prefs.preferredOpenRide,
            focusReturnToStock = focusReturnToStock,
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
                    "App info",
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
            onOpenStorageSettings = {
                try {
                    startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                } catch (_: Exception) {
                    openIntent(Intent(Settings.ACTION_SETTINGS), "Storage Settings")
                }
            },
            onOpenAfferFreeInfo = { openAppInfo(AppCatalog.PKG_AFFERFREE, "AfferFree") },
            onOpenUpdates = { openUpdatesDialog() },
        )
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

    private fun triggerUpdateCheck() {
        if (checkingUpdates) return
        checkingUpdates = true
        renderUpdatesUi()
        updateExecutor.execute {
            val fresh = AppUpdateEngine.checkInstalledApps(this, prefs)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                updateStatuses = fresh
                checkingUpdates = false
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
                triggerUpdateCheck()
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
            onGetApps = {
                handleGetApps()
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
                text = if (available == 1) "↑  1 update" else "↑  $available updates"
                setTextColor(StudioTheme.YELLOW)
                background = StudioTheme.surface(
                    this@StudioActivity,
                    StudioTheme.HERO_TOP,
                    StudioTheme.TOOL_BOT,
                    StudioTheme.YELLOW,
                    14,
                )
            } else {
                text = "Updates"
                setTextColor(StudioTheme.WHITE)
                background = StudioTheme.surface(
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
    }

    private fun handleGetApps() {
        val stores = AppCatalog.installedAppStores(installedApps)
        if (stores.size == 1) {
            launchAppStore(stores.first())
        } else {
            StudioDialogs.showGetAppsSheet(this, stores) { store ->
                launchAppStore(store)
            }
        }
    }

    private fun launchAppStore(store: InstalledApp) {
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
        pill.text = if (btName == null) "🎧  Headphones" else "🎧  $btName"
        pill.setTextColor(if (btName == null) StudioTheme.WHITE else StudioTheme.GREEN)
    }

    private fun headerPill(text: String, color: Int, onClick: () -> Unit): TextView =
        StudioTheme.label(this, text, 16f, color, bold = true, singleLine = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(this@StudioActivity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 14)
            setPadding(StudioTheme.dp(this@StudioActivity, 18), 0, StudioTheme.dp(this@StudioActivity, 18), 0)
            StudioTheme.bindTouch(this@StudioActivity, this, 14, onClick)
        }

    private fun footerTool(title: String, subtle: Boolean = false, onClick: () -> Unit): TextView =
        StudioTheme.label(this, title, if (subtle) 15f else 17f, if (subtle) StudioTheme.MUTED else StudioTheme.WHITE).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(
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
