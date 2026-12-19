package io.github.jimbasilio.bikestudio

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

object StudioDialogs {

    private fun createModal(
        activity: Activity,
        title: String,
        subtitle: String? = null,
        widthFraction: Float = 0.78f,
        contentBuilder: (Dialog, LinearLayout) -> Unit,
    ): Dialog {
        val dialog = Dialog(activity)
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
        titleCol.addView(StudioTheme.label(activity, title, 30f, StudioTheme.WHITE, bold = true))
        if (subtitle != null) {
            titleCol.addView(
                StudioTheme.label(activity, subtitle, 17f, StudioTheme.MUTED).apply {
                    setPadding(0, StudioTheme.dp(activity, 4), 0, 0)
                },
            )
        }
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val closeBtn = StudioTheme.label(activity, "Done", 18f, StudioTheme.INK, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 16)
            setPadding(StudioTheme.dp(activity, 24), 0, StudioTheme.dp(activity, 24), 0)
        }
        StudioTheme.bindTouch(activity, closeBtn, 16) { dialog.dismiss() }
        header.addView(closeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)))
        root.addView(header)

        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = true
        }
        val body = StudioTheme.column(activity).apply {
            setPadding(0, StudioTheme.dp(activity, 20), 0, StudioTheme.dp(activity, 8))
        }
        contentBuilder(dialog, body)
        scroll.addView(body)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            setLayout(
                (dm.widthPixels * widthFraction).toInt(),
                (dm.heightPixels * 0.80f).toInt(),
            )
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.68f)
        }
        dialog.show()
        return dialog
    }

    fun showAllApps(
        activity: Activity,
        apps: List<InstalledApp>,
        onLaunch: (InstalledApp) -> Unit,
    ) {
        createModal(activity, "All Apps", "Every launchable app installed on your bike", 0.82f) { dialog, body ->
            val grouped = apps.groupBy { it.category }
            for (category in AppCategory.values()) {
                val list = grouped[category].orEmpty()
                if (list.isEmpty()) continue

                body.addView(
                    StudioTheme.label(activity, category.title.uppercase(), 14f, StudioTheme.LAVENDER, bold = true).apply {
                        letterSpacing = 0.14f
                        setPadding(0, StudioTheme.dp(activity, 14), 0, StudioTheme.dp(activity, 10))
                    },
                )

                val cols = 3
                list.chunked(cols).forEach { chunk ->
                    val row = StudioTheme.row(activity)
                    for (i in 0 until cols) {
                        val lp = LinearLayout.LayoutParams(0, StudioTheme.dp(activity, 86), 1f).apply {
                            if (i > 0) leftMargin = StudioTheme.dp(activity, 14)
                            bottomMargin = StudioTheme.dp(activity, 12)
                        }
                        if (i < chunk.size) {
                            val app = chunk[i]
                            val tile = StudioTheme.row(activity).apply {
                                background = StudioTheme.surface(
                                    activity,
                                    StudioTheme.CARD_TOP,
                                    StudioTheme.CARD_BOT,
                                    StudioTheme.CARD_STROKE,
                                    20,
                                )
                                setPadding(StudioTheme.dp(activity, 20), 0, StudioTheme.dp(activity, 18), 0)
                            }
                            if (app.icon != null) {
                                val iv = ImageView(activity).apply { setImageDrawable(app.icon) }
                                tile.addView(
                                    iv,
                                    LinearLayout.LayoutParams(StudioTheme.dp(activity, 40), StudioTheme.dp(activity, 40)).apply {
                                        rightMargin = StudioTheme.dp(activity, 14)
                                    },
                                )
                            }
                            tile.addView(
                                StudioTheme.label(activity, app.label, 21f, app.accentColor, bold = true, singleLine = true),
                                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                            )
                            StudioTheme.bindTouch(activity, tile, 20) {
                                dialog.dismiss()
                                onLaunch(app)
                            }
                            row.addView(tile, lp)
                        } else {
                            row.addView(View(activity), lp)
                        }
                    }
                    body.addView(row)
                }
            }
        }
    }

    fun showCustomize(
        activity: Activity,
        prefs: StudioPreferences,
        installed: List<InstalledApp>,
        onChanged: () -> Unit,
    ) {
        val currentPins = (if (prefs.hasCustomPins()) prefs.pinnedPackages() else AppCatalog.defaultPinned(installed))
            .filter { pkg -> installed.any { it.packageName == pkg } }
            .toMutableList()
        val byPkg = installed.associateBy { it.packageName }

        lateinit var renderContent: (LinearLayout) -> Unit
        val dialog = createModal(
            activity,
            "Customize Home",
            "Choose how you ride and pin up to ${StudioPreferences.MAX_PINS} apps.",
            0.80f,
        ) { _, body ->
            renderContent = { container ->
                container.removeAllViews()

                // 1. Ride mode selector
                container.addView(
                    StudioTheme.label(activity, "RIDE MODE", 14f, StudioTheme.LAVENDER, bold = true).apply {
                        letterSpacing = 0.14f
                        setPadding(0, 0, 0, StudioTheme.dp(activity, 10))
                    },
                )
                val activeMode = prefs.rideMode
                for (mode in RideMode.values()) {
                    val selected = mode == activeMode
                    val card = StudioTheme.column(activity).apply {
                        background = StudioTheme.surface(
                            activity,
                            if (selected) StudioTheme.HERO_TOP else StudioTheme.CARD_TOP,
                            if (selected) StudioTheme.HERO_BOT else StudioTheme.CARD_BOT,
                            if (selected) StudioTheme.YELLOW else StudioTheme.CARD_STROKE,
                            18,
                            strokeDp = if (selected) 2 else 1,
                        )
                        setPadding(
                            StudioTheme.dp(activity, 22),
                            StudioTheme.dp(activity, 14),
                            StudioTheme.dp(activity, 22),
                            StudioTheme.dp(activity, 14),
                        )
                    }
                    val titlePrefix = if (selected) "●  " else "○  "
                    card.addView(
                        StudioTheme.label(
                            activity,
                            titlePrefix + mode.label,
                            20f,
                            if (selected) StudioTheme.YELLOW else StudioTheme.WHITE,
                            bold = true,
                        ),
                    )
                    card.addView(
                        StudioTheme.label(activity, mode.summary, 15f, StudioTheme.MUTED).apply {
                            setPadding(StudioTheme.dp(activity, 22), StudioTheme.dp(activity, 4), 0, 0)
                        },
                    )
                    StudioTheme.bindTouch(activity, card, 18) {
                        prefs.rideMode = mode
                        onChanged()
                        renderContent(container)
                    }
                    container.addView(
                        card,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { bottomMargin = StudioTheme.dp(activity, 10) },
                    )
                }

                // 2. Pinned home tiles
                val pinHeader = StudioTheme.row(activity).apply {
                    setPadding(0, StudioTheme.dp(activity, 18), 0, StudioTheme.dp(activity, 10))
                }
                pinHeader.addView(
                    StudioTheme.label(
                        activity,
                        "PINNED HOME TILES (${currentPins.size}/${StudioPreferences.MAX_PINS})",
                        14f,
                        StudioTheme.LAVENDER,
                        bold = true,
                    ).apply { letterSpacing = 0.14f },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                val resetBtn = actionPill(activity, "Reset defaults", StudioTheme.MUTED, StudioTheme.TOOL_TOP) {
                    currentPins.clear()
                    currentPins.addAll(AppCatalog.defaultPinned(installed))
                    prefs.setPinnedPackages(currentPins)
                    onChanged()
                    renderContent(container)
                }
                pinHeader.addView(resetBtn)
                container.addView(pinHeader)

                for ((index, pkg) in currentPins.withIndex()) {
                    val app = byPkg[pkg] ?: continue
                    val row = StudioTheme.row(activity).apply {
                        background = StudioTheme.surface(
                            activity,
                            StudioTheme.CARD_TOP,
                            StudioTheme.CARD_BOT,
                            StudioTheme.PURPLE,
                            16,
                        )
                        setPadding(
                            StudioTheme.dp(activity, 18),
                            StudioTheme.dp(activity, 10),
                            StudioTheme.dp(activity, 14),
                            StudioTheme.dp(activity, 10),
                        )
                    }
                    if (app.icon != null) {
                        row.addView(
                            ImageView(activity).apply { setImageDrawable(app.icon) },
                            LinearLayout.LayoutParams(StudioTheme.dp(activity, 34), StudioTheme.dp(activity, 34)).apply {
                                rightMargin = StudioTheme.dp(activity, 12)
                            },
                        )
                    }
                    row.addView(
                        StudioTheme.label(activity, app.label, 20f, StudioTheme.WHITE, bold = true, singleLine = true),
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    if (index > 0) {
                        row.addView(
                            actionPill(activity, "▲", StudioTheme.WHITE, StudioTheme.TOOL_TOP) {
                                val tmp = currentPins[index - 1]
                                currentPins[index - 1] = currentPins[index]
                                currentPins[index] = tmp
                                prefs.setPinnedPackages(currentPins)
                                onChanged()
                                renderContent(container)
                            },
                        )
                    }
                    if (index < currentPins.lastIndex) {
                        row.addView(
                            actionPill(activity, "▼", StudioTheme.WHITE, StudioTheme.TOOL_TOP) {
                                val tmp = currentPins[index + 1]
                                currentPins[index + 1] = currentPins[index]
                                currentPins[index] = tmp
                                prefs.setPinnedPackages(currentPins)
                                onChanged()
                                renderContent(container)
                            },
                        )
                    }
                    row.addView(
                        actionPill(activity, "Remove", StudioTheme.RED, StudioTheme.TOOL_TOP) {
                            currentPins.removeAt(index)
                            prefs.setPinnedPackages(currentPins)
                            onChanged()
                            renderContent(container)
                        },
                    )
                    container.addView(
                        row,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            StudioTheme.dp(activity, 68),
                        ).apply { bottomMargin = StudioTheme.dp(activity, 8) },
                    )
                }

                // 3. Available apps to pin
                val available = installed.filter { it.packageName !in currentPins && it.category != AppCategory.TOOLS }
                if (available.isNotEmpty() && currentPins.size < StudioPreferences.MAX_PINS) {
                    container.addView(
                        StudioTheme.label(activity, "TAP TO ADD TO HOME", 14f, StudioTheme.LAVENDER, bold = true).apply {
                            letterSpacing = 0.14f
                            setPadding(0, StudioTheme.dp(activity, 16), 0, StudioTheme.dp(activity, 10))
                        },
                    )
                    available.chunked(3).forEach { chunk ->
                        val row = StudioTheme.row(activity)
                        for (i in 0 until 3) {
                            val lp = LinearLayout.LayoutParams(0, StudioTheme.dp(activity, 64), 1f).apply {
                                if (i > 0) leftMargin = StudioTheme.dp(activity, 10)
                                bottomMargin = StudioTheme.dp(activity, 10)
                            }
                            if (i < chunk.size) {
                                val app = chunk[i]
                                val btn = StudioTheme.row(activity).apply {
                                    background = StudioTheme.surface(
                                        activity,
                                        StudioTheme.TOOL_TOP,
                                        StudioTheme.TOOL_BOT,
                                        StudioTheme.TOOL_STROKE,
                                        16,
                                    )
                                    setPadding(StudioTheme.dp(activity, 14), 0, StudioTheme.dp(activity, 14), 0)
                                }
                                btn.addView(
                                    StudioTheme.label(activity, "+  ${app.label}", 18f, StudioTheme.WHITE, singleLine = true),
                                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                                )
                                StudioTheme.bindTouch(activity, btn, 16) {
                                    if (currentPins.size < StudioPreferences.MAX_PINS) {
                                        currentPins.add(app.packageName)
                                        prefs.setPinnedPackages(currentPins)
                                        onChanged()
                                        renderContent(container)
                                    }
                                }
                                row.addView(btn, lp)
                            } else {
                                row.addView(View(activity), lp)
                            }
                        }
                        container.addView(row)
                    }
                }
            }
            renderContent(body)
        }
        dialog.show()
    }

    fun showBikeHealth(
        activity: Activity,
        report: BikeHealthReport,
        rideMode: RideMode,
        focusReturnToStock: Boolean = false,
        onOpenHomeSettings: () -> Unit,
        onOpenPelotonAppInfo: (String) -> Unit,
        onOpenGrupetto: () -> Unit,
        onOpenSystemSettings: () -> Unit,
        onOpenStorageSettings: () -> Unit,
    ) {
        val title = if (focusReturnToStock) "Restore Peloton" else "Bike Status"
        val subtitle = if (focusReturnToStock) {
            "Switch back to the original Peloton Home screen anytime — no factory reset needed."
        } else {
            null
        }

        createModal(activity, title, subtitle, 0.78f) { dialog, body ->
            // Status banner
            val banner = StudioTheme.column(activity).apply {
                background = StudioTheme.surface(
                    activity,
                    StudioTheme.CARD_TOP,
                    StudioTheme.CARD_BOT,
                    report.guardState.accent,
                    20,
                    strokeDp = 2,
                )
                setPadding(
                    StudioTheme.dp(activity, 24),
                    StudioTheme.dp(activity, 18),
                    StudioTheme.dp(activity, 24),
                    StudioTheme.dp(activity, 18),
                )
            }
            banner.addView(
                StudioTheme.label(
                    activity,
                    "${report.guardState.badge}  —  ${report.guardState.headline}",
                    22f,
                    report.guardState.accent,
                    bold = true,
                ),
            )
            banner.addView(
                StudioTheme.label(activity, report.guardState.detail, 16f, StudioTheme.SUBTITLE).apply {
                    setPadding(0, StudioTheme.dp(activity, 6), 0, 0)
                },
            )
            if (report.guardState == GuardState.NEEDS_SETUP) {
                val setHome = primaryActionButton(activity, "Set Bike Studio as Default Home  →", StudioTheme.YELLOW, StudioTheme.INK) {
                    dialog.dismiss()
                    onOpenHomeSettings()
                }
                banner.addView(
                    setHome,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)).apply {
                        topMargin = StudioTheme.dp(activity, 14)
                    },
                )
            } else if (report.guardState == GuardState.PARTIAL) {
                banner.addView(
                    StudioTheme.label(
                        activity,
                        "Optional one-time ADB command to keep Bike Studio active across sleep/wake:\nadb shell pm disable-user --user 0 com.peloton.activity",
                        15f,
                        StudioTheme.LAVENDER,
                    ).apply {
                        setPadding(0, StudioTheme.dp(activity, 10), 0, 0)
                    },
                )
            }
            body.addView(
                banner,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = StudioTheme.dp(activity, 18) },
            )

            // Live system checks
            if (!focusReturnToStock) {
                body.addView(sectionHeading(activity, "STATUS"))
                body.addView(
                    statusRow(
                        activity,
                        "Home screen",
                        if (report.isDefaultHome) "Bike Studio" else (report.currentHomePackage ?: "Not set"),
                        if (report.isDefaultHome) StudioTheme.GREEN else StudioTheme.RED,
                    ),
                )
                body.addView(
                    statusRow(
                        activity,
                        "Peloton sign-in screen",
                        when {
                            !report.pelotonActivityInstalled -> "Not installed"
                            report.pelotonActivityDisabled -> "Turned off"
                            else -> "On (may reappear after sleep)"
                        },
                        if (!report.pelotonActivityInstalled || report.pelotonActivityDisabled) StudioTheme.GREEN else StudioTheme.YELLOW,
                    ),
                )
                body.addView(
                    statusRow(
                        activity,
                        "Bike sensor driver",
                        if (report.afferFreeInstalled) {
                            val ver = report.afferFreeVersion?.takeIf { it.isNotEmpty() }
                                ?.let { " ${AppUpdateEngine.formatVersionLabel(it)}" }
                                ?: ""
                            "AfferFree$ver"
                        } else {
                            "Not installed (available in App Updates)"
                        },
                        if (report.afferFreeInstalled) StudioTheme.GREEN else StudioTheme.MUTED,
                    ),
                )
                body.addView(
                    statusRow(
                        activity,
                        "Ride setup",
                        when (rideMode) {
                            RideMode.OPENRIDE_ONLY -> "OpenRide built-in stats"
                            RideMode.FULL_STUDIO, RideMode.ADVANCED ->
                                if (report.preferredGrupettoPackage != null) {
                                    "${report.grupettoLabel} stats over any app (tip: turn off OpenRide's floating stats to avoid duplicates)"
                                } else {
                                    "OpenRide only (install Grupetto for stats over other apps)"
                                }
                        },
                        StudioTheme.LAVENDER,
                    ),
                )

                val quickTools = StudioTheme.row(activity).apply {
                    setPadding(0, StudioTheme.dp(activity, 10), 0, StudioTheme.dp(activity, 18))
                }
                if (report.preferredGrupettoPackage != null) {
                    quickTools.addView(
                        primaryActionButton(activity, "Open ${report.grupettoLabel} Settings", StudioTheme.CARD_TOP, StudioTheme.ORANGE) {
                            dialog.dismiss()
                            onOpenGrupetto()
                        },
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 50)).apply {
                            rightMargin = StudioTheme.dp(activity, 12)
                        },
                    )
                }
                quickTools.addView(
                    primaryActionButton(activity, "Android Settings", StudioTheme.CARD_TOP, StudioTheme.WHITE) {
                        dialog.dismiss()
                        onOpenSystemSettings()
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 50)),
                )
                body.addView(quickTools)

                // Always-visible color-coded Storage section
                body.addView(sectionHeading(activity, "STORAGE"))
                val st = report.storage
                val storageCard = StudioTheme.column(activity).apply {
                    background = StudioTheme.surface(
                        activity,
                        StudioTheme.CARD_TOP,
                        StudioTheme.CARD_BOT,
                        if (st.level == StorageLevel.HEALTHY) StudioTheme.CARD_STROKE else st.level.accent,
                        20,
                        strokeDp = if (st.level == StorageLevel.HEALTHY) 1 else 2,
                    )
                    setPadding(
                        StudioTheme.dp(activity, 24),
                        StudioTheme.dp(activity, 18),
                        StudioTheme.dp(activity, 24),
                        StudioTheme.dp(activity, 18),
                    )
                }
                val storageTop = StudioTheme.row(activity)
                storageTop.addView(
                    StudioTheme.label(activity, st.formattedFree(), 21f, StudioTheme.WHITE, bold = true),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                storageTop.addView(
                    StudioTheme.label(activity, "●  ${st.level.label}  ·  ${st.formattedTotal()}", 15f, st.level.accent, bold = true),
                )
                storageCard.addView(storageTop)

                // 8dp rounded proportional usage bar
                val barTrack = FrameLayout(activity).apply {
                    background = StudioTheme.surface(activity, StudioTheme.BG_BOT, StudioTheme.BG_BOT, StudioTheme.TOOL_STROKE, 5)
                }
                val barRow = StudioTheme.row(activity)
                val usedPct = st.usedPercent.coerceIn(2, 100)
                barRow.addView(
                    View(activity).apply {
                        background = StudioTheme.surface(activity, st.level.accent, st.level.accent, st.level.accent, 5)
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, usedPct.toFloat()),
                )
                if (usedPct < 100) {
                    barRow.addView(
                        View(activity),
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (100 - usedPct).toFloat()),
                    )
                }
                barTrack.addView(barRow, FrameLayout.LayoutParams(-1, -1))
                storageCard.addView(
                    barTrack,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 9)).apply {
                        topMargin = StudioTheme.dp(activity, 12)
                        bottomMargin = StudioTheme.dp(activity, 12)
                    },
                )

                val storageFooter = StudioTheme.row(activity)
                val storageTip = if (st.level == StorageLevel.CRITICAL) {
                    "Free up space so your apps can update."
                } else {
                    "Offline downloads in Netflix, Prime Video, and Spotify can fill tablet storage quickly."
                }
                storageFooter.addView(
                    StudioTheme.label(activity, storageTip, 15f, StudioTheme.MUTED),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                storageFooter.addView(
                    primaryActionButton(
                        activity,
                        "Manage Storage  →",
                        if (st.level == StorageLevel.CRITICAL) StudioTheme.YELLOW else StudioTheme.TOOL_TOP,
                        if (st.level == StorageLevel.CRITICAL) StudioTheme.INK else StudioTheme.WHITE,
                    ) {
                        dialog.dismiss()
                        onOpenStorageSettings()
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 46)).apply {
                        leftMargin = StudioTheme.dp(activity, 14)
                    },
                )
                storageCard.addView(storageFooter)
                StudioTheme.bindTouch(activity, storageCard, 20) {
                    dialog.dismiss()
                    onOpenStorageSettings()
                }
                body.addView(
                    storageCard,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = StudioTheme.dp(activity, 18)
                    },
                )
            }

            // Restore Peloton wizard
            body.addView(sectionHeading(activity, "RESTORE ORIGINAL PELOTON HOME (2 STEPS)"))
            val rollbackCard = StudioTheme.column(activity).apply {
                background = StudioTheme.surface(
                    activity,
                    StudioTheme.CARD_TOP,
                    StudioTheme.CARD_BOT,
                    StudioTheme.CARD_STROKE,
                    20,
                )
                setPadding(
                    StudioTheme.dp(activity, 24),
                    StudioTheme.dp(activity, 18),
                    StudioTheme.dp(activity, 24),
                    StudioTheme.dp(activity, 18),
                )
            }

            rollbackCard.addView(
                StudioTheme.label(
                    activity,
                    "1. Re-enable Peloton (if disabled) — tap Enable on Android's App Info screen:",
                    17f,
                    StudioTheme.WHITE,
                    bold = true,
                ),
            )
            val step1Row = StudioTheme.row(activity).apply {
                setPadding(0, StudioTheme.dp(activity, 10), 0, StudioTheme.dp(activity, 16))
            }
            step1Row.addView(
                primaryActionButton(
                    activity,
                    if (report.pelotonActivityDisabled) "Enable Peloton App  →" else "Peloton App Info (Already Enabled)",
                    if (report.pelotonActivityDisabled) StudioTheme.GREEN else StudioTheme.TOOL_TOP,
                    if (report.pelotonActivityDisabled) StudioTheme.INK else StudioTheme.MUTED,
                ) {
                    dialog.dismiss()
                    onOpenPelotonAppInfo(AppCatalog.PKG_PELOTON_ACTIVITY)
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)).apply {
                    rightMargin = StudioTheme.dp(activity, 12)
                },
            )
            if (report.pelotonPluginDisabled) {
                step1Row.addView(
                    primaryActionButton(activity, "Enable Peloton Plugin UI  →", StudioTheme.TOOL_TOP, StudioTheme.LAVENDER) {
                        dialog.dismiss()
                        onOpenPelotonAppInfo(AppCatalog.PKG_PELOTON_PLUGIN_UI)
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)),
                )
            }
            rollbackCard.addView(step1Row)

            rollbackCard.addView(
                StudioTheme.label(
                    activity,
                    "2. Switch Default Home Screen back to Peloton → Always:",
                    17f,
                    StudioTheme.WHITE,
                    bold = true,
                ),
            )
            rollbackCard.addView(
                primaryActionButton(activity, "Open Home Screen Picker  →", StudioTheme.YELLOW, StudioTheme.INK) {
                    dialog.dismiss()
                    onOpenHomeSettings()
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)).apply {
                    topMargin = StudioTheme.dp(activity, 10)
                    bottomMargin = StudioTheme.dp(activity, 14)
                },
            )

            rollbackCard.addView(
                StudioTheme.label(
                    activity,
                    "Offline ADB recovery (from any computer):\n" +
                        "adb shell pm enable com.peloton.activity && adb shell pm enable com.onepeloton.systempluginui",
                    14f,
                    StudioTheme.MUTED,
                ),
            )
            body.addView(rollbackCard)
        }
    }

    /**
     * Compact, bike-safe long-press menu for a pinned Home tile.
     * Requires lift-then-tap; never uninstalls apps or alters system settings.
     */
    fun showTileQuickActions(
        activity: Activity,
        app: InstalledApp,
        replacements: List<InstalledApp>,
        onReplace: (InstalledApp) -> Unit,
        onRemove: () -> Unit,
    ) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(true)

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
                StudioTheme.dp(activity, 32),
                StudioTheme.dp(activity, 28),
                StudioTheme.dp(activity, 32),
                StudioTheme.dp(activity, 28),
            )
        }

        val header = StudioTheme.row(activity).apply {
            setPadding(0, 0, 0, StudioTheme.dp(activity, 20))
        }
        if (app.icon != null) {
            header.addView(
                ImageView(activity).apply { setImageDrawable(app.icon) },
                LinearLayout.LayoutParams(StudioTheme.dp(activity, 48), StudioTheme.dp(activity, 48)).apply {
                    rightMargin = StudioTheme.dp(activity, 14)
                },
            )
        }
        val titleCol = StudioTheme.column(activity)
        titleCol.addView(StudioTheme.label(activity, app.label, 26f, StudioTheme.WHITE, bold = true, singleLine = true))
        titleCol.addView(StudioTheme.label(activity, "Home tile options", 15f, StudioTheme.MUTED))
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(header)

        val isGrupetto = AppCatalog.isGrupettoPackage(app.packageName)

        if (replacements.isNotEmpty()) {
            val replaceBtn = bigDialogRowButton(
                activity,
                "Replace with another app  →",
                StudioTheme.CARD_TOP,
                StudioTheme.WHITE,
                StudioTheme.PURPLE,
            ) {
                dialog.dismiss()
                if (isGrupetto) {
                    showConfirmGrupettoChange(activity, actionLabel = "Replace Grupetto") {
                        showReplaceAppPicker(activity, app, replacements, onReplace)
                    }
                } else {
                    showReplaceAppPicker(activity, app, replacements, onReplace)
                }
            }
            root.addView(
                replaceBtn,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 66)).apply {
                    bottomMargin = StudioTheme.dp(activity, 12)
                },
            )
        }

        val removeBtn = bigDialogRowButton(
            activity,
            "Remove from Home",
            StudioTheme.TOOL_TOP,
            StudioTheme.RED,
            StudioTheme.TOOL_STROKE,
        ) {
            dialog.dismiss()
            if (isGrupetto) {
                showConfirmGrupettoChange(activity, actionLabel = "Remove Grupetto") {
                    onRemove()
                }
            } else {
                onRemove()
            }
        }
        root.addView(
            removeBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 66)).apply {
                bottomMargin = StudioTheme.dp(activity, 12)
            },
        )

        val cancelBtn = bigDialogRowButton(
            activity,
            "Cancel",
            StudioTheme.BG_BOT,
            StudioTheme.MUTED,
            StudioTheme.TOOL_STROKE,
        ) { dialog.dismiss() }
        root.addView(
            cancelBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 58)),
        )

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            setLayout((dm.widthPixels * 0.44f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.68f)
        }
        dialog.show()
    }

    private fun showConfirmGrupettoChange(
        activity: Activity,
        actionLabel: String,
        onConfirm: () -> Unit,
    ) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(true)

        val root = StudioTheme.column(activity).apply {
            background = StudioTheme.surface(
                activity,
                StudioTheme.MODAL_BG,
                StudioTheme.BG_BOT,
                StudioTheme.YELLOW,
                26,
                strokeDp = 2,
            )
            setPadding(
                StudioTheme.dp(activity, 32),
                StudioTheme.dp(activity, 28),
                StudioTheme.dp(activity, 32),
                StudioTheme.dp(activity, 28),
            )
        }
        root.addView(StudioTheme.label(activity, "$actionLabel?", 24f, StudioTheme.WHITE, bold = true))
        root.addView(
            StudioTheme.label(
                activity,
                "Grupetto shows your live ride stats over other apps and connects watches. You can always open it from All Apps or pin it back in Customize.",
                16f,
                StudioTheme.SUBTITLE,
            ).apply { setPadding(0, StudioTheme.dp(activity, 10), 0, StudioTheme.dp(activity, 22)) },
        )

        val btnRow = StudioTheme.row(activity).apply { gravity = Gravity.END }
        btnRow.addView(
            primaryActionButton(activity, "Keep Grupetto", StudioTheme.YELLOW, StudioTheme.INK) {
                dialog.dismiss()
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 54)).apply {
                rightMargin = StudioTheme.dp(activity, 12)
            },
        )
        btnRow.addView(
            primaryActionButton(activity, actionLabel, StudioTheme.TOOL_TOP, StudioTheme.RED) {
                dialog.dismiss()
                onConfirm()
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 54)),
        )
        root.addView(btnRow)

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            setLayout((dm.widthPixels * 0.48f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.68f)
        }
        dialog.show()
    }

    private fun showReplaceAppPicker(
        activity: Activity,
        currentApp: InstalledApp,
        candidates: List<InstalledApp>,
        onPick: (InstalledApp) -> Unit,
    ) {
        createModal(
            activity,
            "Replace ${currentApp.label}",
            "Pick an app to take this spot on Home",
            0.76f,
        ) { dialog, body ->
            val cols = 3
            candidates.chunked(cols).forEach { chunk ->
                val row = StudioTheme.row(activity)
                for (i in 0 until cols) {
                    val lp = LinearLayout.LayoutParams(0, StudioTheme.dp(activity, 82), 1f).apply {
                        if (i > 0) leftMargin = StudioTheme.dp(activity, 14)
                        bottomMargin = StudioTheme.dp(activity, 12)
                    }
                    if (i < chunk.size) {
                        val app = chunk[i]
                        val tile = StudioTheme.row(activity).apply {
                            background = StudioTheme.surface(
                                activity,
                                StudioTheme.CARD_TOP,
                                StudioTheme.CARD_BOT,
                                StudioTheme.CARD_STROKE,
                                20,
                            )
                            setPadding(StudioTheme.dp(activity, 18), 0, StudioTheme.dp(activity, 16), 0)
                        }
                        if (app.icon != null) {
                            tile.addView(
                                ImageView(activity).apply { setImageDrawable(app.icon) },
                                LinearLayout.LayoutParams(StudioTheme.dp(activity, 40), StudioTheme.dp(activity, 40)).apply {
                                    rightMargin = StudioTheme.dp(activity, 12)
                                },
                            )
                        }
                        tile.addView(
                            StudioTheme.label(activity, app.label, 20f, app.accentColor, bold = true, singleLine = true),
                            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                        )
                        StudioTheme.bindTouch(activity, tile, 20) {
                            dialog.dismiss()
                            onPick(app)
                        }
                        row.addView(tile, lp)
                    } else {
                        row.addView(View(activity), lp)
                    }
                }
                body.addView(row)
            }
        }
    }

    private fun bigDialogRowButton(
        activity: Activity,
        text: String,
        bgColor: Int,
        textColor: Int,
        strokeColor: Int,
        onClick: () -> Unit,
    ): TextView =
        StudioTheme.label(activity, text, 19f, textColor, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, bgColor, StudioTheme.CARD_BOT, strokeColor, 18)
            setPadding(StudioTheme.dp(activity, 22), 0, StudioTheme.dp(activity, 22), 0)
            StudioTheme.bindTouch(activity, this, 18, onClick)
        }

    private fun sectionHeading(activity: Activity, text: String): TextView =
        StudioTheme.label(activity, text, 14f, StudioTheme.LAVENDER, bold = true).apply {
            letterSpacing = 0.14f
            setPadding(0, StudioTheme.dp(activity, 6), 0, StudioTheme.dp(activity, 10))
        }

    private fun statusRow(activity: Activity, key: String, value: String, valueColor: Int): LinearLayout =
        StudioTheme.row(activity).apply {
            setPadding(0, StudioTheme.dp(activity, 6), 0, StudioTheme.dp(activity, 6))
            addView(
                StudioTheme.label(activity, key, 17f, StudioTheme.MUTED),
                LinearLayout.LayoutParams(StudioTheme.dp(activity, 280), LinearLayout.LayoutParams.WRAP_CONTENT),
            )
            addView(
                StudioTheme.label(activity, value, 17f, valueColor, bold = true),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
        }

    private fun actionPill(
        activity: Activity,
        text: String,
        textColor: Int,
        bgColor: Int,
        onClick: () -> Unit,
    ): TextView =
        StudioTheme.label(activity, text, 16f, textColor, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, bgColor, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 12)
            setPadding(StudioTheme.dp(activity, 16), 0, StudioTheme.dp(activity, 16), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                StudioTheme.dp(activity, 44),
            ).apply { leftMargin = StudioTheme.dp(activity, 8) }
            StudioTheme.bindTouch(activity, this, 12, onClick)
        }

    private fun primaryActionButton(
        activity: Activity,
        text: String,
        bgColor: Int,
        textColor: Int,
        onClick: () -> Unit,
    ): TextView =
        StudioTheme.label(activity, text, 17f, textColor, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, bgColor, bgColor, StudioTheme.CARD_STROKE, 16)
            setPadding(StudioTheme.dp(activity, 22), 0, StudioTheme.dp(activity, 22), 0)
            StudioTheme.bindTouch(activity, this, 16, onClick)
        }
}
