package io.github.jimbasilio.bikestudio

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build

enum class AppCategory(val title: String) {
    WATCH("Watch"),
    LISTEN("Listen"),
    RIDE("Ride"),
    TOOLS("Tools"),
    OTHER("Other"),
}

data class InstalledApp(
    val packageName: String,
    val activityName: String?,
    val label: String,
    val category: AppCategory,
    val accentColor: Int,
    val icon: Drawable? = null,
    val subtitle: String? = null,
)

object AppCatalog {
    const val PKG_OPENRIDE = "dev.digitalducktape.openride.real"
    const val PKG_OPENRIDE_BETA = "dev.digitalducktape.openride.beta"
    const val PKG_GRUPETTO = "com.spop.poverlay"
    const val PKG_GRUPETTO_BETA = "com.spop.poverlay.beta"
    const val PKG_AFFERFREE = "org.afferfree"
    const val PKG_PELOTON_ACTIVITY = "com.peloton.activity"
    const val PKG_PELOTON_LAUNCHER = "com.peloton.launcher"
    const val PKG_PELOTON_PLUGIN_UI = "com.onepeloton.systempluginui"

    private data class CuratedMeta(
        val displayName: String? = null,
        val category: AppCategory,
        val accent: Int,
        val defaultPriority: Int = 999,
        val explicitActivity: String? = null,
        val subtitle: String? = null,
        val autoPin: Boolean = true,
    )

    private val curated: Map<String, CuratedMeta> = mapOf(
        // Watch / Streaming
        "com.netflix.mediaclient" to CuratedMeta("Netflix", AppCategory.WATCH, StudioTheme.PINK, 10, "com.netflix.mediaclient.ui.launch.UIWebViewActivity"),
        "org.smarttube.stable" to CuratedMeta("SmartTube", AppCategory.WATCH, StudioTheme.RED, 15, "com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity"),
        "com.google.android.youtube" to CuratedMeta("YouTube", AppCategory.WATCH, StudioTheme.RED, 18),
        "com.google.android.youtube.tv" to CuratedMeta("YouTube TV", AppCategory.WATCH, StudioTheme.RED, 19),
        "com.plexapp.android" to CuratedMeta("Plex", AppCategory.WATCH, StudioTheme.YELLOW, 60, autoPin = false),
        "com.disney.disneyplus" to CuratedMeta("Disney+", AppCategory.WATCH, StudioTheme.CYAN, 25),
        "com.hbo.hbonow" to CuratedMeta("Max", AppCategory.WATCH, StudioTheme.LAVENDER, 26),
        "com.wbd.stream" to CuratedMeta("Max", AppCategory.WATCH, StudioTheme.LAVENDER, 26),
        "com.amazon.avod.thirdpartyclient" to CuratedMeta("Prime Video", AppCategory.WATCH, StudioTheme.CYAN, 18),
        "com.hulu.plus" to CuratedMeta("Hulu", AppCategory.WATCH, StudioTheme.GREEN, 28),
        "com.peacocktv.peacockandroid" to CuratedMeta("Peacock", AppCategory.WATCH, StudioTheme.YELLOW, 29),
        "com.apple.atve.androidtv.appletv" to CuratedMeta("Apple TV", AppCategory.WATCH, StudioTheme.WHITE, 30),
        "com.apple.atve.amazon.appletv" to CuratedMeta("Apple TV", AppCategory.WATCH, StudioTheme.WHITE, 30),
        "org.jellyfin.mobile" to CuratedMeta("Jellyfin", AppCategory.WATCH, StudioTheme.LAVENDER, 31, autoPin = false),
        "com.android.chrome" to CuratedMeta("Chrome", AppCategory.WATCH, StudioTheme.CYAN, 40),
        "org.mozilla.firefox" to CuratedMeta("Firefox", AppCategory.WATCH, StudioTheme.ORANGE, 41),

        // Listen
        "com.spotify.music" to CuratedMeta("Spotify", AppCategory.LISTEN, StudioTheme.GREEN, 20),
        "com.spotify.tv.android" to CuratedMeta("Spotify", AppCategory.LISTEN, StudioTheme.GREEN, 21),
        "com.google.android.apps.youtube.music" to CuratedMeta("YT Music", AppCategory.LISTEN, StudioTheme.RED, 37),
        "com.apple.android.music" to CuratedMeta("Apple Music", AppCategory.LISTEN, StudioTheme.PINK, 38),
        "com.audible.application" to CuratedMeta("Audible", AppCategory.LISTEN, StudioTheme.ORANGE, 39),

        // Ride / Training
        PKG_OPENRIDE to CuratedMeta("OpenRide", AppCategory.RIDE, StudioTheme.WHITE, 100),
        PKG_OPENRIDE_BETA to CuratedMeta("OpenRide Beta", AppCategory.RIDE, StudioTheme.LAVENDER, 110),
        PKG_GRUPETTO to CuratedMeta("Grupetto", AppCategory.RIDE, StudioTheme.ORANGE, 5, subtitle = "Ride Stats"),
        PKG_GRUPETTO_BETA to CuratedMeta("Grupetto Beta", AppCategory.RIDE, StudioTheme.ORANGE, 125, subtitle = "Ride Stats"),
        "com.zwift.zwiftgame" to CuratedMeta("Zwift", AppCategory.RIDE, StudioTheme.ORANGE, 45),
        "com.mywhoosh.whooshgame" to CuratedMeta("MyWhoosh", AppCategory.RIDE, StudioTheme.CYAN, 46),
        "com.rouvy.app" to CuratedMeta("ROUVY", AppCategory.RIDE, StudioTheme.RED, 47),
        "org.cagnulen.qdomyoszwift" to CuratedMeta("QZ", AppCategory.RIDE, StudioTheme.CYAN, 135),

        // Tools
        "com.android.settings" to CuratedMeta("Settings", AppCategory.TOOLS, StudioTheme.MUTED, 500),
        PKG_AFFERFREE to CuratedMeta("AfferFree", AppCategory.TOOLS, StudioTheme.CYAN, 502, subtitle = "Bike Sensor Driver", autoPin = false),
        "com.aurora.store" to CuratedMeta("Aurora Store", AppCategory.TOOLS, StudioTheme.CYAN, 505),
        "app.lawnchair" to CuratedMeta("Lawnchair", AppCategory.TOOLS, StudioTheme.MUTED, 510),
        "com.teslacoilsw.launcher" to CuratedMeta("Nova Launcher", AppCategory.TOOLS, StudioTheme.MUTED, 511),
    )

