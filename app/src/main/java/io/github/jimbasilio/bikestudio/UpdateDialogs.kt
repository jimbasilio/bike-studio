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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UpdateDialogController(
    private val activity: Activity,
    private val prefs: StudioPreferences,
    private val onCheckNow: () -> Unit,
    private val onTogglePrereleases: (Boolean) -> Unit,
    private val onRequestInstallPermission: () -> Unit,
    private val onUpdateOne: (AppUpdateStatus) -> Unit,
    private val onUpdateAll: (List<AppUpdateStatus>) -> Unit,
    private val onDismissed: () -> Unit,
) {
    val dialog: Dialog = Dialog(activity)
    private val subtitleView: TextView
    private val bodyContainer: LinearLayout
    private val expandedNotes = mutableMapOf<String, Boolean>()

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
        subtitleView = StudioTheme.label(activity, "Official GitHub Releases", 16f, StudioTheme.MUTED).apply {
            setPadding(0, StudioTheme.dp(activity, 4), 0, 0)
        }
        titleCol.addView(subtitleView)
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
            setPadding(0, StudioTheme.dp(activity, 18), 0, StudioTheme.dp(activity, 8))
        }
        scroll.addView(bodyContainer)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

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
        checking: Boolean,
        progress: InstallProgress,
        canInstall: Boolean,
    ) {
        if (!dialog.isShowing) return

        val lastChecked = prefs.lastUpdateCheckMs
        val checkedLabel = when {
            checking -> "Checking GitHub Releases…"
            lastChecked <= 0L -> "Not checked yet"
            else -> "Checked ${formatTimestamp(lastChecked)}"
        }
        val availableCount = statuses.count { it.hasUpdate }
        val summaryPart = when {
            checking -> "Checking for updates"
            availableCount == 0 -> "Up to date"
            availableCount == 1 -> "1 update available"
            else -> "$availableCount updates available"
        }
        subtitleView.text = "$summaryPart  ·  $checkedLabel"

        bodyContainer.removeAllViews()

        val busy = progress is InstallProgress.Downloading ||
            progress is InstallProgress.Staging ||
            progress is InstallProgress.AwaitingConfirmation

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
                    "Turn on \"Allow from this source\" for Bike Studio. You only need to do this once.",
                    15f,
                    StudioTheme.SUBTITLE,
                ).apply { setPadding(0, StudioTheme.dp(activity, 4), 0, 0) },
            )
            permCard.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val allowBtn = pillButton(activity, "Open Settings  →", StudioTheme.YELLOW, StudioTheme.INK, enabled = true) {
                onRequestInstallPermission()
            }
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

        // 2. Top toolbar: Update All + Check Now + Pre-release toggle
        val toolbar = StudioTheme.row(activity).apply {
            setPadding(0, 0, 0, StudioTheme.dp(activity, 16))
        }
        if (availableCount > 0) {
            val updateAllLabel = if (availableCount == 1) "Update" else "Update All ($availableCount)"
            val updateAllBtn = pillButton(
                activity,
                updateAllLabel,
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
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 48)).apply {
                    rightMargin = StudioTheme.dp(activity, 12)
                },
            )
        }

        val checkBtn = pillButton(
            activity,
            if (checking) "Checking…" else "Check for Updates",
            StudioTheme.CARD_TOP,
            if (checking || busy) StudioTheme.MUTED else StudioTheme.WHITE,
            enabled = !checking && !busy,
        ) { onCheckNow() }
        toolbar.addView(
            checkBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 48)).apply {
                rightMargin = StudioTheme.dp(activity, 12)
            },
        )

        val preEnabled = prefs.includePrereleases
        val preBtn = pillButton(
            activity,
            if (preEnabled) "Beta Updates: On" else "Beta Updates: Off",
            if (preEnabled) StudioTheme.HERO_TOP else StudioTheme.TOOL_TOP,
            if (preEnabled) StudioTheme.LAVENDER else StudioTheme.MUTED,
            enabled = !checking && !busy,
        ) { onTogglePrereleases(!preEnabled) }
        toolbar.addView(
            preBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 48)),
        )
        bodyContainer.addView(toolbar)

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
                    "No tracked GitHub apps found.",
                    18f,
                    StudioTheme.MUTED,
                ),
            )
            return
        }

        val installedList = statuses.filter { it.isInstalled }
        val availableList = statuses.filter { !it.isInstalled }

        for (status in installedList) {
            bodyContainer.addView(
                buildAppCard(status, busy, canInstall, progress),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = StudioTheme.dp(activity, 14)
                },
            )
        }

        if (availableList.isNotEmpty()) {
            bodyContainer.addView(
                StudioTheme.label(activity, "AVAILABLE TO INSTALL", 14f, StudioTheme.CYAN, bold = true).apply {
                    letterSpacing = 0.14f
                    setPadding(0, StudioTheme.dp(activity, 8), 0, StudioTheme.dp(activity, 10))
                },
            )
            for (status in availableList) {
                bodyContainer.addView(
                    buildAppCard(status, busy, canInstall, progress),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = StudioTheme.dp(activity, 14)
                    },
                )
            }
        }

        bodyContainer.addView(
            StudioTheme.label(
                activity,
                "Packages download directly from each app's official GitHub Releases page. Android will ask you to confirm each install.",
                14f,
                StudioTheme.MUTED,
            ).apply { setPadding(0, StudioTheme.dp(activity, 6), 0, 0) },
        )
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
                progressCard(StudioTheme.YELLOW).apply {
                    addView(
                        StudioTheme.label(
                            activity,
                            "Tap Install or Update on Android's prompt to finish ${progress.displayName} ${progress.version}.",
                            17f,
                            StudioTheme.YELLOW,
                            bold = true,
                        ),
                    )
                }
            }

            is InstallProgress.Succeeded -> {
                progressCard(StudioTheme.GREEN).apply {
                    addView(
                        StudioTheme.label(
                            activity,
                            "✓  Installed ${progress.displayName} ${progress.version}",
                            17f,
                            StudioTheme.GREEN,
                            bold = true,
                        ),
                    )
                }
            }

            is InstallProgress.Failed -> {
                val color = if (progress.cancelled) StudioTheme.MUTED else StudioTheme.RED
                progressCard(color).apply {
                    addView(
                        StudioTheme.label(
                            activity,
                            "${progress.displayName}: ${progress.message}",
                            16f,
                            color,
                            bold = !progress.cancelled,
                        ),
                    )
                }
            }
        }
    }

    private fun buildAppCard(
        status: AppUpdateStatus,
        busy: Boolean,
        canInstall: Boolean,
        progress: InstallProgress,
    ): LinearLayout {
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
        titleLine.addView(
            StudioTheme.label(activity, "  ·  ${status.app.repo}", 14f, StudioTheme.MUTED),
        )
        infoCol.addView(titleLine)

        val installedLabel = AppUpdateEngine.formatVersionLabel(status.installedVersion)
        val (versionText, versionColor) = when {
            !status.isInstalled && status.canFreshInstall -> {
                val latest = status.latestRelease!!
                val preNote = if (latest.prerelease) " (Beta)" else ""
                val dateNote = if (latest.publishedDate.isNotEmpty()) "  ·  ${latest.publishedDate}" else ""
                "Not installed  ·  Latest ${AppUpdateEngine.formatVersionLabel(latest.tagName)}$preNote$dateNote" to StudioTheme.CYAN
            }

            !status.isInstalled && status.error != null -> "Not installed  ·  ${status.error}" to StudioTheme.ORANGE
            !status.isInstalled -> "Not installed  ·  No stable release yet (try Beta Updates)" to StudioTheme.MUTED

            status.hasUpdate -> {
                val latest = status.latestRelease!!
                val countNote = if (status.newerReleases.size > 1) {
                    "  (${status.newerReleases.size} releases)"
                } else {
                    ""
                }
                val dateNote = if (latest.publishedDate.isNotEmpty()) "  ·  ${latest.publishedDate}" else ""
                "$installedLabel  →  ${AppUpdateEngine.formatVersionLabel(latest.tagName)}$countNote$dateNote" to StudioTheme.YELLOW
            }

            status.error != null -> "$installedLabel  ·  ${status.error}" to StudioTheme.ORANGE
            status.latestRelease == null -> "$installedLabel  ·  No stable release yet" to StudioTheme.MUTED
            else -> "$installedLabel  ·  Up to date" to StudioTheme.GREEN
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
        } else {
            val badge = StudioTheme.label(
                activity,
                if (status.isInstalled && status.latestRelease != null && status.error == null) "✓  Current" else "—",
                15f,
                if (status.isInstalled && status.latestRelease != null && status.error == null) StudioTheme.GREEN else StudioTheme.MUTED,
                bold = true,
            ).apply {
                setPadding(StudioTheme.dp(activity, 14), 0, StudioTheme.dp(activity, 6), 0)
            }
            topRow.addView(badge)
        }
        card.addView(topRow)

        // Changelog section: expanded by default when an update is available, toggleable otherwise
        val notesToShow: List<ReleaseInfo> = when {
            status.newerReleases.isNotEmpty() -> status.newerReleases
            status.latestRelease != null -> listOf(status.latestRelease)
            else -> emptyList()
        }
        if (notesToShow.isNotEmpty()) {
            val defaultExpanded = status.hasUpdate
            val isExpanded = expandedNotes[status.app.packageName] ?: defaultExpanded

            val toggleLabel = when {
                isExpanded && status.hasUpdate -> "Hide changelog  ▴"
                isExpanded -> "Hide release notes  ▴"
                status.hasUpdate -> "Show changelog (${notesToShow.size})  ▾"
                else -> "View ${AppUpdateEngine.formatVersionLabel(notesToShow.first().tagName)} release notes  ▾"
            }

            val toggleView = StudioTheme.label(activity, toggleLabel, 14f, StudioTheme.LAVENDER, bold = true).apply {
                setPadding(0, StudioTheme.dp(activity, 12), StudioTheme.dp(activity, 12), StudioTheme.dp(activity, 4))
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
                visibility = if (isExpanded) View.VISIBLE else View.GONE
            }
            notesBox.addView(
                StudioTheme.label(
                    activity,
                    AppUpdateEngine.formatCombinedChangelog(notesToShow),
                    15f,
                    StudioTheme.SUBTITLE,
                ).apply { setLineSpacing(StudioTheme.dp(activity, 4).toFloat(), 1.0f) },
            )

            StudioTheme.bindTouch(activity, toggleView, 10) {
                val nowExpanded = !(expandedNotes[status.app.packageName] ?: defaultExpanded)
                expandedNotes[status.app.packageName] = nowExpanded
                notesBox.visibility = if (nowExpanded) View.VISIBLE else View.GONE
                toggleView.text = when {
                    nowExpanded && status.hasUpdate -> "Hide changelog  ▴"
                    nowExpanded -> "Hide release notes  ▴"
                    status.hasUpdate -> "Show changelog (${notesToShow.size})  ▾"
                    else -> "View ${AppUpdateEngine.formatVersionLabel(notesToShow.first().tagName)} release notes  ▾"
                }
            }

            card.addView(toggleView)
            card.addView(
                notesBox,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = StudioTheme.dp(activity, 6)
                },
            )
        }

        return card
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

    private fun formatMb(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))

    private fun formatTimestamp(ms: Long): String =
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(ms))
}
