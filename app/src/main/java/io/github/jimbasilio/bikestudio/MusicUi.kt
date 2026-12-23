package io.github.jimbasilio.bikestudio

import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Outline
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Header and dialog share the same activity-scoped media controller. */
class MusicUi(
    private val activity: Activity,
    private val prefs: StudioPreferences,
    private val apps: () -> List<InstalledApp>,
    private val installer: ApkInstaller,
    private val getFromStore: (MusicService?) -> Unit,
    private val install: (TrackedApp, onError: (String) -> Unit) -> Unit,
    private val launch: (InstalledApp) -> Unit,
) {
    val player = NowPlaying(activity, prefs, ::render)
    private var sheet: Dialog? = null
    private var sheetRefresh: (() -> Unit)? = null
    private val pill = StudioTheme.row(activity).apply {
        background = StudioTheme.surface(activity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 14)
    }
    private val trackArea = StudioTheme.row(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), 0, dp(8), 0)
    }
    private val thumb = artView(8)
    private val title = StudioTheme.label(activity, "Music", 16f, StudioTheme.WHITE, bold = true, singleLine = true)
    private val subtitle = StudioTheme.label(activity, "", 13f, StudioTheme.MUTED, singleLine = true)
    private val trackText = StudioTheme.column(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    private val play = transportButton(R.drawable.ic_music_play, "Play", player::toggle)
    private val next = transportButton(R.drawable.ic_music_next, "Next", player::next)
    private val settings = StudioTheme.label(activity, "⋯", 25f, StudioTheme.WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        contentDescription = "Music settings"
        StudioTheme.bindTouch(activity, this, 14, ::showSheet)
    }
    private var slotWidth = 0

    init {
        trackArea.addView(thumb, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(8) })
        trackText.addView(title)
        trackText.addView(subtitle)
        trackArea.addView(trackText, LinearLayout.LayoutParams(0, -1, 1f))
        pill.addView(trackArea, LinearLayout.LayoutParams(0, -1, 1f))
        pill.addView(play, LinearLayout.LayoutParams(dp(64), -1))
        pill.addView(next, LinearLayout.LayoutParams(dp(64), -1))
        pill.addView(settings, LinearLayout.LayoutParams(dp(56), -1))
        StudioTheme.bindTouch(activity, trackArea, 14) {
            if (player.track != null) showSheet()
            else preferred()?.let(launch) ?: chooseApp()
        }
        StudioTheme.bindLongPress(trackArea, "Music settings", ::showSheet)
        render()
    }

    /**
     * The slot takes whatever the brand, status pills and clock leave over, so a longer status label or
     * headphone name shrinks the Music pill instead of squeezing the clock. Track text never affects it.
     */
    fun attach(header: LinearLayout) {
        val slot = object : FrameLayout(activity) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                // Child layout params can't change mid-layout.
                post {
                    slotWidth = w
                    render()
                }
            }
        }
        slot.addView(pill, FrameLayout.LayoutParams(0, -1))
        header.addView(slot, LinearLayout.LayoutParams(0, dp(56), 1f).apply {
            leftMargin = dp(12)
            rightMargin = dp(12)
        })
    }

    /** Call after the installed app list changes. */
    fun appsChanged() = render()

    private fun dp(value: Int) = StudioTheme.dp(activity, value)
    private fun preferred() = apps().firstOrNull { it.packageName == prefs.preferredMusicPackage }
    private fun source() = apps().firstOrNull { it.packageName == player.track?.packageName }

    private fun render() {
        val track = player.track
        val width = slotWidth.coerceAtMost(dp(if (track != null) 340 else 248))
        if (pill.layoutParams != null && pill.layoutParams.width != width) {
            pill.layoutParams = pill.layoutParams.apply { this.width = width }
        }
        title.text = track?.title ?: if (preferred() == null) "🎵 Music" else "Music"
        subtitle.text = preferred()?.let { "Open ${it.label}" } ?: "Choose an app"
        subtitle.visibility = if (track == null && slotWidth >= dp(160)) View.VISIBLE else View.GONE
        trackArea.contentDescription = if (track != null) "${track.title}, Music controls" else "Music. ${subtitle.text}"
        thumb.visibility = if ((track != null || preferred() != null) &&
            slotWidth >= dp(if (track == null) 180 else 220)) View.VISIBLE else View.GONE
        if (track != null) setArt(thumb, track)
        else {
            thumb.setImageDrawable(preferred()?.icon)
        }
        // Reserve the same positions even if an app cannot skip, or a session is temporarily absent.
        play.visibility = if (slotWidth >= dp(154)) {
            if (track != null) View.VISIBLE else View.GONE
        } else View.GONE
        next.visibility = if (slotWidth >= dp(288) && track != null) {
            if (track.canNext) View.VISIBLE else View.INVISIBLE
        } else View.GONE
        updatePlay(play, track)
        setEnabled(next, track?.canNext == true)
        settings.visibility = if (track == null && slotWidth >= dp(156)) View.VISIBLE else View.GONE
        sheetRefresh?.invoke()
    }

    private fun artView(radiusDp: Int) = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, dp(radiusDp).toFloat())
        }
    }

    private fun setArt(view: ImageView, track: MusicTrack?) {
        if (track?.art != null) view.setImageBitmap(track.art)
        else view.setImageDrawable(source()?.icon)
    }

    private fun updatePlay(button: ImageView, track: MusicTrack?) {
        button.setImageResource(if (track?.playing == true) R.drawable.ic_music_pause else R.drawable.ic_music_play)
        button.contentDescription = if (track?.playing == true) "Pause" else "Play"
        setEnabled(button, track?.canToggle == true)
    }

    private fun setEnabled(button: View, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.45f
    }

    private fun transportButton(icon: Int, description: String, action: () -> Unit): ImageView =
        ImageView(activity).apply {
            setImageResource(icon)
            setColorFilter(StudioTheme.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = description
            StudioTheme.bindTouch(activity, this, 14, action)
        }

    private fun action(label: String, primary: Boolean = false, onClick: () -> Unit): TextView =
        StudioTheme.label(activity, label, 18f, if (primary) StudioTheme.INK else StudioTheme.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0)
            background = if (primary) StudioTheme.surface(activity, StudioTheme.YELLOW, StudioTheme.YELLOW, StudioTheme.YELLOW, 14)
            else StudioTheme.surface(activity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 14)
            StudioTheme.bindTouch(activity, this, 14, onClick)
        }

    private fun LinearLayout.addAction(button: View) {
        addView(button, LinearLayout.LayoutParams(-1, dp(64)).apply { topMargin = dp(10) })
    }

    /** Bike Studio plus any installed OpenRide: one visit to Android's list can turn on both. */
    private fun controlApps(): List<Pair<String, Boolean>> {
        val on = player.packagesWithAccess()
        val rides = apps().filter {
            it.packageName == AppCatalog.PKG_OPENRIDE || it.packageName == AppCatalog.PKG_OPENRIDE_BETA
        }
        return listOf("Bike Studio" to (activity.packageName in on)) + rides.map { it.label to (it.packageName in on) }
    }

    private fun needsSetup() = controlApps().any { !it.second }

    /** Adds the switch checklist and returns its refresh, which hides it once everything is on. */
    private fun addAccessSection(body: LinearLayout): () -> Unit {
        val section = StudioTheme.column(activity)
        body.addView(section)
        var shown: List<Pair<String, Boolean>>? = null
        return {
            val state = controlApps()
            if (state != shown) {
                shown = state
                section.removeAllViews()
                section.visibility = if (state.all { it.second }) View.GONE else View.VISIBLE
                val names = state.filterNot { it.second }.joinToString(" and ") { it.first }
                section.addView(StudioTheme.label(activity,
                    "On the next screen, turn on $names and tap Allow. Then press Home.",
                    17f, StudioTheme.SUBTITLE).apply { setPadding(0, dp(6), 0, dp(4)) })
                state.forEach { (label, on) ->
                    val row = StudioTheme.row(activity)
                    row.addView(StudioTheme.label(activity, label, 18f, StudioTheme.WHITE, bold = true, singleLine = true),
                        LinearLayout.LayoutParams(0, -2, 1f))
                    row.addView(StudioTheme.label(activity, if (on) "✓  On" else "Off", 17f,
                        if (on) StudioTheme.GREEN else StudioTheme.MUTED, bold = true))
                    section.addView(row, LinearLayout.LayoutParams(-1, dp(40)))
                }
                section.addView(StudioTheme.label(activity,
                    "Android will warn that these apps can read notifications. It has no separate switch for music. Bike Studio doesn't read them.",
                    15f, StudioTheme.MUTED).apply { setPadding(0, dp(4), 0, 0) })
                section.addAction(action("Open settings", primary = true, onClick = ::openAccess))
            }
        }
    }

    /** On returning Home, picks up music setup where the rider left off. Each step is offered once. */
    fun maybeOfferSetup() {
        if (sheet?.isShowing == true) return
        val pending = prefs.musicSetupOffer == OFFER_PENDING
        when (MusicSetup.nextStep(
            target = prefs.musicSetupTarget,
            preferred = prefs.preferredMusicPackage,
            installed = apps().map { it.packageName }.toSet(),
            offerPending = pending,
            appReady = isReady(prefs.preferredMusicPackage),
            controlsOn = !needsSetup(),
        )) {
            MusicSetupStep.OPEN_APP ->
                apps().firstOrNull { it.packageName == prefs.musicSetupTarget }?.let(::showOpenApp)
            MusicSetupStep.FINISH_APP_SETUP -> {
                prefs.musicSetupOffer = OFFER_DONE
                preferred()?.let(::showFinishAppSetup)
            }
            MusicSetupStep.TURN_ON_CONTROLS -> {
                prefs.musicSetupOffer = OFFER_DONE
                showSetup()
            }
            MusicSetupStep.NONE -> if (pending) prefs.musicSetupOffer = OFFER_DONE
        }
    }

    /** Metrolist keeps its player service switched off until its welcome steps are done. */
    private fun isReady(pkg: String?): Boolean = pkg != MusicSetup.PKG_METROLIST ||
        activity.packageManager.queryIntentServices(
            Intent("android.media.browse.MediaBrowserService").setPackage(pkg), 0,
        ).isNotEmpty()

    /** Opens a music app and remembers it, so Home can help with the next step on the way back. */
    private fun start(app: InstalledApp, guided: Boolean) {
        sheetRefresh = null
        sheet?.dismiss()
        prefs.musicSetupTarget = null
        player.select(app.packageName)
        if (guided || prefs.musicSetupOffer == null) prefs.musicSetupOffer = OFFER_PENDING
        Toast.makeText(activity, "Start a song, then press Home to come back", Toast.LENGTH_LONG).show()
        launch(app)
    }

    /** A rider with no music app yet is asked about their service, not shown an empty list. */
    private fun chooseApp() = if (availableApps().isEmpty()) showServices() else showPicker()

    private fun note(text: String, size: Float = 17f, color: Int = StudioTheme.SUBTITLE) =
        StudioTheme.label(activity, text, size, color).apply { setPadding(0, dp(6), 0, dp(6)) }

    private fun LinearLayout.addSteps(steps: List<String>) = steps.forEachIndexed { index, step ->
        val row = StudioTheme.row(activity).apply { gravity = Gravity.TOP }
        row.addView(StudioTheme.label(activity, "${index + 1}", 18f, StudioTheme.YELLOW, bold = true),
            LinearLayout.LayoutParams(dp(30), -2))
        row.addView(StudioTheme.label(activity, step, 17f, StudioTheme.WHITE), LinearLayout.LayoutParams(0, -2, 1f))
        addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun showServices() {
        sheet?.dismiss()
        sheetRefresh = null
        sheet = StudioDialogs.createModal(activity, "What do you use for music?",
            "Pick one and Bike Studio will help you set it up.", 0.52f, compact = true) { dialog, body ->
            MusicSetup.services.forEach { service ->
                val app = apps().firstOrNull { it.packageName == service.packageName }
                val row = StudioTheme.row(activity).apply {
                    background = StudioTheme.surface(activity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 14)
                    setPadding(dp(20), 0, dp(20), 0)
                }
                row.addView(StudioTheme.label(activity, service.name, 19f, StudioTheme.WHITE, bold = true, singleLine = true),
                    LinearLayout.LayoutParams(0, -2, 1f))
                val detail = if (app != null) "Installed" else service.note
                if (detail != null) row.addView(StudioTheme.label(activity, detail, 15f, StudioTheme.MUTED))
                StudioTheme.bindTouch(activity, row, 14) {
                    dialog.dismiss()
                    when {
                        app != null -> showOpenApp(app)
                        service == MusicSetup.youTubeMusic -> showInstallMetrolist()
                        else -> getFromStore(service)
                    }
                }
                body.addAction(row)
            }
            body.addAction(action("Something else") {
                dialog.dismiss()
                getFromStore(null)
            })
        }
    }

    private var installError: String? = null
    private var lookingUp = false

    fun installChanged() {
        lookingUp = false
        sheetRefresh?.invoke()
        // If the rider closed the install screen early, still show them what's next.
        if (installer.currentState is InstallProgress.Succeeded) maybeOfferSetup()
    }

    private fun showInstallMetrolist() {
        sheet?.dismiss()
        sheetRefresh = null
        installError = null
        installer.clearTerminalState()
        sheet = StudioDialogs.createModal(activity, "Set up YouTube Music",
            "It plays through a free app called Metrolist.", 0.52f, compact = true) { dialog, body ->
            body.addView(note("YouTube's own music app won't sign in on this bike. Metrolist is an unofficial app that plays YouTube Music instead."))
            body.addView(note("Because it's unofficial, it may conflict with YouTube's terms, and it can stop working until it's updated. It tells you when there's an update.", 15f, StudioTheme.MUTED))
            val status = note("", 17f, StudioTheme.WHITE)
            body.addView(status)
            val button = action("", primary = true) {
                if (!installer.canRequestPackageInstalls()) {
                    try {
                        activity.startActivity(installer.unknownSourcesSettingsIntent())
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(activity, "Look for Install unknown apps in your tablet settings.", Toast.LENGTH_LONG).show()
                    }
                } else if (!lookingUp && !installer.isBusy()) {
                    installError = null
                    installer.clearTerminalState()
                    lookingUp = true
                    prefs.musicSetupTarget = MusicSetup.PKG_METROLIST
                    sheetRefresh?.invoke()
                    install(MusicSetup.metrolist) { error ->
                        lookingUp = false
                        installError = error
                        sheetRefresh?.invoke()
                    }
                }
            }
            body.addAction(button)
            val refresh = {
                val progress = installer.currentState
                val installed = apps().firstOrNull { it.packageName == MusicSetup.PKG_METROLIST }
                if (installed != null && !installer.isBusy()) {
                    sheetRefresh = null
                    installer.clearTerminalState()
                    dialog.dismiss()
                    showOpenApp(installed)
                } else {
                    val allowed = installer.canRequestPackageInstalls()
                    val working = lookingUp || installer.isBusy()
                    status.text = when {
                        !allowed && Build.VERSION.SDK_INT < Build.VERSION_CODES.O ->
                            "First, let this tablet install apps: on the next screen, scroll down and turn on Unknown sources. Tap OK, then tap the back arrow at the bottom."
                        !allowed -> "First, let Bike Studio install apps: turn on the switch on the next screen, then tap the back arrow at the bottom."
                        lookingUp -> "Finding the latest version…"
                        progress is InstallProgress.Downloading ->
                            if (progress.totalBytes > 0) "Downloading… ${progress.bytesRead * 100 / progress.totalBytes}%" else "Downloading…"
                        progress is InstallProgress.Staging -> "Checking the download…"
                        progress is InstallProgress.AwaitingConfirmation -> "Tap Install when Android asks."
                        progress is InstallProgress.Failed && progress.cancelled -> "Not installed yet. Tap Try again when you're ready."
                        progress is InstallProgress.Failed -> progress.message
                        else -> installError.orEmpty()
                    }
                    status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
                    val failed = installError != null || progress is InstallProgress.Failed
                    button.text = when {
                        !allowed -> "Open settings"
                        working -> "Installing…"
                        failed -> "Try again"
                        else -> "Install Metrolist"
                    }
                    setEnabled(button, !working)
                }
            }
            sheetRefresh = refresh
            refresh()
            dialog.setOnDismissListener { if (sheet === dialog) sheetRefresh = null }
        }
    }

    private fun showOpenApp(app: InstalledApp) {
        sheet?.dismiss()
        sheetRefresh = null
        val justInstalled = prefs.musicSetupTarget == app.packageName
        prefs.musicSetupTarget = null
        val metrolist = app.packageName == MusicSetup.PKG_METROLIST
        // A new Metrolist looks ready until it's opened once, so also go by having just installed it.
        val needsWelcome = metrolist && (justInstalled || !isReady(app.packageName))
        sheet = StudioDialogs.createModal(activity, "${app.label} is installed",
            "Now play your first song.", 0.52f, compact = true) { dialog, body ->
            body.addSteps(listOfNotNull(
                when {
                    needsWelcome -> "Tap Begin setup and go through every step. OpenRide can't find Metrolist until you finish."
                    metrolist -> null
                    else -> "Sign in with your ${app.label} account."
                },
                if (metrolist) "Start a song. Sign in if you want your own YouTube Music library." else "Start a song.",
                "Press Home. Bike Studio will help with the rest.",
            ))
            body.addAction(action("Open ${app.label}", primary = true) { start(app, guided = true) })
            body.addAction(action("Not now") { dialog.dismiss() })
        }
    }

    private fun showFinishAppSetup(app: InstalledApp) {
        sheet?.dismiss()
        sheetRefresh = null
        sheet = StudioDialogs.createModal(activity, "Finish setting up ${app.label}",
            "OpenRide can't find it until its setup is done.", 0.52f, compact = true) { dialog, body ->
            body.addView(note("Open ${app.label}, go through every setup step, then start a song and press Home."))
            body.addAction(action("Open ${app.label}", primary = true) { start(app, guided = true) })
            body.addAction(action("Not now") { dialog.dismiss() })
        }
    }

    private fun showReady() {
        sheet?.dismiss()
        sheetRefresh = null
        val others = controlApps().drop(1).map { it.first }
        val app = source() ?: preferred()
        sheet = StudioDialogs.createModal(activity, "Music is ready",
            widthFraction = 0.52f, compact = true) { dialog, body ->
            val idle = player.track == null && app != null
            val lead = if (idle) "Start a song and it will show" else "Your song shows"
            body.addView(note(
                if (others.isEmpty()) "$lead at the top of Home. Pause or skip it there."
                else "$lead at the top of Home and in ${others.joinToString(" and ")}. Pause or skip it from either one."))
            if (idle && app != null) {
                body.addAction(action("Open ${app.label}", primary = true) { start(app, guided = false) })
            } else {
                body.addAction(action("Done", primary = true) { dialog.dismiss() })
            }
        }
    }

    private fun showSetup() {
        sheet?.dismiss()
        sheetRefresh = null
        val others = controlApps().drop(1).map { it.first }
        val where = (listOf("Home") + others).joinToString(" and ")
        sheet = StudioDialogs.createModal(activity, "Turn on music controls?",
            "See what's playing and control it from $where.", 0.52f, compact = true) { dialog, body ->
            val refreshAccess = addAccessSection(body)
            body.addAction(action("Not now") { dialog.dismiss() })
            sheetRefresh = {
                refreshAccess()
                if (!needsSetup()) {
                    sheetRefresh = null
                    dialog.dismiss()
                    showReady()
                }
            }
            refreshAccess()
            dialog.setOnDismissListener { if (sheet === dialog) sheetRefresh = null }
        }
    }

    fun showSheet() {
        sheet?.dismiss()
        sheetRefresh = null
        sheet = StudioDialogs.createModal(activity, "Music", widthFraction = 0.52f, compact = true) { dialog, body ->
            val art = artView(14)
            val details = StudioTheme.column(activity)
            val name = StudioTheme.label(activity, "", 24f, StudioTheme.WHITE, bold = true, singleLine = true)
            val artist = StudioTheme.label(activity, "", 18f, StudioTheme.MUTED, singleLine = true)
            details.addView(name)
            details.addView(artist)
            val info = StudioTheme.row(activity)
            info.addView(art, LinearLayout.LayoutParams(dp(120), dp(120)).apply { rightMargin = dp(20) })
            info.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
            body.addView(info)
            val buttons = StudioTheme.row(activity).apply { gravity = Gravity.CENTER }
            val previous = transportButton(R.drawable.ic_music_previous, "Previous", player::previous)
            val toggle = transportButton(R.drawable.ic_music_play, "Play", player::toggle)
            val skip = transportButton(R.drawable.ic_music_next, "Next", player::next)
            listOf(previous, toggle, skip).forEach {
                buttons.addView(it, LinearLayout.LayoutParams(dp(72), dp(64)))
            }
            body.addView(buttons)
            val open = action("Open music app", primary = true) {
                val active = source()
                val target = active ?: preferred()
                if (target == null) chooseApp()
                else {
                    dialog.dismiss()
                    if (active == null || !player.openActive()) launch(target)
                }
            }
            val choose = action("Change app", onClick = ::chooseApp)
            val actions = StudioTheme.row(activity)
            actions.addView(open, LinearLayout.LayoutParams(0, dp(64), 1f).apply { rightMargin = dp(10) })
            actions.addView(choose, LinearLayout.LayoutParams(0, dp(64), 1f))
            body.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            val setup = action("Turn on music controls", onClick = ::showSetup)
            body.addAction(setup)
            sheetRefresh = {
                val track = player.track
                val preferredApp = preferred()
                name.text = track?.title ?: preferredApp?.label ?: "Choose a music app"
                artist.text = track?.artist ?: "Ready to open"
                val artSize = dp(if (track != null) 120 else 76)
                if (art.layoutParams.width != artSize) {
                    art.layoutParams = art.layoutParams.apply { width = artSize; height = artSize }
                }
                if (track != null) setArt(art, track) else art.setImageDrawable(preferredApp?.icon)
                info.visibility = if (track != null || preferredApp != null) View.VISIBLE else View.GONE
                buttons.visibility = if (track != null) View.VISIBLE else View.GONE
                updatePlay(toggle, track)
                setEnabled(previous, track?.canPrevious == true)
                setEnabled(skip, track?.canNext == true)
                open.text = (source() ?: preferredApp)?.let { "Open ${it.label}" } ?: "Choose music app"
                choose.visibility = if (track != null || preferredApp != null) View.VISIBLE else View.GONE
                setup.visibility = if (needsSetup()) View.VISIBLE else View.GONE
            }
            sheetRefresh?.invoke()
            dialog.setOnDismissListener { if (sheet === dialog) sheetRefresh = null }
        }
    }

    private fun availableApps() = apps().filter {
        !NowPlayingRules.excluded(it.packageName) && it.category != AppCategory.WATCH &&
            it.category != AppCategory.RIDE &&
            (it.packageName in NowPlayingRules.knownPackages || it.packageName in player.publishers ||
                it.packageName == prefs.preferredMusicPackage)
    }.sortedBy { it.label.lowercase() }

    private fun showPicker() {
        sheet?.dismiss()
        sheetRefresh = null
        sheet = StudioDialogs.createModal(activity, "Choose a music app",
            "Tap an app to open it now. Music will open it next time.", 0.52f, compact = true) { dialog, body ->
            val choices = availableApps()
            choices.forEach { app ->
                val row = StudioTheme.row(activity).apply {
                    background = StudioTheme.surface(activity, StudioTheme.TOOL_TOP, StudioTheme.TOOL_BOT, StudioTheme.TOOL_STROKE, 14)
                    setPadding(dp(16), 0, dp(16), 0)
                }
                val icon = ImageView(activity).apply { setImageDrawable(app.icon) }
                row.addView(icon, LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(12) })
                val label = if (app.packageName == prefs.preferredMusicPackage) "${app.label}  ✓" else app.label
                row.addView(StudioTheme.label(activity, label, 18f, StudioTheme.WHITE, bold = true, singleLine = true),
                    LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(StudioTheme.label(activity, "Open ↗", 16f, StudioTheme.LAVENDER, bold = true))
                StudioTheme.bindTouch(activity, row, 14) {
                    start(app, guided = false)
                }
                body.addAction(row)
            }
            body.addAction(action("Set up another music app", onClick = ::showServices))
            if (preferred() != null) body.addAction(action("Clear music app choice") {
                // Stop refreshing first: clearing can shrink the list, which would reopen this picker.
                sheetRefresh = null
                dialog.dismiss()
                player.select(null)
            })
            sheetRefresh = {
                if (availableApps().map { it.packageName } != choices.map { it.packageName }) {
                    chooseApp()
                }
            }
            dialog.setOnDismissListener { if (sheet === dialog) sheetRefresh = null }
        }
    }

    private fun openAccess() {
        try {
            activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            openAppDetails()
        } catch (_: SecurityException) {
            openAppDetails()
        }
    }

    private fun openAppDetails() {
        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))
        Toast.makeText(activity, "Look for Notification access in your tablet settings.", Toast.LENGTH_LONG).show()
    }

    fun close() {
        sheet?.dismiss()
        sheet = null
        player.stop()
    }

    private companion object {
        const val OFFER_PENDING = "pending"
        const val OFFER_DONE = "done"
    }
}