    private val hiddenPrefixes = listOf(
        "com.peloton.",
        "com.onepeloton.",
        "io.github.jimbasilio.bikestudio",
    )

    private val systemToolPrefixes = listOf(
        "com.android.",
        "org.codeaurora.",
        "com.qualcomm.",
        "com.google.android.documentsui",
        "com.google.android.packageinstaller",
    )

    fun isHiddenPackage(packageName: String): Boolean =
        hiddenPrefixes.any { packageName == it || packageName.startsWith(it) }

    fun classify(packageName: String, rawLabel: String, androidCategory: Int?): Triple<String, AppCategory, Int> {
        curated[packageName]?.let { meta ->
            return Triple(meta.displayName ?: rawLabel, meta.category, meta.accent)
        }
        if (systemToolPrefixes.any { packageName == it || packageName.startsWith(it) }) {
            return Triple(rawLabel, AppCategory.TOOLS, StudioTheme.MUTED)
        }
        val cat = when (androidCategory) {
            ApplicationInfo.CATEGORY_VIDEO -> AppCategory.WATCH
            ApplicationInfo.CATEGORY_AUDIO -> AppCategory.LISTEN
            ApplicationInfo.CATEGORY_PRODUCTIVITY, ApplicationInfo.CATEGORY_MAPS -> AppCategory.TOOLS
            else -> AppCategory.OTHER
        }
        val accent = when (cat) {
            AppCategory.WATCH -> StudioTheme.CYAN
            AppCategory.LISTEN -> StudioTheme.GREEN
            AppCategory.RIDE -> StudioTheme.YELLOW
            AppCategory.TOOLS -> StudioTheme.MUTED
            AppCategory.OTHER -> StudioTheme.LAVENDER
        }
        return Triple(rawLabel, cat, accent)
    }

    const val DEFAULT_PIN_COUNT = 3

