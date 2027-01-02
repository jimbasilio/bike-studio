package io.github.jimbasilio.bikestudio

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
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
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UpdateDialogController(
    private val activity: Activity,
    private val prefs: StudioPreferences,
    private val onCheckNow: () -> Unit,
    private val onSelectOpenRideVariant: (OpenRideVariant) -> Unit,
    private val onRequestInstallPermission: () -> Unit,
    private val onUpdateOne: (AppUpdateStatus) -> Unit,
    private val onUpdateAll: (List<AppUpdateStatus>) -> Unit,
    private val onToggleBetaUpdates: (Boolean) -> Unit = {},
    private val onGetApps: () -> Unit = {},
    private val onFreeUpSpace: () -> Unit = {},
    private val onDismissProgress: () -> Unit = {},
    private val onDismissed: () -> Unit,
) {
    val dialog: Dialog = Dialog(activity)
    private val subtitleView: TextView
    private val refreshBtn: TextView
    private val bodyContainer: LinearLayout
    private val footerContainer: LinearLayout
    private val expandedNotes = mutableMapOf<String, Boolean>()
    private var unsupportedExpanded = false
    private var checkingNow = false
    private var busyNow = false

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
        titleCol.addView(StudioTheme.label(activity, "App Updates", 30f, StudioTheme.WHITE, bold = true))
        subtitleView = StudioTheme.label(activity, "Checking for updates…", 16f, StudioTheme.MUTED).apply {
            setPadding(0, StudioTheme.dp(activity, 4), 0, 0)
        }
        titleCol.addView(subtitleView)
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val moreAppsBtn = StudioTheme.label(activity, "More Apps", 17f, StudioTheme.CYAN, bold = true).apply {
            setLabelIcon(R.drawable.ic_arrow_outward, atEnd = true)
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, StudioTheme.CARD_TOP, StudioTheme.CARD_BOT, StudioTheme.CARD_STROKE, 16)
            setPadding(StudioTheme.dp(activity, 20), 0, StudioTheme.dp(activity, 20), 0)
        }
        StudioTheme.bindTouch(activity, moreAppsBtn, 16) {
            dialog.dismiss()
            onGetApps()
        }
        header.addView(
            moreAppsBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)).apply {
                rightMargin = StudioTheme.dp(activity, 12)
            },
        )

        refreshBtn = StudioTheme.label(activity, "Refresh", 17f, StudioTheme.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, StudioTheme.CARD_TOP, StudioTheme.CARD_BOT, StudioTheme.CARD_STROKE, 16)
            setPadding(StudioTheme.dp(activity, 22), 0, StudioTheme.dp(activity, 22), 0)
        }
        StudioTheme.bindTouch(activity, refreshBtn, 16) {
            if (!checkingNow && !busyNow) onCheckNow()
        }
        header.addView(
            refreshBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)).apply {
                rightMargin = StudioTheme.dp(activity, 12)
            },
        )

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

        val footerDivider = View(activity).apply { setBackgroundColor(StudioTheme.TOOL_STROKE) }
        root.addView(
            footerDivider,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 1)).apply {
                topMargin = StudioTheme.dp(activity, 10)
                bottomMargin = StudioTheme.dp(activity, 12)
            },
        )
        footerContainer = StudioTheme.column(activity)
        root.addView(
            footerContainer,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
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
        statuses: List<AppUpdateStatus>,
        report: BikeHealthReport?,
        checking: Boolean,
        progress: InstallProgress,
        canInstall: Boolean,
    ) {
        if (!dialog.isShowing) return

        val busy = progress is InstallProgress.Downloading ||
            progress is InstallProgress.Staging ||
            progress is InstallProgress.AwaitingConfirmation
        checkingNow = checking
        busyNow = busy

        refreshBtn.text = if (checking) "Checking…" else "Refresh"
        refreshBtn.setTextColor(if (checking || busy) StudioTheme.MUTED else StudioTheme.WHITE)

        val lastChecked = prefs.lastUpdateCheckMs
        val availableCount = statuses.count { it.hasUpdate }
        val errorCount = statuses.count { it.error != null }
        val hasOtherApps = statuses.any { it.isInstalled && it.app.group == UpdateGroup.OTHER }
        val noun = if (hasOtherApps) "app" else "ride app"
        val pluralNoun = if (hasOtherApps) "apps" else "ride apps"
        subtitleView.text = when {
            checking && lastChecked > 0L -> "Checking for updates…  ·  Last checked ${formatRecency(lastChecked)}"
            checking -> "Checking for updates…"
            availableCount == 0 && errorCount > 0 -> "Couldn't check all $pluralNoun  ·  Check Wi-Fi and tap Refresh"
            availableCount == 0 -> "${pluralNoun.replaceFirstChar { it.uppercase() }} up to date  ·  ${formatCheckedLabel(lastChecked)}"
            availableCount == 1 -> "1 $noun update available  ·  ${formatCheckedLabel(lastChecked)}"
            else -> "$availableCount $noun updates available  ·  ${formatCheckedLabel(lastChecked)}"
        }

        bodyContainer.removeAllViews()
        footerContainer.removeAllViews()
        footerContainer.addView(
            buildBetaChannelRow(busy),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        // 1. One-time install permission prompt if not granted yet
        if (!canInstall) {
            val permCard = StudioTheme.row(activity).apply {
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
            textCol.addView(
                StudioTheme.label(activity, "Allow app updates", 18f, StudioTheme.YELLOW, bold = true),
            )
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
            permCard.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val allowBtn = pillButton(activity, "Open Settings", StudioTheme.YELLOW, StudioTheme.INK, enabled = true) {
                onRequestInstallPermission()
            }
            allowBtn.setLabelIcon(R.drawable.ic_arrow_right, atEnd = true)
            permCard.addView(
                allowBtn,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 48)).apply {
                    leftMargin = StudioTheme.dp(activity, 16)
                },
            )
            bodyContainer.addView(
                permCard,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 16)
                },
            )
        }

        // 1b. Storage warning banner (only when storage is low/critical or blocks a pending update)
        val liveStorage = BikeHealth.inspectStorage(prefs).takeIf { it.totalMb > 0L } ?: report?.storage
        liveStorage?.takeIf { it.totalMb > 0L }?.let { st ->
            val blockedInfo: Pair<AppUpdateStatus, Pair<Long, Boolean>>? = statuses.firstNotNullOfOrNull { status ->
                if (!status.hasUpdate) return@firstNotNullOfOrNull null
                val exact = status.latestRelease?.apkSizeBytes ?: 0L
                val shortfall = when {
                    exact > 0L -> ApkInstaller.shortfallMbForDownload(st.availableBytes, exact) to false
                    status.app.approxSizeMb > 0 -> ApkInstaller.shortfallMbForApprox(st.availableBytes, status.app.approxSizeMb) to true
                    else -> return@firstNotNullOfOrNull null
                }
                if (shortfall.first > 0L) status to shortfall else null
            }
            if (st.level != StorageLevel.HEALTHY || blockedInfo != null) {
                val isRed = st.level == StorageLevel.CRITICAL || blockedInfo != null
                val accent = if (isRed) StudioTheme.RED else StudioTheme.YELLOW
                val title = if (blockedInfo != null) {
                    "Not enough space to update ${blockedInfo.first.app.displayName}"
                } else {
                    "Low storage"
                }
                val detail = if (blockedInfo != null) {
                    val (moreMb, isApprox) = blockedInfo.second
                    val prefix = if (isApprox) "~" else ""
                    "${st.formattedFree()}  ·  Needs $prefix${BikeHealth.formatMb(moreMb)} more space"
                } else {
                    "${st.formattedFree()}  ·  Bike Studio keeps ${ApkInstaller.STORAGE_SAFETY_FLOOR_MB} MB free for safe updates"
                }
                val warnCard = StudioTheme.row(activity).apply {
                    background = StudioTheme.surface(
                        activity,
                        StudioTheme.TOOL_TOP,
                        StudioTheme.TOOL_BOT,
                        accent,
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
                val col = StudioTheme.column(activity)
                col.addView(
                    StudioTheme.label(activity, title, 17f, accent, bold = true).apply {
                        setLabelIcon(R.drawable.ic_status_dot)
                    },
                )
                col.addView(
                    StudioTheme.label(activity, detail, 14f, StudioTheme.SUBTITLE).apply {
                        setPadding(0, StudioTheme.dp(activity, 3), 0, 0)
                    },
                )
                warnCard.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                val freeBtn = pillButton(
                    activity,
                    "Free Up Space",
                    if (isRed) StudioTheme.YELLOW else StudioTheme.CARD_TOP,
                    if (isRed) StudioTheme.INK else StudioTheme.WHITE,
                    enabled = true,
                ) {
                    dialog.dismiss()
                    onFreeUpSpace()
                }
                warnCard.addView(
                    freeBtn,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 44)).apply {
                        leftMargin = StudioTheme.dp(activity, 14)
                    },
                )
                bodyContainer.addView(
                    warnCard,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = StudioTheme.dp(activity, 16)
                    },
                )
            }
        }

        // 2. Batch update button (only when 2+ updates are available)
        if (availableCount > 1) {
            val toolbar = StudioTheme.row(activity).apply {
                setPadding(0, 0, 0, StudioTheme.dp(activity, 16))
            }
            val updateAllBtn = pillButton(
                activity,
                "Update All ($availableCount)",
                if (!busy && canInstall) StudioTheme.YELLOW else StudioTheme.TOOL_TOP,
                if (!busy && canInstall) StudioTheme.INK else StudioTheme.MUTED,
                enabled = !busy,
            ) {
                if (!canInstall) {
                    onRequestInstallPermission()
                } else {
                    onUpdateAll(statuses)
                }
            }
            toolbar.addView(
                updateAllBtn,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 48)),
            )
            AppUpdateEngine.formatBatchDownloadSize(statuses)?.let { totalSize ->
                toolbar.addView(
                    StudioTheme.label(activity, "$totalSize total download", 15f, StudioTheme.MUTED, singleLine = true),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        leftMargin = StudioTheme.dp(activity, 14)
                    },
                )
            }
            bodyContainer.addView(toolbar)
        }

        // 3. Active progress / result banner
        renderProgressBanner(progress)?.let { banner ->
            bodyContainer.addView(
                banner,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 16)
                },
            )
        }

        // 4. Per-app cards (Installed first, then Available to Install)
        if (statuses.isEmpty()) {
            bodyContainer.addView(
                StudioTheme.label(
                    activity,
                    "No ride apps found to check.",
                    18f,
                    StudioTheme.MUTED,
                ),
            )
            return
        }

        val installedRideList = statuses.filter { !it.isUnsupported && it.isInstalled && it.app.group == UpdateGroup.RIDE }
        val installedOtherList = statuses.filter { !it.isUnsupported && it.isInstalled && it.app.group == UpdateGroup.OTHER }
        val availableList = statuses.filter { !it.isUnsupported && !it.isInstalled }
        val unsupportedList = statuses.filter { it.isUnsupported }

        for (status in installedRideList) {
            bodyContainer.addView(
                buildAppCard(status, report, busy, canInstall, progress),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 14)
                },
            )
        }

        if (installedOtherList.isNotEmpty()) {
            bodyContainer.addView(
                StudioTheme.label(activity, "OTHER APPS", 14f, StudioTheme.LAVENDER, bold = true).apply {
                    letterSpacing = 0.14f
                    setPadding(0, StudioTheme.dp(activity, 8), 0, StudioTheme.dp(activity, 10))
                },
            )
            for (status in installedOtherList) {
                bodyContainer.addView(
                    buildAppCard(status, report, busy, canInstall, progress),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = StudioTheme.dp(activity, 14)
                    },
                )
            }
        }

        if (availableList.isNotEmpty()) {
            bodyContainer.addView(
                StudioTheme.label(activity, "RECOMMENDED FOR YOUR SETUP", 14f, StudioTheme.CYAN, bold = true).apply {
                    letterSpacing = 0.14f
                    setPadding(0, StudioTheme.dp(activity, 8), 0, StudioTheme.dp(activity, 10))
                },
            )
            for (status in availableList) {
                bodyContainer.addView(
                    buildAppCard(status, report, busy, canInstall, progress),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = StudioTheme.dp(activity, 14)
                    },
                )
            }
        }

        if (unsupportedList.isNotEmpty()) {
            bodyContainer.addView(
                buildUnsupportedDisclosure(unsupportedList),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = StudioTheme.dp(activity, 4)
                    bottomMargin = StudioTheme.dp(activity, 8)
                },
            )
        }

        bodyContainer.addView(
            StudioTheme.label(
                activity,
                "Installed apps update here (Android asks you to confirm each install). To add new apps, tap More Apps.",
                14f,
                StudioTheme.MUTED,
            ).apply { setPadding(0, StudioTheme.dp(activity, 4), 0, 0) },
        )
    }

    private fun buildBetaChannelRow(busy: Boolean): LinearLayout {
        val enabled = prefs.includeBetaUpdates
        val row = StudioTheme.row(activity).apply {
            background = StudioTheme.surface(
                activity,
                StudioTheme.TOOL_TOP,
                StudioTheme.TOOL_BOT,
                if (enabled) StudioTheme.LAVENDER else StudioTheme.TOOL_STROKE,
                14,
                strokeDp = if (enabled) 2 else 1,
            )
            setPadding(
                StudioTheme.dp(activity, 18),
                StudioTheme.dp(activity, 10),
                StudioTheme.dp(activity, 18),
                StudioTheme.dp(activity, 10),
            )
        }
        val labelRow = StudioTheme.row(activity)
        labelRow.addView(
            StudioTheme.label(
                activity,
                "Include beta updates",
                16f,
                if (enabled) StudioTheme.WHITE else StudioTheme.SUBTITLE,
                bold = true,
                singleLine = true,
            ),
        )
        labelRow.addView(
            StudioTheme.label(
                activity,
                if (enabled) "  ·  Beta channel on — early versions may have bugs" else "  ·  Early versions, may have bugs",
                14f,
                if (enabled) StudioTheme.LAVENDER else StudioTheme.MUTED,
                singleLine = true,
            ),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        row.addView(labelRow, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val toggle = Switch(activity).apply {
            isChecked = enabled
            isEnabled = !busy
            contentDescription = "Include beta updates"
            thumbTintList = ColorStateList.valueOf(if (enabled) StudioTheme.YELLOW else StudioTheme.MUTED)
            trackTintList = ColorStateList.valueOf(if (enabled) 0x94f5c144.toInt() else 0x55ffffff)
            setOnCheckedChangeListener { _, checked ->
                if (!busy) onToggleBetaUpdates(checked)
            }
        }
        row.addView(
            toggle,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = StudioTheme.dp(activity, 16)
            },
        )
        if (!busy) {
            StudioTheme.bindTouch(activity, row, 14) {
                toggle.isChecked = !toggle.isChecked
            }
        }
        return row
    }

    private fun disclosureIcon(expanded: Boolean) =
        if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more

    private fun buildUnsupportedDisclosure(unsupported: List<AppUpdateStatus>): LinearLayout {
        val wrap = StudioTheme.column(activity)
        val divider = View(activity).apply { setBackgroundColor(StudioTheme.TOOL_STROKE) }
        wrap.addView(
            divider,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 1)),
        )

        val count = unsupported.size
        val summaryText = if (count == 1) {
            "1 app needs a newer Android version"
        } else {
            "$count apps need a newer Android version"
        }

        val chevronView = StudioTheme.icon(activity, disclosureIcon(unsupportedExpanded), StudioTheme.LAVENDER).apply {
            setPadding(StudioTheme.dp(activity, 12), 0, StudioTheme.dp(activity, 4), 0)
        }

        val headerRow = StudioTheme.row(activity).apply {
            minimumHeight = StudioTheme.dp(activity, 48)
            setPadding(
                StudioTheme.dp(activity, 6),
                StudioTheme.dp(activity, 10),
                StudioTheme.dp(activity, 6),
                StudioTheme.dp(activity, 10),
            )
            contentDescription = "$summaryText, ${if (unsupportedExpanded) "expanded" else "collapsed"}"
        }
        headerRow.addView(
            StudioTheme.label(activity, summaryText, 14f, StudioTheme.MUTED),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        headerRow.addView(chevronView)

        val detailsCol = StudioTheme.column(activity).apply {
            setPadding(StudioTheme.dp(activity, 6), 0, StudioTheme.dp(activity, 6), StudioTheme.dp(activity, 8))
            visibility = if (unsupportedExpanded) View.VISIBLE else View.GONE
        }
        for (item in unsupported) {
            val row = StudioTheme.row(activity).apply {
                setPadding(0, StudioTheme.dp(activity, 2), 0, StudioTheme.dp(activity, 4))
            }
            row.addView(
                StudioTheme.label(activity, item.app.displayName, 14f, StudioTheme.SUBTITLE, bold = true),
            )
            row.addView(
                StudioTheme.label(activity, "  ·  Needs ${item.app.minAndroidLabel()} or later", 14f, StudioTheme.MUTED),
            )
            detailsCol.addView(row)
        }

        StudioTheme.bindTouch(activity, headerRow, 12) {
            unsupportedExpanded = !unsupportedExpanded
            detailsCol.visibility = if (unsupportedExpanded) View.VISIBLE else View.GONE
            chevronView.setImageResource(disclosureIcon(unsupportedExpanded))
            headerRow.contentDescription = "$summaryText, ${if (unsupportedExpanded) "expanded" else "collapsed"}"
        }

        wrap.addView(headerRow)
        wrap.addView(detailsCol)
        return wrap
    }

    private fun renderProgressBanner(progress: InstallProgress): View? {
        return when (progress) {
            is InstallProgress.Idle -> null
            is InstallProgress.Downloading -> {
                val card = progressCard(StudioTheme.CYAN)
                val queuePrefix = if (progress.queueTotal > 1) {
                    "(${progress.queueIndex}/${progress.queueTotal})  "
                } else {
                    ""
                }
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
                        "${queuePrefix}Downloading ${progress.displayName} ${progress.version}$sizeInfo",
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

            is InstallProgress.Staging -> {
                progressCard(StudioTheme.CYAN).apply {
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
            }

            is InstallProgress.AwaitingConfirmation -> {
                val promptText = if (progress.packageName == activity.packageName) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        "Tap Install on Android's prompt. Bike Studio will reopen when it's done."
                    } else {
                        "Tap Install on Android's prompt, then tap Open when it's done."
                    }
                } else {
                    "Tap Install or Update on Android's prompt to finish ${progress.displayName} ${progress.version}."
                }
                progressCard(StudioTheme.YELLOW).apply {
                    addView(
                        StudioTheme.label(
                            activity,
                            promptText,
                            17f,
                            StudioTheme.YELLOW,
                            bold = true,
                        ),
                    )
                }
            }

            is InstallProgress.Succeeded -> {
                dismissibleProgressCard(
                    strokeColor = StudioTheme.GREEN,
                    message = "Installed ${progress.displayName} ${progress.version}",
                    icon = R.drawable.ic_check,
                    textColor = StudioTheme.GREEN,
                    textSizeSp = 17f,
                    bold = true,
                )
            }

            is InstallProgress.Failed -> {
                val color = if (progress.cancelled) StudioTheme.MUTED else StudioTheme.RED
                dismissibleProgressCard(
                    strokeColor = color,
                    message = "${progress.displayName}: ${progress.message}",
                    textColor = color,
                    textSizeSp = 16f,
                    bold = !progress.cancelled,
                )
            }
        }
    }

    private fun buildAppCard(
        status: AppUpdateStatus,
        report: BikeHealthReport?,
        busy: Boolean,
        canInstall: Boolean,
        progress: InstallProgress,
    ): LinearLayout {
        val showOpenRideSwitcher = status.app.packageName == AppCatalog.PKG_OPENRIDE &&
            report != null &&
            report.openRideInstalled &&
            report.openRideBetaInstalled
        val accentStroke = when {
            status.hasUpdate -> StudioTheme.YELLOW
            status.canFreshInstall -> StudioTheme.CYAN
            else -> StudioTheme.CARD_STROKE
        }
        val card = StudioTheme.column(activity).apply {
            background = StudioTheme.surface(
                activity,
                StudioTheme.CARD_TOP,
                StudioTheme.CARD_BOT,
                accentStroke,
                20,
                strokeDp = if (status.hasUpdate) 2 else 1,
            )
            setPadding(
                StudioTheme.dp(activity, 22),
                StudioTheme.dp(activity, 18),
                StudioTheme.dp(activity, 22),
                StudioTheme.dp(activity, 18),
            )
        }

        // Top row: Icon + Name/Version + Action button
        val topRow = StudioTheme.row(activity)
        val iconView: View = try {
            val icon = activity.packageManager.getApplicationIcon(status.app.packageName)
            ImageView(activity).apply { setImageDrawable(icon) }
        } catch (_: Exception) {
            StudioTheme.label(
                activity,
                status.app.displayName.take(1).uppercase(),
                20f,
                StudioTheme.CYAN,
                bold = true,
            ).apply {
                gravity = Gravity.CENTER
                background = StudioTheme.surface(activity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 12)
            }
        }
        topRow.addView(
            iconView,
            LinearLayout.LayoutParams(StudioTheme.dp(activity, 44), StudioTheme.dp(activity, 44)).apply {
                rightMargin = StudioTheme.dp(activity, 14)
            },
        )

        val infoCol = StudioTheme.column(activity)
        val titleLine = StudioTheme.row(activity)
        titleLine.addView(StudioTheme.label(activity, status.app.displayName, 21f, StudioTheme.WHITE, bold = true))
        val isInstalledBeta = status.isInstalled && AppUpdateEngine.isPrereleaseVersion(status.installedVersion)
        val isBetaUpdate = status.hasUpdate && status.latestRelease?.prerelease == true
        val isBetaFreshInstall = status.canFreshInstall && status.latestRelease?.prerelease == true
        if (isBetaUpdate || isBetaFreshInstall || isInstalledBeta) {
            val badgeText = if (isBetaUpdate) "BETA UPDATE" else "BETA"
            val badge = StudioTheme.label(activity, badgeText, 12f, StudioTheme.LAVENDER, bold = true).apply {
                gravity = Gravity.CENTER
                letterSpacing = 0.08f
                background = StudioTheme.surface(
                    activity,
                    StudioTheme.TOOL_TOP,
                    StudioTheme.TOOL_BOT,
                    StudioTheme.LAVENDER,
                    8,
                )
                setPadding(
                    StudioTheme.dp(activity, 9),
                    StudioTheme.dp(activity, 3),
                    StudioTheme.dp(activity, 9),
                    StudioTheme.dp(activity, 3),
                )
            }
            titleLine.addView(
                badge,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = StudioTheme.dp(activity, 10)
                },
            )
        }
        infoCol.addView(titleLine)

        val installedLabel = AppUpdateEngine.formatVersionLabel(status.installedVersion)
        val installedSizeNote = AppUpdateEngine.formatPackageSize(status.installedSizeBytes)
            ?.let { "  ·  $it" }.orEmpty()
        val downloadSizeNote = status.latestRelease?.let { latest ->
            AppUpdateEngine.formatPackageSize(latest.apkSizeBytes, status.app.approxSizeMb)
                ?.let { "  ·  $it download" }
        }.orEmpty()
        val (versionText, versionColor) = when {
            showOpenRideSwitcher -> "Choose which installed version opens when you tap Take a Class." to StudioTheme.SUBTITLE

            !status.isInstalled && status.canFreshInstall -> {
                val latest = status.latestRelease!!
                val dateNote = if (latest.publishedDate.isNotEmpty()) "  ·  ${latest.publishedDate}" else ""
                "Not installed  ·  Latest ${AppUpdateEngine.formatVersionLabel(latest.tagName)}$dateNote$downloadSizeNote" to StudioTheme.CYAN
            }

            !status.isInstalled && status.error != null -> "Not installed  ·  ${status.error}" to StudioTheme.ORANGE
            !status.isInstalled -> "Not installed  ·  No release available yet" to StudioTheme.MUTED

            status.hasUpdate -> {
                val latest = status.latestRelease!!
                val countNote = if (status.newerReleases.size > 1) {
                    "  (${status.newerReleases.size} releases)"
                } else {
                    ""
                }
                val dateNote = if (latest.publishedDate.isNotEmpty()) "  ·  ${latest.publishedDate}" else ""
                "$installedLabel to ${AppUpdateEngine.formatVersionLabel(latest.tagName)}$countNote$dateNote$downloadSizeNote" to StudioTheme.YELLOW
            }

            status.managedElsewhere ->
                "$installedLabel installed$installedSizeNote  ·  Signed differently — keep updating where you installed it" to StudioTheme.MUTED
            status.error != null -> "$installedLabel$installedSizeNote  ·  ${status.error}" to StudioTheme.ORANGE
            isInstalledBeta && !prefs.includeBetaUpdates ->
                "$installedLabel installed$installedSizeNote  ·  Next full release will appear here" to StudioTheme.SUBTITLE
            status.latestRelease == null -> "$installedLabel$installedSizeNote  ·  No published release yet" to StudioTheme.MUTED
            else -> "$installedLabel installed$installedSizeNote" to StudioTheme.MUTED
        }
        infoCol.addView(
            StudioTheme.label(activity, versionText, 15f, versionColor, bold = status.hasUpdate).apply {
                setPadding(0, StudioTheme.dp(activity, 3), 0, 0)
            },
        )
        topRow.addView(infoCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val isThisActive = when (progress) {
            is InstallProgress.Downloading -> progress.packageName == status.app.packageName
            is InstallProgress.Staging -> progress.packageName == status.app.packageName
            is InstallProgress.AwaitingConfirmation -> progress.packageName == status.app.packageName
            else -> false
        }

        if (status.isActionable) {
            val btnLabel = when {
                isThisActive && !status.isInstalled -> "Installing…"
                isThisActive -> "Updating…"
                !status.isInstalled -> "Install"
                else -> "Update"
            }
            val activeBg = if (status.hasUpdate) StudioTheme.YELLOW else StudioTheme.CYAN
            val btn = pillButton(
                activity,
                btnLabel,
                if (!busy && canInstall) activeBg else StudioTheme.TOOL_TOP,
                if (!busy && canInstall) StudioTheme.INK else StudioTheme.MUTED,
                enabled = !busy,
            ) {
                if (!canInstall) {
                    onRequestInstallPermission()
                } else {
                    onUpdateOne(status)
                }
            }
            topRow.addView(
                btn,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 46)).apply {
                    leftMargin = StudioTheme.dp(activity, 14)
                },
            )
        } else if (status.managedElsewhere) {
            val badge = StudioTheme.label(
                activity,
                "Managed elsewhere",
                14f,
                StudioTheme.MUTED,
                bold = true,
            ).apply {
                setPadding(StudioTheme.dp(activity, 14), 0, StudioTheme.dp(activity, 6), 0)
            }
            topRow.addView(badge)
        } else if (status.isInstalled && status.latestRelease != null && status.error == null) {
            val badge = StudioTheme.label(
                activity,
                "Up to date",
                15f,
                StudioTheme.GREEN,
                bold = true,
            ).apply {
                setLabelIcon(R.drawable.ic_check)
                setPadding(StudioTheme.dp(activity, 14), 0, StudioTheme.dp(activity, 6), 0)
            }
            topRow.addView(badge)
        }
        card.addView(topRow)

        if (showOpenRideSwitcher && report != null) {
            card.addView(
                buildOpenRideVariantRow(report),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = StudioTheme.dp(activity, 14)
                },
            )
        }

        // Changelog section: expanded by default when an update is available, toggleable otherwise
        val notesToShow: List<ReleaseInfo> = when {
            status.newerReleases.isNotEmpty() -> status.newerReleases
            status.latestRelease != null -> listOf(status.latestRelease)
            else -> emptyList()
        }
        if (notesToShow.isNotEmpty()) {
            val toggleView = StudioTheme.label(activity, "", 14f, StudioTheme.LAVENDER, bold = true).apply {
                gravity = Gravity.CENTER_VERTICAL
                minHeight = StudioTheme.dp(activity, 48)
                setPadding(0, StudioTheme.dp(activity, 8), StudioTheme.dp(activity, 12), StudioTheme.dp(activity, 8))
            }
            val notesBox = StudioTheme.column(activity).apply {
                background = StudioTheme.surface(
                    activity,
                    StudioTheme.TOOL_TOP,
                    StudioTheme.TOOL_BOT,
                    StudioTheme.TOOL_STROKE,
                    14,
                )
                setPadding(
                    StudioTheme.dp(activity, 18),
                    StudioTheme.dp(activity, 14),
                    StudioTheme.dp(activity, 18),
                    StudioTheme.dp(activity, 14),
                )
            }
            notesBox.addView(
                StudioTheme.label(
                    activity,
                    AppUpdateEngine.formatCombinedChangelog(notesToShow),
                    15f,
                    StudioTheme.SUBTITLE,
                ).apply { setLineSpacing(StudioTheme.dp(activity, 4).toFloat(), 1.0f) },
            )

            fun renderNotes(expanded: Boolean) {
                notesBox.visibility = if (expanded) View.VISIBLE else View.GONE
                toggleView.text = when {
                    expanded && status.hasUpdate -> "Hide what's new"
                    expanded -> "Hide release notes"
                    status.hasUpdate -> "What's new (${notesToShow.size})"
                    else -> "View ${AppUpdateEngine.formatVersionLabel(notesToShow.first().tagName)} release notes"
                }
                toggleView.setLabelIcon(disclosureIcon(expanded), atEnd = true)
            }
            renderNotes(expandedNotes[status.app.packageName] ?: status.hasUpdate)
            StudioTheme.bindTouch(activity, toggleView, 10) {
                val expanded = notesBox.visibility != View.VISIBLE
                expandedNotes[status.app.packageName] = expanded
                renderNotes(expanded)
            }

            card.addView(
                toggleView,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
            card.addView(
                notesBox,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = StudioTheme.dp(activity, 6)
                },
            )
        }

        return card
    }

    private fun dismissibleProgressCard(
        strokeColor: Int,
        message: String,
        textColor: Int,
        textSizeSp: Float,
        bold: Boolean,
        icon: Int? = null,
    ): LinearLayout = progressCard(strokeColor).apply {
        val row = StudioTheme.row(activity)
        row.addView(
            StudioTheme.label(activity, message, textSizeSp, textColor, bold = bold).apply { setLabelIcon(icon) },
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
        activity: Activity,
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

    private fun buildOpenRideVariantRow(report: BikeHealthReport): LinearLayout {
        val selected = prefs.preferredOpenRide
        val row = StudioTheme.row(activity).apply {
            gravity = Gravity.FILL_VERTICAL
        }

        val stdVer = report.openRideVersion?.takeIf { it.isNotEmpty() }
            ?.let { AppUpdateEngine.formatVersionLabel(it) } ?: "Installed"
        val betaVer = report.openRideBetaVersion?.takeIf { it.isNotEmpty() }
            ?.let { AppUpdateEngine.formatVersionLabel(it) } ?: "Installed"
        val stdSizeNote = installedSizeLabelFor(AppCatalog.PKG_OPENRIDE)?.let { "  ·  $it" }.orEmpty()
        val betaSizeNote = installedSizeLabelFor(AppCatalog.PKG_OPENRIDE_BETA)?.let { "  ·  $it" }.orEmpty()

        row.addView(
            variantOptionCard(
                title = "Standard",
                version = "$stdVer  ·  Installed$stdSizeNote",
                selected = selected == OpenRideVariant.STANDARD,
                accent = StudioTheme.GREEN,
                buttonText = "Use Standard",
                onPick = { onSelectOpenRideVariant(OpenRideVariant.STANDARD) },
            ),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = StudioTheme.dp(activity, 12)
            },
        )
        row.addView(
            variantOptionCard(
                title = "Beta",
                version = "$betaVer  ·  Installed$betaSizeNote",
                selected = selected == OpenRideVariant.BETA,
                accent = StudioTheme.LAVENDER,
                buttonText = "Use Beta",
                onPick = { onSelectOpenRideVariant(OpenRideVariant.BETA) },
            ),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        return row
    }

    private fun installedSizeLabelFor(packageName: String): String? = try {
        val info = activity.packageManager.getApplicationInfo(packageName, 0)
        AppUpdateEngine.formatPackageSize(AppUpdateEngine.installedPackageSizeBytes(info))
    } catch (_: Exception) {
        null
    }

    private fun variantOptionCard(
        title: String,
        version: String,
        selected: Boolean,
        accent: Int,
        buttonText: String,
        onPick: () -> Unit,
    ): LinearLayout {
        val box = StudioTheme.column(activity).apply {
            background = StudioTheme.surface(
                activity,
                if (selected) StudioTheme.HERO_TOP else StudioTheme.TOOL_TOP,
                if (selected) StudioTheme.CARD_BOT else StudioTheme.TOOL_BOT,
                if (selected) accent else StudioTheme.TOOL_STROKE,
                16,
                strokeDp = if (selected) 2 else 1,
            )
            setPadding(
                StudioTheme.dp(activity, 18),
                StudioTheme.dp(activity, 14),
                StudioTheme.dp(activity, 18),
                StudioTheme.dp(activity, 14),
            )
        }
        val header = StudioTheme.row(activity)
        val textCol = StudioTheme.column(activity)
        textCol.addView(StudioTheme.label(activity, title, 18f, StudioTheme.WHITE, bold = true))
        textCol.addView(
            StudioTheme.label(activity, version, 14f, StudioTheme.MUTED).apply {
                setPadding(0, StudioTheme.dp(activity, 3), 0, 0)
            },
        )
        header.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (selected) {
            header.addView(
                StudioTheme.label(activity, "Selected", 15f, accent, bold = true).apply {
                    setLabelIcon(R.drawable.ic_check)
                    setPadding(StudioTheme.dp(activity, 12), 0, 0, 0)
                },
            )
        } else {
            header.addView(
                pillButton(activity, buttonText, accent, StudioTheme.INK, enabled = true, onClick = onPick),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 42)).apply {
                    leftMargin = StudioTheme.dp(activity, 12)
                },
            )
        }
        box.addView(header)
        if (!selected) {
            StudioTheme.bindTouch(activity, box, 16, onPick)
        }
        return box
    }

    private fun formatMb(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))

    private fun formatRecency(ms: Long): String {
        val ageMs = System.currentTimeMillis() - ms
        return if (ageMs in 0..60_000L) "just now" else formatTimestamp(ms)
    }

    private fun formatCheckedLabel(ms: Long): String {
        if (ms <= 0L) return "Not checked yet"
        val ageMs = System.currentTimeMillis() - ms
        return if (ageMs in 0..60_000L) "Checked just now" else "Checked ${formatTimestamp(ms)}"
    }

    private fun formatTimestamp(ms: Long): String =
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(ms))
}
