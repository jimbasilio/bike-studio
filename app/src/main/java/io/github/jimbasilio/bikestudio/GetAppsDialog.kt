package io.github.jimbasilio.bikestudio

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class GetAppsDialogController(
    private val activity: Activity,
    private val prefs: StudioPreferences,
    private val onRequestInstallPermission: () -> Unit,
    private val onInstallApp: (TrackedApp) -> Unit,
    private val onOpenApp: (InstalledApp) -> Unit,
    private val onOpenInAurora: (packageName: String, displayName: String, paidApp: Boolean) -> Unit,
    private val onSetPendingAuroraTarget: (packageName: String, displayName: String, paidApp: Boolean) -> Unit = { _, _, _ -> },
    private val onOpenUpdates: () -> Unit,
    private val onDismissProgress: () -> Unit,
    private val onDismissed: () -> Unit,
) {
    val dialog: Dialog = Dialog(activity)
    private val bodyContainer: LinearLayout
    private var trainerExpanded: Boolean? = null
    private var unsupportedExpanded = false

    init {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = StudioTheme.column(activity).apply {
            background = StudioTheme.surface(
                activity,
                StudioTheme.MODAL_BG,
                StudioTheme.BG_BOT,
                StudioTheme.MODAL_STROKE,
                26,
                strokeDp = 2,
            )
            setPadding(
                StudioTheme.dp(activity, 34),
                StudioTheme.dp(activity, 28),
                StudioTheme.dp(activity, 34),
                StudioTheme.dp(activity, 28),
            )
        }

        val header = StudioTheme.row(activity)
        val titleCol = StudioTheme.column(activity)
        titleCol.addView(StudioTheme.label(activity, "Get Apps", 30f, StudioTheme.WHITE, bold = true))
        titleCol.addView(
            StudioTheme.label(
                activity,
                "Install essentials right on this bike — no computer needed.",
                16f,
                StudioTheme.MUTED,
            ).apply { setPadding(0, StudioTheme.dp(activity, 4), 0, 0) },
        )
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val closeBtn = StudioTheme.label(activity, "Done", 18f, StudioTheme.INK, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 16)
            setPadding(StudioTheme.dp(activity, 24), 0, StudioTheme.dp(activity, 24), 0)
        }
        StudioTheme.bindTouch(activity, closeBtn, 16) { dialog.dismiss() }
        header.addView(closeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)))
        root.addView(header)

        val scroll = ScrollView(activity).apply { isVerticalScrollBarEnabled = true }
        bodyContainer = StudioTheme.column(activity).apply {
            setPadding(0, StudioTheme.dp(activity, 6), 0, StudioTheme.dp(activity, 8))
        }
        scroll.addView(bodyContainer)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = StudioTheme.dp(activity, 12)
            },
        )

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            setLayout(
                (dm.widthPixels * 0.82f).toInt(),
                (dm.heightPixels * 0.84f).toInt(),
            )
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.68f)
        }
        dialog.setOnDismissListener { onDismissed() }
        dialog.show()
    }

    fun render(
        catalogApps: List<TrackedApp>,
        installedApps: List<InstalledApp>,
        updateStatuses: List<AppUpdateStatus>,
        progress: InstallProgress,
        fetchingPackage: String?,
        lookupError: String?,
        canInstall: Boolean,
        pendingAuroraLabel: String? = null,
        pendingAuroraPaid: Boolean = false,
    ) {
        if (!dialog.isShowing) return

        val busy = fetchingPackage != null ||
            progress is InstallProgress.Downloading ||
            progress is InstallProgress.Staging ||
            progress is InstallProgress.AwaitingConfirmation

        val installedByPkg = installedApps.associateBy { it.packageName }
        val statusByPkg = updateStatuses.associateBy { it.app.packageName }
        val auroraInstalled = installedByPkg[AppCatalog.PKG_AURORA]
        val auroraEntry = catalogApps.firstOrNull { it.packageName == AppCatalog.PKG_AURORA }
        val apiLevel = Build.VERSION.SDK_INT

        val discoverable = catalogApps.filter {
            !it.isSelf && (it.tier == CatalogTier.ESSENTIALS || it.tier == CatalogTier.TRAINER)
        }
        val supported = discoverable.filter { it.isSupportedOn(apiLevel) || installedByPkg.containsKey(it.packageName) }
        val unsupported = discoverable.filter { !it.isSupportedOn(apiLevel) && !installedByPkg.containsKey(it.packageName) }

        val essentials = supported.filter { it.tier == CatalogTier.ESSENTIALS }
        val trainerApps = supported.filter { it.tier == CatalogTier.TRAINER }

        if (trainerExpanded == null) {
            trainerExpanded = trainerApps.any { installedByPkg.containsKey(it.packageName) }
        }

        bodyContainer.removeAllViews()

        if (!canInstall) {
            bodyContainer.addView(
                buildInstallPermissionCard(),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 16)
                },
            )
        }

        if (pendingAuroraLabel != null && auroraInstalled == null) {
            val hint = StudioTheme.column(activity).apply {
                background = StudioTheme.surface(
                    activity,
                    StudioTheme.HERO_TOP,
                    StudioTheme.CARD_BOT,
                    StudioTheme.CYAN,
                    16,
                    strokeDp = 2,
                )
                setPadding(
                    StudioTheme.dp(activity, 20),
                    StudioTheme.dp(activity, 14),
                    StudioTheme.dp(activity, 20),
                    StudioTheme.dp(activity, 14),
                )
            }
            hint.addView(
                StudioTheme.label(
                    activity,
                    "Install Aurora Store first to get $pendingAuroraLabel",
                    17f,
                    StudioTheme.CYAN,
                    bold = true,
                ),
            )
            val signInHint = if (pendingAuroraPaid) {
                "Tap Install beside Aurora Store below. Because $pendingAuroraLabel is a paid app, buy it on Google Play and sign in to Aurora with that Google account (not Anonymous)."
            } else {
                "Tap Install beside Aurora Store below. Once it's ready, Bike Studio will open $pendingAuroraLabel for you (Aurora's first launch uses an Anonymous sign-in)."
            }
            hint.addView(
                StudioTheme.label(
                    activity,
                    signInHint,
                    14f,
                    StudioTheme.SUBTITLE,
                ).apply { setPadding(0, StudioTheme.dp(activity, 4), 0, 0) },
            )
            bodyContainer.addView(
                hint,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 16)
                },
            )
        }

        if (lookupError != null && progress is InstallProgress.Idle) {
            bodyContainer.addView(
                buildLookupErrorBanner(lookupError),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 16)
                },
            )
        }

        renderProgressBanner(progress)?.let { banner ->
            bodyContainer.addView(
                banner,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 16)
                },
            )
        }

        if (essentials.isNotEmpty()) {
            bodyContainer.addView(
                StudioTheme.label(activity, "ESSENTIALS", 14f, StudioTheme.CYAN, bold = true).apply {
                    letterSpacing = 0.14f
                    setPadding(0, 0, 0, StudioTheme.dp(activity, 10))
                },
            )
            for (app in essentials) {
                bodyContainer.addView(
                    buildCatalogCard(
                        app = app,
                        installed = installedByPkg[app.packageName],
                        updateStatus = statusByPkg[app.packageName],
                        auroraInstalled = auroraInstalled,
                        auroraEntry = auroraEntry,
                        busy = busy,
                        fetchingPackage = fetchingPackage,
                        canInstall = canInstall,
                        progress = progress,
                    ),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = StudioTheme.dp(activity, 14)
                    },
                )
            }
        }

        if (trainerApps.isNotEmpty()) {
            bodyContainer.addView(
                buildTrainerSection(
                    trainerApps = trainerApps,
                    installedByPkg = installedByPkg,
                    statusByPkg = statusByPkg,
                    auroraInstalled = auroraInstalled,
                    auroraEntry = auroraEntry,
                    busy = busy,
                    fetchingPackage = fetchingPackage,
                    canInstall = canInstall,
                    progress = progress,
                ),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = StudioTheme.dp(activity, 6)
                    bottomMargin = StudioTheme.dp(activity, 14)
                },
            )
        }

        if (unsupported.isNotEmpty()) {
            bodyContainer.addView(
                buildUnsupportedDisclosure(unsupported),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = StudioTheme.dp(activity, 2)
                    bottomMargin = StudioTheme.dp(activity, 10)
                },
            )
        }

        // Subtle shortcut if OpenPelo is already installed on this bike; hidden for clean Day-0 bikes.
        val openPelo = installedByPkg[AppCatalog.PKG_OPENPELO]
        if (openPelo != null) {
            bodyContainer.addView(
                buildInstalledToolboxCard(openPelo),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = StudioTheme.dp(activity, 4)
                    bottomMargin = StudioTheme.dp(activity, 12)
                },
            )
        }

        bodyContainer.addView(
            StudioTheme.label(
                activity,
                "Bike Studio covers everyday ride essentials. Any app you install appears automatically in All Apps.",
                14f,
                StudioTheme.MUTED,
            ).apply { setPadding(0, StudioTheme.dp(activity, 4), 0, 0) },
        )
    }

    private fun buildTrainerSection(
        trainerApps: List<TrackedApp>,
        installedByPkg: Map<String, InstalledApp>,
        statusByPkg: Map<String, AppUpdateStatus>,
        auroraInstalled: InstalledApp?,
        auroraEntry: TrackedApp?,
        busy: Boolean,
        fetchingPackage: String?,
        canInstall: Boolean,
        progress: InstallProgress,
    ): LinearLayout {
        val wrap = StudioTheme.column(activity)
        val expanded = trainerExpanded == true
        val chevron = StudioTheme.icon(
            activity,
            if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more,
            StudioTheme.LAVENDER,
        ).apply {
            setPadding(StudioTheme.dp(activity, 14), 0, StudioTheme.dp(activity, 4), 0)
        }

        val headerRow = StudioTheme.row(activity).apply {
            background = StudioTheme.surface(
                activity,
                StudioTheme.TOOL_TOP,
                StudioTheme.TOOL_BOT,
                if (expanded) StudioTheme.LAVENDER else StudioTheme.TOOL_STROKE,
                16,
            )
            setPadding(
                StudioTheme.dp(activity, 20),
                StudioTheme.dp(activity, 14),
                StudioTheme.dp(activity, 20),
                StudioTheme.dp(activity, 14),
            )
        }
        val titleCol = StudioTheme.column(activity)
        titleCol.addView(StudioTheme.label(activity, "Smart Trainer & Hardware", 19f, StudioTheme.WHITE, bold = true))
        titleCol.addView(
            StudioTheme.label(
                activity,
                "For Zwift, Rouvy, MyWhoosh, watches, SmartSpin2k & PC streaming",
                14f,
                StudioTheme.SUBTITLE,
            ).apply { setPadding(0, StudioTheme.dp(activity, 2), 0, 0) },
        )
        headerRow.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(chevron)

        val contentCol = StudioTheme.column(activity).apply {
            setPadding(0, StudioTheme.dp(activity, 12), 0, 0)
            visibility = if (expanded) View.VISIBLE else View.GONE
        }

        val installedIds = trainerApps.filter { installedByPkg.containsKey(it.packageName) }.map { it.id }.toSet()
        val activeConflictNote = trainerApps.firstNotNullOfOrNull { app ->
            if (app.id in installedIds && app.conflictsWith.any { it in installedIds }) app.conflictNote else null
        }
        if (activeConflictNote != null) {
            val warnCard = StudioTheme.column(activity).apply {
                background = StudioTheme.surface(
                    activity,
                    StudioTheme.TOOL_TOP,
                    StudioTheme.TOOL_BOT,
                    StudioTheme.YELLOW,
                    14,
                )
                setPadding(
                    StudioTheme.dp(activity, 18),
                    StudioTheme.dp(activity, 12),
                    StudioTheme.dp(activity, 18),
                    StudioTheme.dp(activity, 12),
                )
            }
            warnCard.addView(StudioTheme.label(activity, activeConflictNote, 14f, StudioTheme.YELLOW, bold = true))
            contentCol.addView(
                warnCard,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 12)
                },
            )
        }

        for (app in trainerApps) {
            contentCol.addView(
                buildCatalogCard(
                    app = app,
                    installed = installedByPkg[app.packageName],
                    updateStatus = statusByPkg[app.packageName],
                    auroraInstalled = auroraInstalled,
                    auroraEntry = auroraEntry,
                    busy = busy,
                    fetchingPackage = fetchingPackage,
                    canInstall = canInstall,
                    progress = progress,
                ),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 12)
                },
            )
        }

        StudioTheme.bindTouch(activity, headerRow, 16) {
            val next = !(trainerExpanded == true)
            trainerExpanded = next
            contentCol.visibility = if (next) View.VISIBLE else View.GONE
            chevron.setImageResource(if (next) R.drawable.ic_expand_less else R.drawable.ic_expand_more)
            headerRow.background = StudioTheme.surface(
                activity,
                StudioTheme.TOOL_TOP,
                StudioTheme.TOOL_BOT,
                if (next) StudioTheme.LAVENDER else StudioTheme.TOOL_STROKE,
                16,
            )
        }

        wrap.addView(headerRow)
        wrap.addView(contentCol)
        return wrap
    }

    private fun buildCatalogCard(
        app: TrackedApp,
        installed: InstalledApp?,
        updateStatus: AppUpdateStatus?,
        auroraInstalled: InstalledApp?,
        auroraEntry: TrackedApp?,
        busy: Boolean,
        fetchingPackage: String?,
        canInstall: Boolean,
        progress: InstallProgress,
    ): LinearLayout {
        val isInstalled = installed != null
        val hasUpdate = updateStatus?.hasUpdate == true
        val isGateway = app.packageName == AppCatalog.PKG_AURORA
        val strokeColor = when {
            isGateway && !isInstalled -> StudioTheme.YELLOW
            hasUpdate -> StudioTheme.YELLOW
            else -> StudioTheme.CARD_STROKE
        }
        val card = StudioTheme.row(activity).apply {
            background = StudioTheme.surface(
                activity,
                StudioTheme.CARD_TOP,
                StudioTheme.CARD_BOT,
                strokeColor,
                18,
                strokeDp = if (isGateway && !isInstalled) 2 else 1,
            )
            setPadding(
                StudioTheme.dp(activity, 20),
                StudioTheme.dp(activity, 16),
                StudioTheme.dp(activity, 20),
                StudioTheme.dp(activity, 16),
            )
        }

        val iconView: View = if (installed?.icon != null) {
            ImageView(activity).apply { setImageDrawable(installed.icon) }
        } else {
            StudioTheme.label(
                activity,
                app.displayName.take(1).uppercase(Locale.ROOT),
                20f,
                if (isGateway) StudioTheme.YELLOW else StudioTheme.CYAN,
                bold = true,
            ).apply {
                gravity = Gravity.CENTER
                background = StudioTheme.surface(activity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 12)
            }
        }
        card.addView(
            iconView,
            LinearLayout.LayoutParams(StudioTheme.dp(activity, 44), StudioTheme.dp(activity, 44)).apply {
                rightMargin = StudioTheme.dp(activity, 16)
            },
        )

        val infoCol = StudioTheme.column(activity)
        val titleRow = StudioTheme.row(activity)
        titleRow.addView(StudioTheme.label(activity, app.displayName, 20f, StudioTheme.WHITE, bold = true))
        if (isInstalled && hasUpdate) {
            val badge = StudioTheme.label(activity, "Update available", 13f, StudioTheme.YELLOW, bold = true).apply {
                background = StudioTheme.surface(activity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.YELLOW, 8)
                setPadding(StudioTheme.dp(activity, 10), StudioTheme.dp(activity, 3), StudioTheme.dp(activity, 10), StudioTheme.dp(activity, 3))
            }
            StudioTheme.bindTouch(activity, badge, 8) {
                dialog.dismiss()
                onOpenUpdates()
            }
            titleRow.addView(
                badge,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = StudioTheme.dp(activity, 10)
                },
            )
        } else if (isInstalled) {
            val badge = StudioTheme.label(activity, "Installed", 14f, StudioTheme.GREEN, bold = true).apply {
                setLabelIcon(R.drawable.ic_check)
            }
            titleRow.addView(
                badge,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = StudioTheme.dp(activity, 10)
                },
            )
        }
        infoCol.addView(titleRow)
        if (app.summary.isNotEmpty()) {
            infoCol.addView(
                StudioTheme.label(activity, app.summary, 15f, StudioTheme.SUBTITLE).apply {
                    setPadding(0, StudioTheme.dp(activity, 3), 0, 0)
                },
            )
        }
        card.addView(infoCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val isThisActive = fetchingPackage == app.packageName || when (progress) {
            is InstallProgress.Downloading -> progress.packageName == app.packageName
            is InstallProgress.Staging -> progress.packageName == app.packageName
            is InstallProgress.AwaitingConfirmation -> progress.packageName == app.packageName
            else -> false
        }

        val actionBtn: TextView = when {
            installed != null -> pillButton(
                text = "Open",
                bgColor = if (isGateway) StudioTheme.YELLOW else StudioTheme.TOOL_TOP,
                textColor = if (isGateway) StudioTheme.INK else StudioTheme.WHITE,
                enabled = !busy,
            ) {
                dialog.dismiss()
                onOpenApp(installed)
            }

            app.source == UpdateSource.AURORA_POINTER -> pillButton(
                text = if (auroraInstalled != null) "Get in Aurora" else "Get via Aurora",
                bgColor = if (!busy) StudioTheme.TOOL_TOP else StudioTheme.TOOL_TOP,
                textColor = if (!busy) StudioTheme.CYAN else StudioTheme.MUTED,
                enabled = !busy,
            ) {
                if (auroraInstalled != null) {
                    dialog.dismiss()
                    onOpenInAurora(app.packageName, app.displayName, app.paidApp)
                } else if (auroraEntry != null) {
                    showAuroraRequiredPrompt(app, auroraEntry, canInstall)
                }
            }

            app.paused -> pillButton(
                text = "Paused",
                bgColor = StudioTheme.TOOL_TOP,
                textColor = StudioTheme.MUTED,
                enabled = false,
            ) {}

            else -> {
                val label = when {
                    fetchingPackage == app.packageName -> "Checking…"
                    isThisActive -> "Installing…"
                    else -> "Install"
                }
                val bg = if (!busy && canInstall) {
                    if (isGateway) StudioTheme.YELLOW else StudioTheme.CYAN
                } else {
                    StudioTheme.TOOL_TOP
                }
                val fg = if (!busy && canInstall) StudioTheme.INK else StudioTheme.MUTED
                pillButton(text = label, bgColor = bg, textColor = fg, enabled = !busy) {
                    if (!canInstall) {
                        onRequestInstallPermission()
                    } else if (app.disclaimer != null && !prefs.isDisclaimerAccepted(app.id)) {
                        showDisclaimerConfirm(app)
                    } else {
                        onInstallApp(app)
                    }
                }
            }
        }
        card.addView(
            actionBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 46)).apply {
                leftMargin = StudioTheme.dp(activity, 14)
            },
        )
        return card
    }

    private fun showDisclaimerConfirm(app: TrackedApp) {
        val text = app.disclaimer ?: return
        StudioDialogs.createModal(
            activity,
            "Before you install ${app.displayName}",
            "Third-party client",
            0.54f,
            compact = true,
        ) { confirmDialog, body ->
            body.addView(
                StudioTheme.label(activity, text, 17f, StudioTheme.WHITE).apply {
                    setPadding(0, StudioTheme.dp(activity, 6), 0, StudioTheme.dp(activity, 18))
                },
            )
            val row = StudioTheme.row(activity)
            val cancelBtn = pillButton("Cancel", StudioTheme.TOOL_TOP, StudioTheme.WHITE, enabled = true) {
                confirmDialog.dismiss()
            }
            val installBtn = pillButton("Install ${app.displayName}", StudioTheme.YELLOW, StudioTheme.INK, enabled = true) {
                prefs.markDisclaimerAccepted(app.id)
                confirmDialog.dismiss()
                onInstallApp(app)
            }
            row.addView(cancelBtn, LinearLayout.LayoutParams(0, StudioTheme.dp(activity, 56), 1f).apply {
                rightMargin = StudioTheme.dp(activity, 12)
            })
            row.addView(installBtn, LinearLayout.LayoutParams(0, StudioTheme.dp(activity, 56), 1f))
            body.addView(row)
        }
    }

    private fun showAuroraRequiredPrompt(target: TrackedApp, auroraEntry: TrackedApp, canInstall: Boolean) {
        StudioDialogs.createModal(
            activity,
            "Install Aurora Store first",
            "${target.displayName} comes from Aurora Store.",
            0.54f,
            compact = true,
        ) { confirmDialog, body ->
            val promptBody = if (target.paidApp) {
                "Bike Studio can install Aurora Store right now. Because ${target.displayName} is a paid app, buy it on Google Play first, then sign in to Aurora Store with the Google account that owns it (Anonymous sign-in only works for free apps). Note that Aurora is an unofficial client."
            } else {
                "Bike Studio can install Aurora Store right now. Aurora's first launch asks you to grant permissions and choose Anonymous sign-in, then you can get ${target.displayName}."
            }
            body.addView(
                StudioTheme.label(
                    activity,
                    promptBody,
                    17f,
                    StudioTheme.WHITE,
                ).apply { setPadding(0, StudioTheme.dp(activity, 6), 0, StudioTheme.dp(activity, 18)) },
            )
            val row = StudioTheme.row(activity)
            val cancelBtn = pillButton("Cancel", StudioTheme.TOOL_TOP, StudioTheme.WHITE, enabled = true) {
                confirmDialog.dismiss()
            }
            val goBtn = pillButton(
                if (canInstall) "Install Aurora Store" else "Allow app installs",
                StudioTheme.YELLOW,
                StudioTheme.INK,
                enabled = true,
            ) {
                confirmDialog.dismiss()
                onSetPendingAuroraTarget(target.packageName, target.displayName, target.paidApp)
                if (!canInstall) {
                    onRequestInstallPermission()
                } else {
                    onInstallApp(auroraEntry)
                }
            }
            row.addView(cancelBtn, LinearLayout.LayoutParams(0, StudioTheme.dp(activity, 56), 1f).apply {
                rightMargin = StudioTheme.dp(activity, 12)
            })
            row.addView(goBtn, LinearLayout.LayoutParams(0, StudioTheme.dp(activity, 56), 1f))
            body.addView(row)
        }
    }

    private fun buildInstalledToolboxCard(openPelo: InstalledApp): LinearLayout {
        val row = StudioTheme.row(activity).apply {
            background = StudioTheme.surface(
                activity,
                StudioTheme.TOOL_TOP,
                StudioTheme.TOOL_BOT,
                StudioTheme.TOOL_STROKE,
                16,
            )
            setPadding(
                StudioTheme.dp(activity, 18),
                StudioTheme.dp(activity, 12),
                StudioTheme.dp(activity, 18),
                StudioTheme.dp(activity, 12),
            )
        }
        val col = StudioTheme.column(activity)
        col.addView(StudioTheme.label(activity, openPelo.label, 17f, StudioTheme.WHITE, bold = true))
        col.addView(
            StudioTheme.label(
                activity,
                "Power-user toolbox (already installed on this bike)",
                14f,
                StudioTheme.MUTED,
            ),
        )
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val btn = pillButton("Open", StudioTheme.TOOL_TOP, StudioTheme.CYAN, enabled = true) {
            dialog.dismiss()
            onOpenApp(openPelo)
        }
        row.addView(
            btn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 42)).apply {
                leftMargin = StudioTheme.dp(activity, 12)
            },
        )
        return row
    }

    private fun buildUnsupportedDisclosure(unsupported: List<TrackedApp>): LinearLayout {
        val wrap = StudioTheme.column(activity)
        val divider = View(activity).apply { setBackgroundColor(StudioTheme.TOOL_STROKE) }
        wrap.addView(divider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 1)))

        val count = unsupported.size
        val summary = if (count == 1) "1 app needs a newer Android version" else "$count apps need a newer Android version"
        val chevron = StudioTheme.icon(
            activity,
            if (unsupportedExpanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more,
            StudioTheme.LAVENDER,
        ).apply { setPadding(StudioTheme.dp(activity, 12), 0, StudioTheme.dp(activity, 4), 0) }

        val headerRow = StudioTheme.row(activity).apply {
            minimumHeight = StudioTheme.dp(activity, 48)
            setPadding(StudioTheme.dp(activity, 6), StudioTheme.dp(activity, 10), StudioTheme.dp(activity, 6), StudioTheme.dp(activity, 10))
        }
        headerRow.addView(
            StudioTheme.label(activity, summary, 14f, StudioTheme.MUTED),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        headerRow.addView(chevron)

        val details = StudioTheme.column(activity).apply {
            setPadding(StudioTheme.dp(activity, 6), 0, StudioTheme.dp(activity, 6), StudioTheme.dp(activity, 8))
            visibility = if (unsupportedExpanded) View.VISIBLE else View.GONE
        }
        for (app in unsupported) {
            val r = StudioTheme.row(activity).apply { setPadding(0, StudioTheme.dp(activity, 2), 0, StudioTheme.dp(activity, 4)) }
            r.addView(StudioTheme.label(activity, app.displayName, 14f, StudioTheme.SUBTITLE, bold = true))
            r.addView(StudioTheme.label(activity, "  ·  Needs ${app.minAndroidLabel()} or later", 14f, StudioTheme.MUTED))
            details.addView(r)
        }
        StudioTheme.bindTouch(activity, headerRow, 12) {
            unsupportedExpanded = !unsupportedExpanded
            details.visibility = if (unsupportedExpanded) View.VISIBLE else View.GONE
            chevron.setImageResource(if (unsupportedExpanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more)
        }
        wrap.addView(headerRow)
        wrap.addView(details)
        return wrap
    }

    private fun buildInstallPermissionCard(): LinearLayout {
        val card = StudioTheme.row(activity).apply {
            background = StudioTheme.surface(
                activity,
                StudioTheme.HERO_TOP,
                StudioTheme.CARD_BOT,
                StudioTheme.YELLOW,
                18,
                strokeDp = 2,
            )
            setPadding(
                StudioTheme.dp(activity, 22),
                StudioTheme.dp(activity, 16),
                StudioTheme.dp(activity, 22),
                StudioTheme.dp(activity, 16),
            )
        }
        val textCol = StudioTheme.column(activity)
        textCol.addView(StudioTheme.label(activity, "Allow app installs", 18f, StudioTheme.YELLOW, bold = true))
        textCol.addView(
            StudioTheme.label(
                activity,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    "Turn on \"Allow from this source\" for Bike Studio. You only need to do this once."
                } else {
                    "Turn on \"Unknown sources\" in Security settings, then come back here."
                },
                15f,
                StudioTheme.SUBTITLE,
            ).apply { setPadding(0, StudioTheme.dp(activity, 4), 0, 0) },
        )
        card.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val allowBtn = pillButton("Open Settings", StudioTheme.YELLOW, StudioTheme.INK, enabled = true) {
            onRequestInstallPermission()
        }
        allowBtn.setLabelIcon(R.drawable.ic_arrow_right, atEnd = true)
        card.addView(
            allowBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 48)).apply {
                leftMargin = StudioTheme.dp(activity, 16)
            },
        )
        return card
    }

    private fun buildLookupErrorBanner(message: String): LinearLayout =
        progressCard(StudioTheme.RED).apply {
            addView(StudioTheme.label(activity, message, 16f, StudioTheme.RED, bold = true))
        }

    private fun renderProgressBanner(progress: InstallProgress): View? = when (progress) {
        is InstallProgress.Idle -> null
        is InstallProgress.Downloading -> {
            val card = progressCard(StudioTheme.CYAN)
            val pct = if (progress.totalBytes > 0L) {
                ((progress.bytesRead * 100L) / progress.totalBytes).toInt().coerceIn(0, 100)
            } else {
                0
            }
            val sizeInfo = if (progress.totalBytes > 0L) {
                "  ·  $pct% (${formatMb(progress.bytesRead)} / ${formatMb(progress.totalBytes)})"
            } else {
                "  ·  ${formatMb(progress.bytesRead)}"
            }
            card.addView(
                StudioTheme.label(
                    activity,
                    "Downloading ${progress.displayName} ${progress.version}$sizeInfo",
                    17f,
                    StudioTheme.WHITE,
                    bold = true,
                ),
            )
            card.addView(
                progressBarView(pct),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 10)).apply {
                    topMargin = StudioTheme.dp(activity, 10)
                },
            )
            card
        }
        is InstallProgress.Staging -> progressCard(StudioTheme.CYAN).apply {
            addView(
                StudioTheme.label(
                    activity,
                    "Preparing ${progress.displayName} ${progress.version} for Android installer…",
                    17f,
                    StudioTheme.WHITE,
                    bold = true,
                ),
            )
        }
        is InstallProgress.AwaitingConfirmation -> progressCard(StudioTheme.YELLOW).apply {
            addView(
                StudioTheme.label(
                    activity,
                    "Tap Install on Android's prompt to finish ${progress.displayName} ${progress.version}.",
                    17f,
                    StudioTheme.YELLOW,
                    bold = true,
                ),
            )
        }
        is InstallProgress.Succeeded -> dismissibleBanner(
            strokeColor = StudioTheme.GREEN,
            message = "Installed ${progress.displayName} ${progress.version}",
            textColor = StudioTheme.GREEN,
            bold = true,
            icon = R.drawable.ic_check,
        )
        is InstallProgress.Failed -> {
            val color = if (progress.cancelled) StudioTheme.MUTED else StudioTheme.RED
            dismissibleBanner(
                strokeColor = color,
                message = "${progress.displayName}: ${progress.message}",
                textColor = color,
                bold = !progress.cancelled,
            )
        }
    }

    private fun dismissibleBanner(
        strokeColor: Int,
        message: String,
        textColor: Int,
        bold: Boolean,
        icon: Int? = null,
    ): LinearLayout = progressCard(strokeColor).apply {
        val row = StudioTheme.row(activity)
        row.addView(
            StudioTheme.label(activity, message, 16f, textColor, bold = bold).apply { setLabelIcon(icon) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        val dismissBtn = StudioTheme.icon(activity, R.drawable.ic_close, StudioTheme.MUTED).apply {
            contentDescription = "Dismiss message"
            minimumWidth = StudioTheme.dp(activity, 44)
            minimumHeight = StudioTheme.dp(activity, 44)
            setPadding(StudioTheme.dp(activity, 12), StudioTheme.dp(activity, 8), StudioTheme.dp(activity, 12), StudioTheme.dp(activity, 8))
        }
        StudioTheme.bindTouch(activity, dismissBtn, 10) { onDismissProgress() }
        row.addView(
            dismissBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = StudioTheme.dp(activity, 12)
            },
        )
        addView(row)
    }

    private fun progressCard(strokeColor: Int): LinearLayout =
        StudioTheme.column(activity).apply {
            background = StudioTheme.surface(
                activity,
                StudioTheme.TOOL_TOP,
                StudioTheme.TOOL_BOT,
                strokeColor,
                16,
                strokeDp = 2,
            )
            setPadding(
                StudioTheme.dp(activity, 20),
                StudioTheme.dp(activity, 14),
                StudioTheme.dp(activity, 20),
                StudioTheme.dp(activity, 14),
            )
        }

    private fun progressBarView(percent: Int): FrameLayout {
        val track = FrameLayout(activity).apply {
            background = StudioTheme.surface(activity, StudioTheme.BG_BOT, StudioTheme.BG_BOT, StudioTheme.TOOL_STROKE, 6)
        }
        val barRow = StudioTheme.row(activity)
        val clamped = percent.coerceIn(0, 100)
        val fill = View(activity).apply {
            background = StudioTheme.surface(activity, StudioTheme.YELLOW, StudioTheme.CYAN, StudioTheme.YELLOW, 6)
        }
        barRow.addView(fill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, clamped.toFloat().coerceAtLeast(2f)))
        if (clamped < 100) {
            barRow.addView(View(activity), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (100 - clamped).toFloat()))
        }
        track.addView(barRow, FrameLayout.LayoutParams(-1, -1))
        return track
    }

    private fun pillButton(
        text: String,
        bgColor: Int,
        textColor: Int,
        enabled: Boolean,
        onClick: () -> Unit,
    ): TextView =
        StudioTheme.label(activity, text, 16f, textColor, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, bgColor, bgColor, StudioTheme.CARD_STROKE, 14)
            setPadding(StudioTheme.dp(activity, 20), 0, StudioTheme.dp(activity, 20), 0)
            if (enabled) {
                StudioTheme.bindTouch(activity, this, 14, onClick)
            }
        }

    private fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }
}