    /**
     * Picks up to [limit] sensible first-run favorite apps for the right-hand Home shelf
     * (default 3 → clean 2x2 grid with All Apps: Grupetto, Netflix, SmartTube).
     * Excludes OpenRide (left Hero card), stock system tools, and manual-pin-only apps like Plex.
     */
    fun defaultPinned(installed: List<InstalledApp>, limit: Int = DEFAULT_PIN_COUNT): List<String> {
        val heroManaged = setOf(PKG_OPENRIDE, PKG_OPENRIDE_BETA, PKG_GRUPETTO_BETA)
        return installed
            .filter {
                it.packageName !in heroManaged &&
                    it.category != AppCategory.TOOLS &&
                    (curated[it.packageName]?.autoPin ?: true)
            }
            .sortedWith(
                compareBy<InstalledApp>(
                    { curated[it.packageName]?.defaultPriority ?: 400 },
                    { it.label.lowercase() },
                ),
            )
            .take(limit)
            .map { it.packageName }
    }

    fun isGrupettoPackage(packageName: String): Boolean =
        packageName == PKG_GRUPETTO || packageName == PKG_GRUPETTO_BETA

    fun isHeroManagedPackage(packageName: String): Boolean =
        packageName == PKG_OPENRIDE || packageName == PKG_OPENRIDE_BETA

    /**
     * Returns installed apps eligible for a right-hand Home shelf slot.
     * Excludes OpenRide / OpenRide Beta (already anchored on the left Hero card)
     * and any packages in [excludePackages].
     */
    fun shelfCandidates(
        installed: List<InstalledApp>,
        excludePackages: Set<String> = emptySet(),
    ): List<InstalledApp> =
        installed
            .filter { !isHeroManagedPackage(it.packageName) && it.packageName !in excludePackages }
            .sortedWith(
                compareBy<InstalledApp>(
                    { if (it.category == AppCategory.TOOLS) 1 else 0 },
                    { curated[it.packageName]?.defaultPriority ?: 400 },
                    { it.label.lowercase() },
                ),
            )

    /** Replaces [targetPkg] with [replacementPkg] while keeping its exact slot order. */
    fun replacePinned(current: List<String>, targetPkg: String, replacementPkg: String): List<String> {
        val idx = current.indexOf(targetPkg)
        if (idx < 0 || targetPkg == replacementPkg) return current
        val out = current.toMutableList()
        out.remove(replacementPkg)
        val insertAt = idx.coerceAtMost(out.size)
        if (insertAt < out.size && out[insertAt] == targetPkg) {
            out[insertAt] = replacementPkg
        } else {
            val refreshedIdx = out.indexOf(targetPkg)
            if (refreshedIdx >= 0) out[refreshedIdx] = replacementPkg
        }
        return out.distinct()
    }

    /** Removes [targetPkg] from the pinned list while keeping all other slots in order. */
    fun removePinned(current: List<String>, targetPkg: String): List<String> =
        current.filter { it != targetPkg }

    fun discoverInstalled(pm: PackageManager): List<InstalledApp> {
        val byPkg = linkedMapOf<String, InstalledApp>()
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
        )
        for (intent in intents) {
            val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            for (ri in resolved) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName ?: continue
                if (isHiddenPackage(pkg) || byPkg.containsKey(pkg)) continue
                val rawLabel = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
                val androidCat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    try {
                        pm.getApplicationInfo(pkg, 0).category
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
                val (label, category, accent) = classify(pkg, rawLabel, androidCat)
                val icon = try {
                    pm.getApplicationIcon(pkg)
                } catch (_: Exception) {
                    null
                }
                val activity = curated[pkg]?.explicitActivity ?: ai.name
                val subtitle = curated[pkg]?.subtitle ?: if (category == AppCategory.OTHER) null else category.title
                byPkg[pkg] = InstalledApp(
                    packageName = pkg,
                    activityName = activity,
                    label = label,
                    category = category,
                    accentColor = accent,
                    icon = icon,
                    subtitle = subtitle,
                )
            }
        }
        return byPkg.values.sortedWith(
            compareBy<InstalledApp>({ it.category.ordinal }, { it.label.lowercase() }),
        )
    }

    fun launchIntent(pm: PackageManager, app: InstalledApp): Intent? {
        val pkg = app.packageName
        val explicit = curated[pkg]?.explicitActivity
        if (explicit != null) {
            return Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkg, explicit))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        pm.getLaunchIntentForPackage(pkg)?.let {
            return it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        pm.getLeanbackLaunchIntentForPackage(pkg)?.let {
            return it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (app.activityName != null) {
            return Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkg, app.activityName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return null
    }
}
