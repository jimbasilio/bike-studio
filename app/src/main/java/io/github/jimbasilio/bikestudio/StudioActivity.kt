package io.github.jimbasilio.bikestudio

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class StudioActivity : Activity() {
    private lateinit var prefs: StudioPreferences
    private lateinit var apkInstaller: ApkInstaller
    private val updateExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var flywheel: FlywheelView? = null
    private var healthPill: TextView? = null
    private var updatesPill: TextView? = null
    private var headphonesPill: TextView? = null
    private var heroContainer: FrameLayout? = null
    private var shelfContainer: LinearLayout? = null
    private var undoBar: LinearLayout? = null
    private var undoMessage: TextView? = null
    private var undoPreviousPins: List<String>? = null
    private var undoHadCustomPins: Boolean = false
    private val hideUndoRunnable = Runnable { dismissUndoBar() }

    private var installedApps: List<InstalledApp> = emptyList()
    private var healthReport: BikeHealthReport? = null
    private var updateStatuses: List<AppUpdateStatus> = emptyList()
    private var checkingUpdates = false
    private var updateDialog: UpdateDialogController? = null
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
        } catch (ex: Exception) {
            renderSafeMode(ex.message)
        }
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
        apkInstaller.shutdown()
        updateExecutor.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Stay on the HOME launcher when Back is pressed.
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

        // Top hardware / status header (single entry point per destination)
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
        page.addView(header)

        // Main two-zone grid: Left Ride Hero (~60%) + Right Pinned App Shelf (~40%)
        val grid = StudioTheme.row(this).apply {
            gravity = Gravity.FILL_VERTICAL
        }
        heroContainer = FrameLayout(this).apply {
            background = StudioTheme.surface(this@StudioActivity, StudioTheme.HERO_TOP, StudioTheme.HERO_BOT, StudioTheme.PURPLE, 30)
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

        // Clean bottom footer above HUD safe zone (with left-aligned Undo banner when an app is removed)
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
                val prev = undoPreviousPins
                if (prev != null) {
                    if (undoHadCustomPins) {
                        prefs.setPinnedPackages(prev)
                    } else {
                        prefs.clearCustomPins()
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
            StudioDialogs.showCustomize(this, prefs, installedApps) { refreshState() }
        })
        page.addView(footer)

        setContentView(page)
    }

    private fun refreshState() {
        installedApps = AppCatalog.discoverInstalled(packageManager)
        val report = BikeHealth.inspect(this, prefs)
        healthReport = report

        val (pillText, pillAccent) = when {
            report.guardState != GuardState.PROTECTED -> report.guardState.badge to report.guardState.accent
            report.storage.level == StorageLevel.CRITICAL ->
                "●  Storage critical  ·  ${report.storage.formattedFree()}" to StudioTheme.RED
            report.storage.level == StorageLevel.LOW ->
                "●  Low storage  ·  ${report.storage.formattedFree()}" to StudioTheme.YELLOW
            else -> report.guardState.badge to report.guardState.accent
        }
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

        rebuildHero(report)
        rebuildShelf()
    }

    private fun rebuildHero(report: BikeHealthReport) {
        val hero = heroContainer ?: return
        val existingWheel = flywheel ?: FlywheelView(this).also { flywheel = it }
        (existingWheel.parent as? FrameLayout)?.removeView(existingWheel)
        hero.removeAllViews()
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

        val resolved = report.resolvedOpenRide(prefs.preferredOpenRide)
        val openRidePkg = resolved?.first
        val activeVariant = resolved?.second
        val headingRow = StudioTheme.row(this)
        if (openRidePkg != null) {
            try {
                val icon = ImageView(this).apply {
                    setImageDrawable(packageManager.getApplicationIcon(openRidePkg))
                }
                headingRow.addView(
                    icon,
                    LinearLayout.LayoutParams(StudioTheme.dp(this, 50), StudioTheme.dp(this, 50)).apply {
                        rightMargin = StudioTheme.dp(this@StudioActivity, 14)
                    },
                )
            } catch (_: Exception) {
            }
        }
        val heroTitle = if (openRidePkg != null) "OpenRide" else "Ready to Ride"
        headingRow.addView(StudioTheme.label(this, heroTitle, 64f, StudioTheme.WHITE, bold = true))
        if (activeVariant == OpenRideVariant.BETA) {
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

        val subtitleText = if (openRidePkg != null) {
            "Guided classes with live ride stats"
        } else {
            "Install OpenRide in Updates for guided classes, or open Grupetto for ride stats"
        }
        content.addView(StudioTheme.label(this, subtitleText, 22f, StudioTheme.SUBTITLE))

        val actions = StudioTheme.row(this).apply {
            setPadding(0, StudioTheme.dp(this@StudioActivity, 26), 0, 0)
        }

        if (openRidePkg != null) {
            val launchName = if (activeVariant == OpenRideVariant.BETA) "OpenRide Beta" else "OpenRide"
            val takeClass = StudioTheme.label(this, "Take a Class  →", 21f, StudioTheme.INK, bold = true).apply {
                gravity = Gravity.CENTER
                background = StudioTheme.surface(this@StudioActivity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 18)
                setPadding(StudioTheme.dp(this@StudioActivity, 26), 0, StudioTheme.dp(this@StudioActivity, 26), 0)
            }
            StudioTheme.bindTouch(this, takeClass, 18) {
                launchPackage(openRidePkg, "dev.digitalducktape.openride.MainActivity", launchName)
            }
            actions.addView(
                takeClass,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(this, 60)),
            )
        }
        content.addView(actions)

        hero.addView(content, FrameLayout.LayoutParams(-1, -1))
        if (openRidePkg != null) {
            val launchName = if (activeVariant == OpenRideVariant.BETA) "OpenRide Beta" else "OpenRide"
            StudioTheme.bindTouch(this, hero, 30) {
                launchPackage(openRidePkg, "dev.digitalducktape.openride.MainActivity", launchName)
            }
        }
    }

    private fun rebuildShelf() {
        val shelf = shelfContainer ?: return
        shelf.removeAllViews()

        val byPkg = installedApps.associateBy { it.packageName }
        val pinnedPkgs = if (prefs.hasCustomPins()) {
            prefs.pinnedPackages().filter { byPkg.containsKey(it) }
        } else {
            AppCatalog.defaultPinned(installedApps)
        }
        val pinnedApps = pinnedPkgs.mapNotNull { byPkg[it] }.take(StudioPreferences.MAX_PINS)

        // Adaptive grid: 2x2 (up to 3 pinned apps + All Apps) by default; expands to 2x3 when 4-5 apps are pinned.
        val compactGrid = pinnedApps.size <= 3
        val slots = mutableListOf<View>()
        for (app in pinnedApps) {
            slots.add(appGridTile(app, large = compactGrid))
        }
        if (slots.isEmpty()) {
            slots.add(addPinPlaceholderTile())
        }
        slots.add(allAppsTile(large = compactGrid))

        val rows = if (slots.size <= 2) {
            slots.map { listOf(it) }
        } else {
            slots.chunked(2)
        }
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

    private fun appGridTile(app: InstalledApp, large: Boolean): LinearLayout {
        if (large) {
            val tile = StudioTheme.column(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = StudioTheme.surface(
                    this@StudioActivity,
                    StudioTheme.CARD_TOP,
                    StudioTheme.CARD_BOT,
                    StudioTheme.CARD_STROKE,
                    24,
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
            StudioTheme.bindTouch(this, tile, 24) {
                val intent = AppCatalog.launchIntent(packageManager, app)
                if (intent != null) {
                    openIntent(intent, app.label)
                } else {
                    Toast.makeText(this, "${app.label} couldn't open", Toast.LENGTH_SHORT).show()
                }
            }
            StudioTheme.bindLongPress(tile) { openTileQuickActions(app) }
            return tile
        }

        val tile = StudioTheme.row(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = StudioTheme.surface(
                this@StudioActivity,
                StudioTheme.CARD_TOP,
                StudioTheme.CARD_BOT,
                StudioTheme.CARD_STROKE,
                24,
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
        StudioTheme.bindTouch(this, tile, 24) {
            val intent = AppCatalog.launchIntent(packageManager, app)
            if (intent != null) {
                openIntent(intent, app.label)
            } else {
                Toast.makeText(this, "${app.label} couldn't open", Toast.LENGTH_SHORT).show()
            }
        }
        StudioTheme.bindLongPress(tile) { openTileQuickActions(app) }
        return tile
    }

    private fun openTileQuickActions(app: InstalledApp) {
        val currentPins = currentPinnedPackages()
        val replacements = installedApps.filter { candidate ->
            candidate.packageName !in currentPins &&
                candidate.packageName != AppCatalog.PKG_OPENRIDE &&
                candidate.packageName != AppCatalog.PKG_OPENRIDE_BETA &&
                candidate.category != AppCategory.TOOLS
        }
        StudioDialogs.showTileQuickActions(
            activity = this,
            app = app,
            replacements = replacements,
            onReplace = { replacement ->
                val updated = AppCatalog.replacePinned(currentPins, app.packageName, replacement.packageName)
                prefs.setPinnedPackages(updated)
                dismissUndoBar()
                refreshState()
            },
            onRemove = {
                val hadCustom = prefs.hasCustomPins()
                val updated = AppCatalog.removePinned(currentPins, app.packageName)
                prefs.setPinnedPackages(updated)
                showUndoBar("Removed ${app.label} from Home", previousPins = currentPins, hadCustomPins = hadCustom)
                refreshState()
            },
        )
    }

    private fun currentPinnedPackages(): List<String> {
        val byPkg = installedApps.associateBy { it.packageName }
        return if (prefs.hasCustomPins()) {
            prefs.pinnedPackages().filter { byPkg.containsKey(it) }
        } else {
            AppCatalog.defaultPinned(installedApps)
        }
    }

    private fun showUndoBar(message: String, previousPins: List<String>, hadCustomPins: Boolean) {
        mainHandler.removeCallbacks(hideUndoRunnable)
        undoPreviousPins = previousPins
        undoHadCustomPins = hadCustomPins
        undoMessage?.text = message
        undoBar?.visibility = View.VISIBLE
        mainHandler.postDelayed(hideUndoRunnable, 8_000L)
    }

    private fun dismissUndoBar() {
        mainHandler.removeCallbacks(hideUndoRunnable)
        undoPreviousPins = null
        undoBar?.visibility = View.INVISIBLE
    }

    private fun addPinPlaceholderTile(): LinearLayout =
        StudioTheme.column(this).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(
                this@StudioActivity,
                StudioTheme.TOOL_TOP,
                StudioTheme.TOOL_BOT,
                StudioTheme.TOOL_STROKE,
                24,
            )
            addView(StudioTheme.label(this@StudioActivity, "+  Pin App", 20f, StudioTheme.MUTED, bold = true))
            StudioTheme.bindTouch(this@StudioActivity, this, 24) {
                StudioDialogs.showCustomize(this@StudioActivity, prefs, installedApps) { refreshState() }
            }
        }

    private fun allAppsTile(large: Boolean): LinearLayout {
        if (large) {
            return StudioTheme.column(this).apply {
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
                StudioTheme.bindTouch(this@StudioActivity, this, 24) {
                    StudioDialogs.showAllApps(this@StudioActivity, installedApps) { app ->
                        val intent = AppCatalog.launchIntent(packageManager, app)
                        if (intent != null) openIntent(intent, app.label)
                    }
                }
            }
        }

        return StudioTheme.row(this).apply {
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
            StudioTheme.bindTouch(this@StudioActivity, this, 24) {
                StudioDialogs.showAllApps(this@StudioActivity, installedApps) { app ->
                    val intent = AppCatalog.launchIntent(packageManager, app)
                    if (intent != null) openIntent(intent, app.label)
                }
            }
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
                Toast.makeText(this, "Tap Enable on this screen to restore Peloton", Toast.LENGTH_LONG).show()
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
        )
    }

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
            onCheckNow = { triggerUpdateCheck() },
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
            onDismissed = {
                updateDialog = null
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
