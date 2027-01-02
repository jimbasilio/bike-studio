package io.github.jimbasilio.bikestudio

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

object StudioDialogs {

    private data class TileSpring(
        val view: View,
        val dx: Float,
        val dy: Float,
        val shrink: Float,
        val a: Double,
        val b: Double,
        val c: Double,
    )

    private fun areAnimationsEnabled(activity: Activity): Boolean =
        try {
            Settings.Global.getFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        } catch (_: Exception) {
            true
        }

    internal fun createModal(
        activity: Activity,
        title: String,
        subtitle: String? = null,
        widthFraction: Float = 0.78f,
        compact: Boolean = false,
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

        val closeBtn = StudioTheme.label(activity, if (compact) "Close" else "Done", 18f,
            if (compact) StudioTheme.WHITE else StudioTheme.INK, bold = true).apply {
            gravity = Gravity.CENTER
            background = if (compact) StudioTheme.surface(activity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 16)
            else StudioTheme.surface(activity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 16)
            setPadding(StudioTheme.dp(activity, 24), 0, StudioTheme.dp(activity, 24), 0)
        }
        StudioTheme.bindTouch(activity, closeBtn, 16) { dialog.dismiss() }
        header.addView(closeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)))
        root.addView(header)

        val scroll = object : ScrollView(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val headerAndPadding = StudioTheme.dp(activity, if (subtitle == null) 112 else 130)
                val maxBodyHeight = (activity.resources.displayMetrics.heightPixels * 0.8f).toInt() - headerAndPadding
                val height = if (compact) View.MeasureSpec.makeMeasureSpec(maxBodyHeight.coerceAtLeast(0), View.MeasureSpec.AT_MOST)
                else heightMeasureSpec
                super.onMeasure(widthMeasureSpec, height)
            }
        }.apply { isVerticalScrollBarEnabled = true }
        val body = StudioTheme.column(activity).apply {
            setPadding(0, StudioTheme.dp(activity, 20), 0, StudioTheme.dp(activity, 8))
        }
        contentBuilder(dialog, body)
        scroll.addView(body)
        root.addView(
            scroll,
            if (compact) LinearLayout.LayoutParams(-1, -2)
            else LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            setLayout(
                (dm.widthPixels * widthFraction).toInt(),
                if (compact) WindowManager.LayoutParams.WRAP_CONTENT else (dm.heightPixels * 0.80f).toInt(),
            )
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.68f)
        }
        dialog.show()
        return dialog
    }

    class AllAppsHandle(
        private val openCheck: () -> Boolean,
        private val dismissFn: (animated: Boolean) -> Unit,
        private val refreshBackground: () -> Unit,
    ) {
        fun isOpen(): Boolean = openCheck()
        fun dismiss(animated: Boolean) = dismissFn(animated)
        fun refreshWallpaper() = refreshBackground()
    }

    internal fun showAllApps(
        activity: Activity,
        apps: List<InstalledApp>,
        onLaunch: (InstalledApp) -> Unit,
        onLongPress: (InstalledApp) -> Unit = {},
        onGetApps: () -> Unit = {},
        glassProvider: () -> HomeGlass? = { null },
    ): AllAppsHandle {
        val glass = glassProvider()
        val ordered = AppCatalog.allAppsOrdered(apps)
        val animate = areAnimationsEnabled(activity)
        val density = activity.resources.displayMetrics.density
        val host = activity.findViewById<android.view.ViewGroup>(android.R.id.content)

        // Remove any lingering instance if All Apps was tapped rapidly
        host.findViewWithTag<View>("all_apps_overlay")?.let { existing ->
            host.removeView(existing)
        }

        var open = true
        var dismissing = false
        var tileHandled = false
        var springAnimator: ValueAnimator? = null

        // Mount directly in the live Activity window (no separate Dialog window allocation),
        // eliminating SurfaceFlinger startup frame loss so frame 0 of the float-in renders immediately.
        val overlay = FrameLayout(activity).apply {
            tag = "all_apps_overlay"
            isClickable = true
            isFocusable = true
        }
        val scrim = View(activity).apply {
            setBackgroundColor(Color.BLACK)
            alpha = if (animate) 0f else 0.70f
        }
        overlay.addView(scrim, FrameLayout.LayoutParams(-1, -1))

        fun solidModalBackground() = StudioTheme.surface(
            activity,
            StudioTheme.MODAL_BG,
            StudioTheme.BG_BOT,
            StudioTheme.MODAL_STROKE,
            26,
            strokeDp = 2,
        )

        val modal = StudioTheme.column(activity).apply {
            background = glass?.card(this, 26) ?: solidModalBackground()
            setPadding(
                StudioTheme.dp(activity, 34),
                StudioTheme.dp(activity, 28),
                StudioTheme.dp(activity, 34),
                StudioTheme.dp(activity, 28),
            )
            isClickable = true
            if (animate) {
                alpha = 0f
                scaleX = 0.97f
                scaleY = 0.97f
            }
        }

        val removeNow: () -> Unit = {
            springAnimator?.cancel()
            springAnimator = null
            open = false
            (overlay.parent as? android.view.ViewGroup)?.removeView(overlay)
        }

        val dismissOverlay: (Boolean) -> Unit = { animated ->
            if (!dismissing && open) {
                dismissing = true
                springAnimator?.cancel()
                springAnimator = null
                if (animated && animate) {
                    scrim.animate().cancel()
                    modal.animate().cancel()
                    val exitCurve = PathInterpolator(0.4f, 0f, 1f, 1f)
                    scrim.animate()
                        .alpha(0f)
                        .setDuration(140L)
                        .setInterpolator(exitCurve)
                        .start()
                    modal.animate()
                        .alpha(0f)
                        .scaleX(0.96f)
                        .scaleY(0.96f)
                        .setDuration(140L)
                        .setInterpolator(exitCurve)
                        .withEndAction { removeNow() }
                        .start()
                } else {
                    removeNow()
                }
            }
        }

        scrim.setOnClickListener { dismissOverlay(true) }

        val header = StudioTheme.row(activity)
        val titleCol = StudioTheme.column(activity)
        titleCol.addView(StudioTheme.label(activity, "All Apps", 30f, StudioTheme.WHITE, bold = true))
        titleCol.addView(
            StudioTheme.label(activity, "Tap to open  ·  Press and hold for options", 17f, if (glass == null) StudioTheme.MUTED else StudioTheme.WHITE).apply {
                setPadding(0, StudioTheme.dp(activity, 4), 0, 0)
            },
        )
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val getAppsBtn = StudioTheme.label(activity, "Get Apps", 17f, StudioTheme.CYAN, bold = true).apply {
            setLabelIcon(R.drawable.ic_add)
            gravity = Gravity.CENTER
            background = if (glass != null) StudioTheme.glassTool(activity, 16)
            else StudioTheme.surface(activity, StudioTheme.CARD_TOP, StudioTheme.CARD_BOT, StudioTheme.CARD_STROKE, 16)
            setPadding(StudioTheme.dp(activity, 20), 0, StudioTheme.dp(activity, 20), 0)
        }
        StudioTheme.bindTouch(activity, getAppsBtn, 16) {
            if (!tileHandled && !dismissing) {
                tileHandled = true
                dismissOverlay(false)
                onGetApps()
            }
        }
        header.addView(
            getAppsBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)).apply {
                rightMargin = StudioTheme.dp(activity, 12)
            },
        )

        val closeBtn = StudioTheme.label(activity, "Done", 18f, StudioTheme.INK, bold = true).apply {
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 16)
            setPadding(StudioTheme.dp(activity, 24), 0, StudioTheme.dp(activity, 24), 0)
        }
        StudioTheme.bindTouch(activity, closeBtn, 16) { dismissOverlay(true) }
        header.addView(closeBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)))
        modal.addView(header)

        // Keep ScrollView clipping enabled so scrolled rows (19+ apps) never overlap the header;
        // body and individual rows disable clipping so tiles float smoothly across row gutters.
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = true
        }
        val body = StudioTheme.column(activity).apply {
            setPadding(0, StudioTheme.dp(activity, 20), 0, StudioTheme.dp(activity, 8))
            clipChildren = false
            clipToPadding = false
        }

        val cols = 6
        val tileHeightPx = StudioTheme.dp(activity, 116)
        val gapXPx = StudioTheme.dp(activity, 12)
        val gapYPx = StudioTheme.dp(activity, 12)
        val iconSizePx = StudioTheme.dp(activity, 52)
        val rows = ordered.chunked(cols)
        val visibleRows = rows.size.coerceIn(1, 3)
        val centerY = (visibleRows - 1) / 2.0
        val maxDist = hypot(2.5, max(1.0, centerY))
        val springs = mutableListOf<TileSpring>()

        rows.forEachIndexed { rowIdx, chunk ->
            val row = StudioTheme.row(activity).apply {
                clipChildren = false
                clipToPadding = false
            }
            for (colIdx in 0 until cols) {
                val lp = LinearLayout.LayoutParams(0, tileHeightPx, 1f).apply {
                    if (colIdx > 0) leftMargin = gapXPx
                    bottomMargin = gapYPx
                }
                if (colIdx < chunk.size) {
                    val app = chunk[colIdx]
                    val tile = StudioTheme.column(activity).apply {
                        gravity = Gravity.CENTER
                        background = if (glass != null) StudioTheme.surface(
                            activity,
                            StudioTheme.GLASS_TILE_TOP,
                            StudioTheme.GLASS_TILE_BOT,
                            StudioTheme.GLASS_TILE_STROKE,
                            18,
                        ) else StudioTheme.surface(
                            activity,
                            StudioTheme.CARD_TOP,
                            StudioTheme.CARD_BOT,
                            StudioTheme.CARD_STROKE_SOFT,
                            18,
                        )
                        setPadding(
                            StudioTheme.dp(activity, 8),
                            StudioTheme.dp(activity, 12),
                            StudioTheme.dp(activity, 8),
                            StudioTheme.dp(activity, 10),
                        )
                    }

                    tile.addView(
                        appIcon(activity, app, 14).apply { if (glass != null) StudioTheme.frameIcon(this) },
                        LinearLayout.LayoutParams(iconSizePx, iconSizePx).apply {
                            bottomMargin = StudioTheme.dp(activity, 10)
                        },
                    )

                    tile.addView(
                        StudioTheme.label(
                            activity,
                            app.label,
                            15.5f,
                            StudioTheme.WHITE,
                            bold = true,
                            singleLine = true,
                        ).apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                        },
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ),
                    )

                    StudioTheme.bindTouch(activity, tile, 18) {
                        if (tileHandled) return@bindTouch
                        tileHandled = true
                        dismissOverlay(false)
                        onLaunch(app)
                    }
                    StudioTheme.bindLongPress(tile) {
                        if (tileHandled || dismissing) return@bindLongPress
                        onLongPress(app)
                    }

                    // Simultaneous radial float-in with a diagonal top-left -> bottom-right landing wave:
                    // All 18 visible tiles launch together on frame 0 (0 ms stagger) from V3's 24"-scaled
                    // inward/lower offsets, while each tile's natural spring frequency is solved analytically
                    // so Grupetto/OpenRide (top-left) land first (~290 ms) and bottom-right lands last (~578 ms).
                    if (animate && rowIdx < 3) {
                        val x = colIdx - 2.5
                        val y = rowIdx - centerY
                        val r = ((hypot(x, y) - 0.5) / (maxDist - 0.5)).coerceIn(0.0, 1.0)

                        val dx = (-32.0 * x * density).toFloat()
                        val dy = ((42.0 + 68.0 * r - 18.0 * y) * density).toFloat()
                        val shrink = (0.14 + 0.16 * r).toFloat()

                        val landingMs = 290.0 + 36.0 * colIdx + 54.0 * rowIdx
                        val omega = 5228.440188 / landingMs
                        val zeta = 0.87
                        val velocity = 0.09 * omega
                        val a = zeta * omega
                        val b = omega * sqrt(1.0 - zeta * zeta)
                        val c = (a - velocity) / b

                        tile.translationX = dx
                        tile.translationY = dy
                        tile.scaleX = 1f - shrink
                        tile.scaleY = 1f - shrink
                        tile.alpha = 0f
                        tile.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        springs.add(TileSpring(tile, dx, dy, shrink, a, b, c))
                    }
                    row.addView(tile, lp)
                } else {
                    row.addView(View(activity), lp)
                }
            }
            body.addView(row)
        }

        scroll.addView(body)
        modal.addView(
            scroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )

        val dm = activity.resources.displayMetrics
        overlay.addView(
            modal,
            FrameLayout.LayoutParams(
                (dm.widthPixels * 0.84f).toInt(),
                (dm.heightPixels * 0.80f).toInt(),
                Gravity.CENTER,
            ),
        )
        host.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        if (animate && springs.isNotEmpty()) {
            val totalMs = 680f
            val startListener = object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    modal.viewTreeObserver.removeOnPreDrawListener(this)
                    if (dismissing || !open) return true

                    springAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = totalMs.toLong()
                        interpolator = LinearInterpolator()
                        addUpdateListener { anim ->
                            val fraction = anim.animatedFraction
                            val ms = fraction * totalMs
                            val t = ms / 1000.0

                            // Fast modal shell & scrim reveal so tiles are clearly visible throughout their glide
                            val mu = (ms / 110f).coerceIn(0f, 1f)
                            val modalEase = 1f - (1f - mu) * (1f - mu)
                            modal.alpha = modalEase
                            val msU = (ms / 160f).coerceIn(0f, 1f)
                            val modalScale = 0.97f + 0.03f * (1f - (1f - msU) * (1f - msU) * (1f - msU))
                            modal.scaleX = modalScale
                            modal.scaleY = modalScale

                            val su = (ms / 150f).coerceIn(0f, 1f)
                            scrim.alpha = 0.70f * (1f - (1f - su) * (1f - su))

                            val tu = (ms / 110f).coerceIn(0f, 1f)
                            val tileAlpha = 1f - (1f - tu) * (1f - tu)

                            // Smooth final 100 ms taper so every tile finishes with zero end-frame snap
                            val tailU = ((totalMs - ms) / 100f).coerceIn(0f, 1f)
                            val tail = tailU * tailU * (3f - 2f * tailU)

                            for (i in springs.indices) {
                                val m = springs[i]
                                val q = if (fraction >= 1f) {
                                    0f
                                } else {
                                    tail * (exp(-m.a * t) * (cos(m.b * t) + m.c * sin(m.b * t))).toFloat()
                                }
                                val scale = 1f - m.shrink * q
                                m.view.translationX = m.dx * q
                                m.view.translationY = m.dy * q
                                m.view.scaleX = scale
                                m.view.scaleY = scale
                                m.view.alpha = tileAlpha
                            }
                        }
                        addListener(object : AnimatorListenerAdapter() {
                            private fun releaseLayers() {
                                for (i in springs.indices) {
                                    springs[i].view.setLayerType(View.LAYER_TYPE_NONE, null)
                                }
                            }

                            override fun onAnimationEnd(animation: Animator) = releaseLayers()
                            override fun onAnimationCancel(animation: Animator) = releaseLayers()
                        })
                        start()
                    }
                    return true
                }
            }
            modal.viewTreeObserver.addOnPreDrawListener(startListener)
        }

        return AllAppsHandle(
            openCheck = { open && !dismissing },
            dismissFn = dismissOverlay,
            // Keep the same overlay, scroll position and running tile animations on cold start.
            refreshBackground = {
                if (open && !dismissing) {
                    modal.background = glassProvider()?.card(modal, 26) ?: solidModalBackground()
                }
            },
        )
    }

    fun showBikeHealth(
        activity: Activity,
        report: BikeHealthReport,
        preferredOpenRide: OpenRideVariant,
        focusReturnToStock: Boolean = false,
        telemetryEnabled: Boolean = false,
        onToggleTelemetry: (Boolean) -> Unit = {},
        onShowTelemetryInfo: () -> Unit = {},
        onOpenHomeSettings: () -> Unit,
        onOpenPelotonAppInfo: (String) -> Unit,
        onOpenGrupetto: () -> Unit,
        onOpenSystemSettings: () -> Unit,
        onOpenStorageSettings: () -> Unit,
        onOpenAfferFreeInfo: () -> Unit = {},
        onOpenUpdates: () -> Unit = {},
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
                ).apply { setLabelIcon(R.drawable.ic_status_dot) },
            )
            banner.addView(
                StudioTheme.label(activity, report.guardState.detail, 16f, StudioTheme.SUBTITLE).apply {
                    setPadding(0, StudioTheme.dp(activity, 6), 0, 0)
                },
            )
            if (report.guardState == GuardState.NEEDS_SETUP) {
                val setHome = primaryActionButton(activity, "Set Bike Studio as Default Home", StudioTheme.YELLOW, StudioTheme.INK, showArrow = true) {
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
                    computerInstructionsDisclosure(
                        activity = activity,
                        summary = "Your rides still work normally. To keep Peloton's sign-in screen hidden after sleep, plug in your computer and ask your AI assistant to run Bike Studio's protect step.",
                        command = "From the bike-studio folder:\n./scripts/bikestudio-ctl protect\n\nWindows: see docs/SETUP.md (Run a helper command)",
                    ),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = StudioTheme.dp(activity, 10)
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
                val resolvedHomeLabel = report.currentHomePackage?.let { pkg ->
                    try {
                        val pm = activity.packageManager
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    } catch (_: Exception) {
                        null
                    }
                }
                body.addView(sectionHeading(activity, "STATUS"))
                body.addView(
                    statusRow(
                        activity,
                        "Home screen",
                        BikeHealth.friendlyHomeLabel(report.isDefaultHome, report.currentHomePackage, resolvedHomeLabel),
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
                            "Built into OpenRide / Grupetto"
                        },
                        if (report.afferFreeInstalled) StudioTheme.GREEN else StudioTheme.MUTED,
                    ),
                )
                val activeOpenRide = report.resolvedOpenRide(preferredOpenRide)
                body.addView(
                    statusRow(
                        activity,
                        "Active class app",
                        when (activeOpenRide?.second) {
                            OpenRideVariant.BETA -> "OpenRide Beta (switchable in Updates)"
                            OpenRideVariant.STANDARD ->
                                if (report.openRideBetaInstalled) {
                                    "OpenRide Standard (Beta also installed — switch in Updates)"
                                } else {
                                    "OpenRide"
                                }
                            null -> "Not installed (install in Updates)"
                        },
                        if (activeOpenRide != null) StudioTheme.LAVENDER else StudioTheme.MUTED,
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

                // Setup Check: read-only compatibility & sensor checks with plain-English copy
                body.addView(sectionHeading(activity, "SETUP CHECK"))
                val findings = BikeHealth.checkSetup(report)
                for (finding in findings) {
                    val fCard = StudioTheme.row(activity).apply {
                        background = StudioTheme.surface(
                            activity,
                            StudioTheme.CARD_TOP,
                            StudioTheme.CARD_BOT,
                            if (finding.severity == DiagnosticSeverity.OK) StudioTheme.CARD_STROKE else finding.severity.accent,
                            18,
                            strokeDp = if (finding.severity == DiagnosticSeverity.OK) 1 else 2,
                        )
                        setPadding(
                            StudioTheme.dp(activity, 20),
                            StudioTheme.dp(activity, 14),
                            StudioTheme.dp(activity, 20),
                            StudioTheme.dp(activity, 14),
                        )
                    }
                    val fText = StudioTheme.column(activity)
                    fText.addView(
                        StudioTheme.label(activity, finding.title, 17f, finding.severity.accent, bold = true).apply {
                            setLabelIcon(R.drawable.ic_status_dot)
                        },
                    )
                    fText.addView(
                        StudioTheme.label(activity, finding.detail, 14f, StudioTheme.SUBTITLE).apply {
                            setPadding(0, StudioTheme.dp(activity, 4), 0, 0)
                        },
                    )
                    fCard.addView(fText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    if (finding.actionLabel != null && finding.action != null) {
                        val actionBtn = primaryActionButton(
                            activity,
                            finding.actionLabel,
                            if (finding.severity == DiagnosticSeverity.ACTION) StudioTheme.YELLOW else StudioTheme.TOOL_TOP,
                            if (finding.severity == DiagnosticSeverity.ACTION) StudioTheme.INK else StudioTheme.WHITE,
                            showArrow = finding.action == DiagnosticAction.OPEN_HOME_SETTINGS,
                        ) {
                            dialog.dismiss()
                            when (finding.action) {
                                DiagnosticAction.OPEN_HOME_SETTINGS -> onOpenHomeSettings()
                                DiagnosticAction.OPEN_AFFERFREE_INFO -> onOpenAfferFreeInfo()
                                DiagnosticAction.OPEN_STORAGE_SETTINGS -> onOpenStorageSettings()
                                DiagnosticAction.OPEN_UPDATES -> onOpenUpdates()
                            }
                        }
                        fCard.addView(
                            actionBtn,
                            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 46)).apply {
                                leftMargin = StudioTheme.dp(activity, 14)
                            },
                        )
                    }
                    body.addView(
                        fCard,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = StudioTheme.dp(activity, 10)
                        },
                    )
                }

                // Goal-based Ride Setup cards
                body.addView(
                    sectionHeading(activity, "RIDE SETUP").apply {
                        setPadding(0, StudioTheme.dp(activity, 10), 0, StudioTheme.dp(activity, 10))
                    },
                )
                val goalsRow = StudioTheme.row(activity).apply {
                    gravity = Gravity.FILL_VERTICAL
                }
                val goals = RiderGoal.values()
                goals.forEachIndexed { idx, goal ->
                    val readiness = BikeHealth.evaluateGoal(goal, report)
                    val gCard = StudioTheme.column(activity).apply {
                        background = StudioTheme.surface(
                            activity,
                            StudioTheme.TOOL_TOP,
                            StudioTheme.TOOL_BOT,
                            if (readiness.ready) StudioTheme.GREEN else StudioTheme.TOOL_STROKE,
                            16,
                        )
                        setPadding(
                            StudioTheme.dp(activity, 16),
                            StudioTheme.dp(activity, 14),
                            StudioTheme.dp(activity, 16),
                            StudioTheme.dp(activity, 14),
                        )
                    }
                    gCard.addView(StudioTheme.label(activity, goal.title, 16f, StudioTheme.WHITE, bold = true))
                    gCard.addView(
                        StudioTheme.label(activity, goal.tagline, 13f, StudioTheme.MUTED).apply {
                            setPadding(0, StudioTheme.dp(activity, 3), 0, StudioTheme.dp(activity, 8))
                        },
                    )
                    val (badgeColor, badgeIcon) = when {
                        readiness.ready -> StudioTheme.GREEN to R.drawable.ic_check
                        readiness.unsupported -> StudioTheme.MUTED to R.drawable.ic_status_dot
                        else -> StudioTheme.CYAN to R.drawable.ic_arrow_right
                    }
                    gCard.addView(
                        StudioTheme.label(activity, readiness.statusLabel, 13f, badgeColor, bold = true).apply {
                            setLabelIcon(badgeIcon)
                        },
                    )
                    if (!readiness.ready && !readiness.unsupported) {
                        StudioTheme.bindTouch(activity, gCard, 16) {
                            dialog.dismiss()
                            onOpenUpdates()
                        }
                    }
                    goalsRow.addView(
                        gCard,
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (idx > 0) leftMargin = StudioTheme.dp(activity, 10)
                        },
                    )
                }
                body.addView(
                    goalsRow,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = StudioTheme.dp(activity, 16)
                    },
                )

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
                    StudioTheme.label(activity, "${st.formattedFree()}  ·  ${st.usedPercent}% used", 21f, StudioTheme.WHITE, bold = true),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                storageTop.addView(
                    StudioTheme.label(activity, "${st.level.label}  ·  ${st.formattedTotal()}", 15f, st.level.accent, bold = true).apply {
                        setLabelIcon(R.drawable.ic_status_dot)
                    },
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
                        "Manage Storage",
                        if (st.level == StorageLevel.CRITICAL) StudioTheme.YELLOW else StudioTheme.TOOL_TOP,
                        if (st.level == StorageLevel.CRITICAL) StudioTheme.INK else StudioTheme.WHITE,
                        showArrow = true,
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

                // Privacy & optional anonymous usage metrics
                body.addView(sectionHeading(activity, TelemetryCopy.SETTINGS_SECTION))
                var currentTelemetry = telemetryEnabled
                val statusLabel = StudioTheme.label(
                    activity,
                    TelemetryCopy.settingsStatus(currentTelemetry),
                    15f,
                    if (currentTelemetry) StudioTheme.LAVENDER else StudioTheme.MUTED,
                ).apply { setPadding(0, StudioTheme.dp(activity, 3), 0, 0) }
                val privacyCard = StudioTheme.row(activity).apply {
                    background = StudioTheme.surface(
                        activity,
                        StudioTheme.CARD_TOP,
                        StudioTheme.CARD_BOT,
                        if (currentTelemetry) StudioTheme.LAVENDER else StudioTheme.CARD_STROKE,
                        20,
                        strokeDp = if (currentTelemetry) 2 else 1,
                    )
                    setPadding(
                        StudioTheme.dp(activity, 24),
                        StudioTheme.dp(activity, 16),
                        StudioTheme.dp(activity, 24),
                        StudioTheme.dp(activity, 16),
                    )
                }
                val privacyText = StudioTheme.column(activity)
                privacyText.addView(StudioTheme.label(activity, TelemetryCopy.SETTINGS_TITLE, 19f, StudioTheme.WHITE, bold = true))
                privacyText.addView(statusLabel)
                privacyCard.addView(privacyText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

                val infoBtn = primaryActionButton(
                    activity,
                    TelemetryCopy.WHATS_COLLECTED,
                    StudioTheme.TOOL_TOP,
                    StudioTheme.WHITE,
                ) {
                    onShowTelemetryInfo()
                }
                privacyCard.addView(
                    infoBtn,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 46)).apply {
                        leftMargin = StudioTheme.dp(activity, 14)
                        rightMargin = StudioTheme.dp(activity, 16)
                    },
                )

                val telemetrySwitch = Switch(activity).apply {
                    isChecked = currentTelemetry
                    contentDescription = TelemetryCopy.SETTINGS_TITLE
                    thumbTintList = ColorStateList.valueOf(if (currentTelemetry) StudioTheme.YELLOW else StudioTheme.MUTED)
                    trackTintList = ColorStateList.valueOf(if (currentTelemetry) 0x94f5c144.toInt() else 0x55ffffff)
                    setOnCheckedChangeListener { _, checked ->
                        currentTelemetry = checked
                        statusLabel.text = TelemetryCopy.settingsStatus(checked)
                        statusLabel.setTextColor(if (checked) StudioTheme.LAVENDER else StudioTheme.MUTED)
                        thumbTintList = ColorStateList.valueOf(if (checked) StudioTheme.YELLOW else StudioTheme.MUTED)
                        trackTintList = ColorStateList.valueOf(if (checked) 0x94f5c144.toInt() else 0x55ffffff)
                        privacyCard.background = StudioTheme.surface(
                            activity,
                            StudioTheme.CARD_TOP,
                            StudioTheme.CARD_BOT,
                            if (checked) StudioTheme.LAVENDER else StudioTheme.CARD_STROKE,
                            20,
                            strokeDp = if (checked) 2 else 1,
                        )
                        onToggleTelemetry(checked)
                    }
                }
                privacyCard.addView(
                    telemetrySwitch,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
                StudioTheme.bindTouch(activity, privacyCard, 20) {
                    telemetrySwitch.isChecked = !telemetrySwitch.isChecked
                }
                body.addView(
                    privacyCard,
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
                    if (report.pelotonActivityDisabled) "Enable Peloton App" else "Peloton App Info (Already Enabled)",
                    if (report.pelotonActivityDisabled) StudioTheme.GREEN else StudioTheme.TOOL_TOP,
                    if (report.pelotonActivityDisabled) StudioTheme.INK else StudioTheme.MUTED,
                    showArrow = report.pelotonActivityDisabled,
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
                    primaryActionButton(activity, "Enable Peloton System Screen", StudioTheme.TOOL_TOP, StudioTheme.LAVENDER, showArrow = true) {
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
                    "2. To restore Peloton as your Home screen, choose Peloton, then tap Always.",
                    17f,
                    StudioTheme.WHITE,
                    bold = true,
                ),
            )
            rollbackCard.addView(
                primaryActionButton(activity, "Open Home Screen Picker", StudioTheme.YELLOW, StudioTheme.INK, showArrow = true) {
                    dialog.dismiss()
                    onOpenHomeSettings()
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 52)).apply {
                    topMargin = StudioTheme.dp(activity, 10)
                    bottomMargin = StudioTheme.dp(activity, 12)
                },
            )

            rollbackCard.addView(
                computerInstructionsDisclosure(
                    activity = activity,
                    summary = "Need to restore from a computer instead?",
                    command = "From the bike-studio folder:\n./scripts/bikestudio-ctl restore\n\nWindows: see docs/SETUP.md (Run a helper command)",
                ),
            )
            body.addView(rollbackCard)
        }
    }

    /**
     * Compact, bike-safe long-press menu for any app surface (main card, Home tile, or All Apps).
     * Requires lift-then-tap; never uninstalls apps or jumps directly into system settings.
     */
    fun showAppQuickActions(
        activity: Activity,
        app: InstalledApp,
        surface: QuickActionSurface,
        actions: List<QuickAction>,
        onAction: (QuickAction) -> Unit,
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
        val subtitle = when (surface) {
            QuickActionSurface.HERO -> "Main card options"
            QuickActionSurface.TILE -> "Home tile options"
            QuickActionSurface.ALL_APPS -> "App options"
        }
        val titleCol = StudioTheme.column(activity)
        titleCol.addView(StudioTheme.label(activity, app.label, 26f, StudioTheme.WHITE, bold = true, singleLine = true))
        titleCol.addView(StudioTheme.label(activity, subtitle, 15f, StudioTheme.MUTED))
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(header)

        val isGrupetto = AppCatalog.isGrupettoPackage(app.packageName)

        for (action in actions) {
            when (action) {
                QuickAction.CHANGE_MAIN_CARD -> {
                    val btn = bigDialogRowButton(
                        activity,
                        "Change main card…",
                        StudioTheme.CARD_TOP,
                        StudioTheme.WHITE,
                        StudioTheme.PURPLE,
                    ) {
                        dialog.dismiss()
                        onAction(action)
                    }
                    root.addView(
                        btn,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 64)).apply {
                            bottomMargin = StudioTheme.dp(activity, 12)
                        },
                    )
                }

                QuickAction.REPLACE -> {
                    val btn = bigDialogRowButton(
                        activity,
                        "Replace with another app…",
                        StudioTheme.CARD_TOP,
                        StudioTheme.WHITE,
                        StudioTheme.PURPLE,
                    ) {
                        dialog.dismiss()
                        if (isGrupetto) {
                            showConfirmGrupettoChange(activity, actionLabel = "Replace Grupetto") {
                                onAction(action)
                            }
                        } else {
                            onAction(action)
                        }
                    }
                    root.addView(
                        btn,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 64)).apply {
                            bottomMargin = StudioTheme.dp(activity, 12)
                        },
                    )
                }

                QuickAction.ADD_TO_HOME -> {
                    val btn = bigDialogRowButton(
                        activity,
                        "Add to Home",
                        StudioTheme.CARD_TOP,
                        StudioTheme.WHITE,
                        StudioTheme.PURPLE,
                    ) {
                        dialog.dismiss()
                        onAction(action)
                    }
                    root.addView(
                        btn,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 64)).apply {
                            bottomMargin = StudioTheme.dp(activity, 12)
                        },
                    )
                }

                QuickAction.REMOVE -> {
                    val btn = bigDialogRowButton(
                        activity,
                        "Remove from Home",
                        StudioTheme.TOOL_TOP,
                        StudioTheme.RED,
                        StudioTheme.TOOL_STROKE,
                    ) {
                        dialog.dismiss()
                        if (isGrupetto) {
                            showConfirmGrupettoChange(activity, actionLabel = "Remove Grupetto") {
                                onAction(action)
                            }
                        } else {
                            onAction(action)
                        }
                    }
                    root.addView(
                        btn,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 64)).apply {
                            bottomMargin = StudioTheme.dp(activity, 12)
                        },
                    )
                }

                QuickAction.CUSTOMIZE -> {
                    val btn = bigDialogRowButton(
                        activity,
                        "Customize Home…",
                        StudioTheme.CARD_TOP,
                        StudioTheme.SUBTITLE,
                        StudioTheme.CARD_STROKE,
                    ) {
                        dialog.dismiss()
                        onAction(action)
                    }
                    root.addView(
                        btn,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 60)).apply {
                            bottomMargin = StudioTheme.dp(activity, 12)
                        },
                    )
                }

                QuickAction.APP_SETTINGS -> {
                    val divider = View(activity).apply {
                        setBackgroundColor(StudioTheme.TOOL_STROKE)
                    }
                    root.addView(
                        divider,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 1)).apply {
                            topMargin = StudioTheme.dp(activity, 2)
                            bottomMargin = StudioTheme.dp(activity, 12)
                        },
                    )
                    val settingsRow = StudioTheme.column(activity).apply {
                        gravity = Gravity.CENTER
                        minimumHeight = StudioTheme.dp(activity, 52)
                        background = StudioTheme.surface(
                            activity,
                            StudioTheme.TOOL_TOP,
                            StudioTheme.BG_BOT,
                            StudioTheme.TOOL_STROKE,
                            16,
                        )
                        setPadding(
                            StudioTheme.dp(activity, 20),
                            StudioTheme.dp(activity, 10),
                            StudioTheme.dp(activity, 20),
                            StudioTheme.dp(activity, 10),
                        )
                        addView(
                            StudioTheme.label(activity, "Android app settings…", 16f, StudioTheme.MUTED, bold = true).apply {
                                gravity = Gravity.CENTER
                            },
                        )
                        addView(
                            StudioTheme.label(activity, "Advanced: Force stop, permissions, storage", 12.5f, StudioTheme.MUTED).apply {
                                gravity = Gravity.CENTER
                                alpha = 0.85f
                                setPadding(0, StudioTheme.dp(activity, 2), 0, 0)
                            },
                        )
                        StudioTheme.bindTouch(activity, this, 16) {
                            dialog.dismiss()
                            onAction(action)
                        }
                    }
                    root.addView(
                        settingsRow,
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = StudioTheme.dp(activity, 12)
                        },
                    )
                }
            }
        }

        val cancelBtn = bigDialogRowButton(
            activity,
            "Cancel",
            StudioTheme.BG_BOT,
            StudioTheme.MUTED,
            StudioTheme.TOOL_STROKE,
        ) { dialog.dismiss() }
        root.addView(
            cancelBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 56)),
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

    fun showSlotAppPicker(
        activity: Activity,
        title: String,
        subtitle: String,
        candidates: List<InstalledApp>,
        currentPackage: String? = null,
        onHomePackages: Set<String> = emptySet(),
        showRemove: Boolean = false,
        onPick: (InstalledApp) -> Unit,
        onRemove: (() -> Unit)? = null,
    ) {
        createModal(
            activity,
            title,
            subtitle,
            0.78f,
        ) { dialog, body ->
            if (candidates.isEmpty()) {
                body.addView(
                    StudioTheme.label(activity, "No other apps installed to pick from.", 17f, StudioTheme.MUTED).apply {
                        setPadding(0, StudioTheme.dp(activity, 12), 0, StudioTheme.dp(activity, 12))
                    },
                )
            } else {
                val cols = 3
                candidates.chunked(cols).forEach { chunk ->
                    val row = StudioTheme.row(activity)
                    for (i in 0 until cols) {
                        val lp = LinearLayout.LayoutParams(0, StudioTheme.dp(activity, 88), 1f).apply {
                            if (i > 0) leftMargin = StudioTheme.dp(activity, 14)
                            bottomMargin = StudioTheme.dp(activity, 12)
                        }
                        if (i < chunk.size) {
                            val app = chunk[i]
                            val isCurrent = app.launchKey == currentPackage
                            val isOnHome = !isCurrent && app.launchKey in onHomePackages
                            val strokeColor = if (isCurrent) StudioTheme.YELLOW else StudioTheme.CARD_STROKE
                            val tile = StudioTheme.row(activity).apply {
                                background = StudioTheme.surface(
                                    activity,
                                    if (isCurrent) StudioTheme.HERO_TOP else StudioTheme.CARD_TOP,
                                    StudioTheme.CARD_BOT,
                                    strokeColor,
                                    20,
                                    strokeDp = if (isCurrent) 2 else 1,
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
                            val textCol = StudioTheme.column(activity)
                            textCol.addView(
                                StudioTheme.label(
                                    activity,
                                    app.label,
                                    18f,
                                    if (isCurrent) StudioTheme.YELLOW else app.accentColor,
                                    bold = true,
                                    singleLine = true,
                                ),
                            )
                            val badgeText = when {
                                isCurrent -> "Current"
                                isOnHome -> "On Home · swaps"
                                else -> null
                            }
                            if (badgeText != null) {
                                textCol.addView(
                                    StudioTheme.label(
                                        activity,
                                        badgeText,
                                        12.5f,
                                        if (isCurrent) StudioTheme.YELLOW else StudioTheme.LAVENDER,
                                        singleLine = true,
                                    ).apply { setPadding(0, StudioTheme.dp(activity, 2), 0, 0) },
                                )
                            }
                            tile.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                            StudioTheme.bindTouch(activity, tile, 20) {
                                dialog.dismiss()
                                if (!isCurrent) onPick(app)
                            }
                            row.addView(tile, lp)
                        } else {
                            row.addView(View(activity), lp)
                        }
                    }
                    body.addView(row)
                }
            }

            if (showRemove && onRemove != null) {
                val divider = View(activity).apply {
                    setBackgroundColor(StudioTheme.TOOL_STROKE)
                }
                body.addView(
                    divider,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 1)).apply {
                        topMargin = StudioTheme.dp(activity, 8)
                        bottomMargin = StudioTheme.dp(activity, 14)
                    },
                )
                val isGrupetto = currentPackage != null && AppCatalog.isGrupettoPackage(currentPackage)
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
                body.addView(
                    removeBtn,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, StudioTheme.dp(activity, 60)),
                )
            }
        }
    }

    fun showHeroPicker(
        activity: Activity,
        candidates: List<InstalledApp>,
        selectedHeroPackage: String?,
        onPick: (String?) -> Unit,
    ) {
        createModal(
            activity,
            "Change main card",
            "Choose your main card app, or pick Automatic.",
            0.58f,
        ) { dialog, body ->
            fun addRow(
                label: String,
                meta: String,
                icon: android.graphics.drawable.Drawable?,
                selected: Boolean,
                onClick: () -> Unit,
            ) {
                val row = StudioTheme.row(activity).apply {
                    background = StudioTheme.surface(
                        activity,
                        if (selected) StudioTheme.HERO_TOP else StudioTheme.CARD_TOP,
                        StudioTheme.CARD_BOT,
                        if (selected) StudioTheme.YELLOW else StudioTheme.CARD_STROKE,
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
                if (icon != null) {
                    row.addView(
                        ImageView(activity).apply { setImageDrawable(icon) },
                        LinearLayout.LayoutParams(StudioTheme.dp(activity, 34), StudioTheme.dp(activity, 34)).apply {
                            rightMargin = StudioTheme.dp(activity, 14)
                        },
                    )
                }
                row.addView(
                    StudioTheme.label(
                        activity,
                        label,
                        18f,
                        if (selected) StudioTheme.YELLOW else StudioTheme.WHITE,
                        bold = true,
                        singleLine = true,
                    ),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                row.addView(
                    StudioTheme.label(
                        activity,
                        if (selected) "Selected" else meta,
                        14f,
                        if (selected) StudioTheme.YELLOW else StudioTheme.MUTED,
                        bold = selected,
                        singleLine = true,
                    ).apply { if (selected) setLabelIcon(R.drawable.ic_check) },
                )
                StudioTheme.bindTouch(activity, row, 16) {
                    dialog.dismiss()
                    onClick()
                }
                body.addView(
                    row,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = StudioTheme.dp(activity, 10)
                    },
                )
            }

            addRow(
                label = "Automatic",
                meta = "Default",
                icon = activity.getDrawable(R.drawable.ic_sparkles),
                selected = selectedHeroPackage == null,
            ) { onPick(null) }

            for (app in candidates) {
                val isSelected = selectedHeroPackage != null && (
                    selectedHeroPackage == app.launchKey ||
                        (AppCatalog.isOpenRidePackage(selectedHeroPackage) && AppCatalog.isOpenRidePackage(app.packageName))
                    )
                val displayLabel = if (AppCatalog.isOpenRidePackage(app.packageName)) "OpenRide" else app.label
                val meta = app.subtitle ?: app.category.title
                addRow(
                    label = displayLabel,
                    meta = meta,
                    icon = app.icon,
                    selected = isSelected,
                ) { onPick(app.launchKey) }
            }
        }
    }

    private fun appIcon(activity: Activity, app: InstalledApp, radiusDp: Int): ImageView =
        if (app.icon != null) {
            ImageView(activity).apply {
                setImageDrawable(app.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        } else {
            StudioTheme.icon(activity, R.drawable.ic_app, StudioTheme.WHITE).apply {
                background = StudioTheme.surface(activity, StudioTheme.HERO_TOP, StudioTheme.HERO_BOT, app.accentColor, radiusDp)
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
        showArrow: Boolean = false,
        onClick: () -> Unit,
    ): TextView =
        StudioTheme.label(activity, text, 17f, textColor, bold = true).apply {
            if (showArrow) setLabelIcon(R.drawable.ic_arrow_right, atEnd = true)
            gravity = Gravity.CENTER
            background = StudioTheme.surface(activity, bgColor, bgColor, StudioTheme.CARD_STROKE, 16)
            setPadding(StudioTheme.dp(activity, 22), 0, StudioTheme.dp(activity, 22), 0)
            StudioTheme.bindTouch(activity, this, 16, onClick)
        }

    /**
     * Plain-English note with an optional collapsed disclosure for computer/terminal steps so
     * everyday riders aren't confronted with raw shell commands unless they explicitly ask.
     */
    private fun computerInstructionsDisclosure(
        activity: Activity,
        summary: String,
        command: String,
    ): LinearLayout {
        val box = StudioTheme.column(activity)
        box.addView(StudioTheme.label(activity, summary, 15f, StudioTheme.SUBTITLE))

        var expanded = false
        val toggle = StudioTheme.label(activity, "Show computer instructions", 14f, StudioTheme.LAVENDER, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = StudioTheme.dp(activity, 48)
            setLabelIcon(R.drawable.ic_expand_more, atEnd = true)
            setPadding(0, StudioTheme.dp(activity, 8), StudioTheme.dp(activity, 12), StudioTheme.dp(activity, 8))
        }
        val cmdView = StudioTheme.label(activity, command, 13f, StudioTheme.MUTED).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            background = StudioTheme.surface(activity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 12)
            setPadding(
                StudioTheme.dp(activity, 14),
                StudioTheme.dp(activity, 10),
                StudioTheme.dp(activity, 14),
                StudioTheme.dp(activity, 10),
            )
            visibility = View.GONE
        }
        StudioTheme.bindTouch(activity, toggle, 10) {
            expanded = !expanded
            toggle.text = if (expanded) "Hide computer instructions" else "Show computer instructions"
            toggle.setLabelIcon(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more, atEnd = true)
            cmdView.visibility = if (expanded) View.VISIBLE else View.GONE
        }
        box.addView(
            toggle,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        box.addView(
            cmdView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = StudioTheme.dp(activity, 6)
            },
        )
        return box
    }

    /**
     * Compact, plain-English Get Apps sheet used when either 2+ app stores are installed
     * (lets the rider pick by which apps live where) or 0 stores are installed (calm guidance).
     */
    /** Plain steps for a rider's first trip into Aurora Store, whose own setup is easy to get lost in. */
    /** @param appName the music app Aurora will open to, or null when the rider will search for one. */
    fun showAuroraGuide(activity: Activity, forMusic: Boolean, appName: String? = null, onOpen: () -> Unit): Dialog =
        createModal(
            activity,
            when {
                appName != null -> "Get $appName"
                forMusic -> "Get a music app"
                else -> "Get apps from Aurora Store"
            },
            "Aurora Store is where you get everyday apps on this bike.",
            0.56f,
            compact = true,
        ) { dialog, body ->
            val steps = listOf(
                "First time only: tap Next, then Grant beside Installer permission. Turn on the switch, then tap the back arrow at the bottom. Android's warning is normal.",
                "Tap Grant beside External storage access, then Allow. Tap Finish.",
                "Choose Anonymous to log in. If you see an error, tap Anonymous again.",
                when {
                    appName != null -> "On the $appName page, tap Install, wait, then tap Install again when Android asks. If Aurora shows its front page instead, press Home and choose $appName again."
                    forMusic -> "Search for your music app. Tap Install, wait, then tap Install again when Android asks."
                    else -> "Search for the app you want. Tap Install, wait, then tap Install again when Android asks."
                },
                when {
                    appName != null -> "Press Home. Bike Studio will help you finish. Aurora may still say Install; that's fine."
                    forMusic -> "Press Home, tap Music, and pick your app to sign in. Aurora may still say Install; that's fine."
                    else -> "Press Home and find your app in All Apps. Aurora may still say Install; that's fine."
                },
            )
            steps.forEachIndexed { index, step ->
                val row = StudioTheme.row(activity).apply { gravity = Gravity.TOP }
                row.addView(
                    StudioTheme.label(activity, "${index + 1}", 18f, StudioTheme.YELLOW, bold = true),
                    LinearLayout.LayoutParams(StudioTheme.dp(activity, 30), LinearLayout.LayoutParams.WRAP_CONTENT),
                )
                row.addView(
                    StudioTheme.label(activity, step, 17f, StudioTheme.WHITE),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = StudioTheme.dp(activity, 12) })
            }
            val open = StudioTheme.label(activity, "Open Aurora Store", 18f, StudioTheme.INK, bold = true).apply {
                gravity = Gravity.CENTER
                background = StudioTheme.surface(activity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 14)
            }
            StudioTheme.bindTouch(activity, open, 14) {
                dialog.dismiss()
                onOpen()
            }
            body.addView(open, LinearLayout.LayoutParams(-1, StudioTheme.dp(activity, 64)).apply {
                topMargin = StudioTheme.dp(activity, 6)
            })
        }

    fun showGetAppsSheet(
        activity: Activity,
        stores: List<InstalledApp>,
        onLaunchStore: (InstalledApp) -> Unit,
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

        val hasStores = stores.isNotEmpty()
        val header = StudioTheme.row(activity)
        val titleCol = StudioTheme.column(activity)
        titleCol.addView(
            StudioTheme.label(
                activity,
                if (hasStores) "Get & Update Apps" else "Get Streaming & Music Apps",
                28f,
                StudioTheme.WHITE,
                bold = true,
            ),
        )
        titleCol.addView(
            StudioTheme.label(
                activity,
                if (hasStores) {
                    "Choose where to browse or update streaming and music apps."
                } else {
                    "No app store is installed on this bike yet."
                },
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

        val body = StudioTheme.column(activity).apply {
            setPadding(0, StudioTheme.dp(activity, 22), 0, 0)
        }

        if (hasStores) {
            stores.forEachIndexed { idx, store ->
                val row = StudioTheme.row(activity).apply {
                    background = StudioTheme.surface(
                        activity,
                        StudioTheme.CARD_TOP,
                        StudioTheme.CARD_BOT,
                        StudioTheme.CARD_STROKE,
                        18,
                    )
                    setPadding(
                        StudioTheme.dp(activity, 20),
                        StudioTheme.dp(activity, 16),
                        StudioTheme.dp(activity, 22),
                        StudioTheme.dp(activity, 16),
                    )
                }
                val iconPx = StudioTheme.dp(activity, 48)
                row.addView(
                    appIcon(activity, store, 12),
                    LinearLayout.LayoutParams(iconPx, iconPx).apply {
                        rightMargin = StudioTheme.dp(activity, 18)
                    },
                )
                val infoCol = StudioTheme.column(activity)
                infoCol.addView(StudioTheme.label(activity, store.label, 20f, StudioTheme.WHITE, bold = true))
                infoCol.addView(
                    StudioTheme.label(activity, AppCatalog.appStoreDescription(store.packageName), 15f, StudioTheme.SUBTITLE).apply {
                        setPadding(0, StudioTheme.dp(activity, 3), 0, 0)
                    },
                )
                row.addView(infoCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(
                    StudioTheme.label(activity, "Open", 16f, StudioTheme.CYAN, bold = true).apply {
                        setLabelIcon(R.drawable.ic_arrow_right, atEnd = true)
                        setPadding(StudioTheme.dp(activity, 16), 0, 0, 0)
                    },
                )
                StudioTheme.bindTouch(activity, row, 18) {
                    dialog.dismiss()
                    onLaunchStore(store)
                }
                body.addView(
                    row,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        if (idx > 0) topMargin = StudioTheme.dp(activity, 12)
                    },
                )
            }
            body.addView(
                StudioTheme.label(
                    activity,
                    "Tip: Press the Peloton Home button anytime to return to Bike Studio.",
                    14f,
                    StudioTheme.MUTED,
                ).apply { setPadding(0, StudioTheme.dp(activity, 16), 0, 0) },
            )
        } else {
            val card = StudioTheme.column(activity).apply {
                background = StudioTheme.surface(
                    activity,
                    StudioTheme.CARD_TOP,
                    StudioTheme.CARD_BOT,
                    StudioTheme.CARD_STROKE,
                    18,
                )
                setPadding(
                    StudioTheme.dp(activity, 22),
                    StudioTheme.dp(activity, 20),
                    StudioTheme.dp(activity, 22),
                    StudioTheme.dp(activity, 20),
                )
            }
            card.addView(
                StudioTheme.label(
                    activity,
                    "Ride apps update right inside Bike Studio.",
                    17f,
                    StudioTheme.WHITE,
                    bold = true,
                ),
            )
            card.addView(
                StudioTheme.label(
                    activity,
                    "For Netflix, Spotify, or Prime Video, add Aurora Store from your computer. Once it's installed, tapping Get Apps will open it right here. For YouTube, add SmartTube from your computer. For YouTube Music, tap Music on Home.",
                    15f,
                    StudioTheme.SUBTITLE,
                ).apply { setPadding(0, StudioTheme.dp(activity, 8), 0, 0) },
            )
            body.addView(card)
            body.addView(
                StudioTheme.label(
                    activity,
                    "Any app you install on this bike appears automatically in All Apps.",
                    14f,
                    StudioTheme.MUTED,
                ).apply { setPadding(0, StudioTheme.dp(activity, 14), 0, 0) },
            )
        }

        root.addView(body)

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            setLayout(
                (dm.widthPixels * 0.64f).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT,
            )
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.68f)
        }
        dialog.show()
        return dialog
    }

    /**
     * One-time opt-in usage-metrics prompt. Pressing Back counts as "No thanks" so Bike Studio
     * never nags, while stray taps outside the modal don't accidentally dismiss it on a bike.
     * Opening "What's collected" stacks on top without dismissing this prompt.
     */
    fun showTelemetryConsent(
        activity: Activity,
        onShare: () -> Unit,
        onDecline: () -> Unit,
        onShowWhatsCollected: () -> Unit,
    ): Dialog {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(false)

        var decided = false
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
                StudioTheme.dp(activity, 30),
                StudioTheme.dp(activity, 34),
                StudioTheme.dp(activity, 28),
            )
        }

        root.addView(StudioTheme.label(activity, TelemetryCopy.PROMPT_TITLE, 28f, StudioTheme.WHITE, bold = true))
        root.addView(
            StudioTheme.label(activity, TelemetryCopy.PROMPT_BODY, 17f, StudioTheme.SUBTITLE).apply {
                setLineSpacing(StudioTheme.dp(activity, 4).toFloat(), 1f)
                setPadding(0, StudioTheme.dp(activity, 14), 0, StudioTheme.dp(activity, 26))
            },
        )

        val buttonRow = StudioTheme.row(activity)
        val infoBtn = primaryActionButton(
            activity,
            TelemetryCopy.WHATS_COLLECTED,
            StudioTheme.TOOL_TOP,
            StudioTheme.WHITE,
        ) {
            onShowWhatsCollected()
        }
        buttonRow.addView(
            infoBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 54)),
        )
        buttonRow.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))

        val declineBtn = primaryActionButton(
            activity,
            TelemetryCopy.DECLINE,
            StudioTheme.TOOL_TOP,
            StudioTheme.SUBTITLE,
        ) {
            if (!decided) {
                decided = true
                dialog.dismiss()
                onDecline()
            }
        }
        buttonRow.addView(
            declineBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 54)).apply {
                rightMargin = StudioTheme.dp(activity, 12)
            },
        )

        val shareBtn = primaryActionButton(
            activity,
            TelemetryCopy.SHARE,
            StudioTheme.YELLOW,
            StudioTheme.INK,
        ) {
            if (!decided) {
                decided = true
                dialog.dismiss()
                onShare()
            }
        }
        buttonRow.addView(
            shareBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, StudioTheme.dp(activity, 54)),
        )
        root.addView(buttonRow)

        dialog.setOnCancelListener {
            if (!decided) {
                decided = true
                onDecline()
            }
        }
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            setLayout((dm.widthPixels * 0.68f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.68f)
        }
        dialog.show()
        return dialog
    }

    /** Plain-English summary of what anonymous usage metrics send and never send. */
    fun showTelemetryInfo(activity: Activity): Dialog =
        createModal(
            activity = activity,
            title = TelemetryCopy.WHATS_COLLECTED,
            subtitle = "Anonymous usage metrics in Bike Studio",
            widthFraction = 0.72f,
        ) { _, body ->
            for ((heading, bullets) in TelemetryCopy.noticeSections) {
                body.addView(sectionHeading(activity, heading.uppercase()))
                val card = StudioTheme.column(activity).apply {
                    background = StudioTheme.surface(
                        activity,
                        StudioTheme.CARD_TOP,
                        StudioTheme.CARD_BOT,
                        StudioTheme.CARD_STROKE,
                        18,
                    )
                    setPadding(
                        StudioTheme.dp(activity, 22),
                        StudioTheme.dp(activity, 16),
                        StudioTheme.dp(activity, 22),
                        StudioTheme.dp(activity, 16),
                    )
                }
                bullets.forEachIndexed { idx, line ->
                    card.addView(
                        StudioTheme.label(activity, "•  $line", 15.5f, StudioTheme.SUBTITLE).apply {
                            setLineSpacing(StudioTheme.dp(activity, 3).toFloat(), 1f)
                            if (idx > 0) setPadding(0, StudioTheme.dp(activity, 8), 0, 0)
                        },
                    )
                }
                body.addView(
                    card,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = StudioTheme.dp(activity, 16) },
                )
            }
        }
}
