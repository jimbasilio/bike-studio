package io.github.jimbasilio.bikestudio

import android.content.ComponentName
import android.content.Context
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

sealed class HeroResolution {
    data class Resolved(
        val app: InstalledApp,
        val isOpenRideBeta: Boolean = false,
        val isExplicitPin: Boolean = false,
        val subtitle: String,
        val ctaLabel: String,
    ) : HeroResolution()

    object ChoosePrimary : HeroResolution()
}

data class InstalledApp(
    val packageName: String,
    val activityName: String?,
    val label: String,
    val category: AppCategory,
    val accentColor: Int,
    val icon: Drawable? = null,
    val subtitle: String? = null,
    val packageSizeBytes: Long = 0L,
    val isSystemApp: Boolean = false,
    val versionName: String? = null,
) {
    /** Stable Home tile identity. Android settings and updates still use [packageName]. */
    val launchKey = AppCatalog.launchKey(packageName, activityName)
}

object AppCatalog {
    const val PKG_OPENRIDE = "dev.digitalducktape.openride.real"
    const val PKG_AURORA = "com.aurora.store"
    const val PKG_OPENRIDE_BETA = "dev.digitalducktape.openride.beta"
    const val PKG_GRUPETTO = "com.spop.poverlay"
    const val PKG_GRUPETTO_BETA = "com.spop.poverlay.beta"
    const val PKG_AFFERFREE = "org.afferfree"
    const val PKG_SMARTSPIN2K = "com.smartspin2k.app"
    const val PKG_QZ = "org.cagnulen.qdomyoszwift"
    const val PKG_OPENPELO = "com.doudar.openpelo"
    const val PKG_OPENPELO_STREAMS = "com.doudar.openpelo.streams"
    const val PKG_PELOTON_ACTIVITY = "com.peloton.activity"
    const val PKG_PELOTON_APP = "com.onepeloton.callisto"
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
        "com.android.chrome" to CuratedMeta("Chrome", AppCategory.WATCH, StudioTheme.CYAN, 40, autoPin = false),
        "org.mozilla.firefox" to CuratedMeta("Firefox", AppCategory.WATCH, StudioTheme.ORANGE, 41, autoPin = false),

        // Listen
        "com.spotify.music" to CuratedMeta("Spotify", AppCategory.LISTEN, StudioTheme.GREEN, 20),
        "com.spotify.tv.android" to CuratedMeta("Spotify", AppCategory.LISTEN, StudioTheme.GREEN, 21),
        "com.metrolist.music" to CuratedMeta("Metrolist", AppCategory.LISTEN, StudioTheme.RED, 22, subtitle = "YouTube Music"),
        "com.maxrave.simpmusic" to CuratedMeta("SimpMusic", AppCategory.LISTEN, StudioTheme.RED, 23, subtitle = "YouTube Music"),
        "com.dd3boh.outertune" to CuratedMeta("OuterTune", AppCategory.LISTEN, StudioTheme.RED, 24, subtitle = "YouTube Music"),
        "com.pandora.android" to CuratedMeta("Pandora", AppCategory.LISTEN, StudioTheme.CYAN, 34),
        "com.sirius" to CuratedMeta("SiriusXM", AppCategory.LISTEN, StudioTheme.CYAN, 35),
        "tv.plex.labs.plexamp" to CuratedMeta("Plexamp", AppCategory.LISTEN, StudioTheme.YELLOW, 36, autoPin = false),
        "com.google.android.apps.youtube.music" to CuratedMeta("YT Music", AppCategory.LISTEN, StudioTheme.RED, 37),
        "com.apple.android.music" to CuratedMeta("Apple Music", AppCategory.LISTEN, StudioTheme.PINK, 38),
        "com.audible.application" to CuratedMeta("Audible", AppCategory.LISTEN, StudioTheme.ORANGE, 39),

        // Ride / Training
        PKG_OPENRIDE to CuratedMeta("OpenRide", AppCategory.RIDE, StudioTheme.WHITE, 100),
        PKG_OPENRIDE_BETA to CuratedMeta("OpenRide Beta", AppCategory.RIDE, StudioTheme.LAVENDER, 110),
        PKG_GRUPETTO to CuratedMeta("Grupetto", AppCategory.RIDE, StudioTheme.ORANGE, 5, subtitle = "Ride Stats"),
        PKG_GRUPETTO_BETA to CuratedMeta("Grupetto Beta", AppCategory.RIDE, StudioTheme.ORANGE, 125, subtitle = "Ride Stats"),
        PKG_PELOTON_ACTIVITY to CuratedMeta("Peloton", AppCategory.RIDE, StudioTheme.RED, autoPin = false),
        PKG_PELOTON_APP to CuratedMeta("Peloton App", AppCategory.RIDE, StudioTheme.RED, autoPin = false),
        "com.zwift.zwiftgame" to CuratedMeta("Zwift", AppCategory.RIDE, StudioTheme.ORANGE, 45),
        "com.mywhoosh.whooshgame" to CuratedMeta("MyWhoosh", AppCategory.RIDE, StudioTheme.CYAN, 46),
        "com.rouvy.app" to CuratedMeta("ROUVY", AppCategory.RIDE, StudioTheme.RED, 47),
        PKG_OPENPELO_STREAMS to CuratedMeta(category = AppCategory.RIDE, accent = StudioTheme.CYAN, defaultPriority = 48, subtitle = "Moonlight"),
        PKG_SMARTSPIN2K to CuratedMeta("SmartSpin2k", AppCategory.RIDE, StudioTheme.CYAN, 49, subtitle = "Smart Resistance"),
        PKG_QZ to CuratedMeta("QZ", AppCategory.RIDE, StudioTheme.CYAN, 135),

        // Tools
        "com.android.settings" to CuratedMeta("Settings", AppCategory.TOOLS, StudioTheme.MUTED, 500),
        PKG_AFFERFREE to CuratedMeta("AfferFree", AppCategory.TOOLS, StudioTheme.CYAN, 502, subtitle = "Bike Sensor Driver", autoPin = false),
        "com.aurora.store" to CuratedMeta("Aurora Store", AppCategory.TOOLS, StudioTheme.CYAN, 505, subtitle = "App Store", autoPin = false),
        PKG_OPENPELO to CuratedMeta("OpenPelo", AppCategory.TOOLS, StudioTheme.LAVENDER, 506, subtitle = "Toolbox", autoPin = false),
        "dev.imranr.obtainium" to CuratedMeta("Obtainium", AppCategory.TOOLS, StudioTheme.LAVENDER, 506, subtitle = "App Updater", autoPin = false),
        "dev.imranr.obtainium.fdroid" to CuratedMeta("Obtainium", AppCategory.TOOLS, StudioTheme.LAVENDER, 506, subtitle = "App Updater", autoPin = false),
        "org.fdroid.fdroid" to CuratedMeta("F-Droid", AppCategory.TOOLS, StudioTheme.CYAN, 507, subtitle = "Community Apps", autoPin = false),
        "com.looker.droidify" to CuratedMeta("Droid-ify", AppCategory.TOOLS, StudioTheme.CYAN, 508, subtitle = "Community Apps", autoPin = false),
        "com.machiav3lli.fdroid" to CuratedMeta("Neo Store", AppCategory.TOOLS, StudioTheme.CYAN, 509, subtitle = "Community Apps", autoPin = false),
        "app.lawnchair" to CuratedMeta("Lawnchair", AppCategory.TOOLS, StudioTheme.MUTED, 510),
        "com.teslacoilsw.launcher" to CuratedMeta("Nova Launcher", AppCategory.TOOLS, StudioTheme.MUTED, 511),
    )

    // Only these two ride apps can appear. Keep Peloton Home and system services hidden.
    private val pelotonRidePackages = setOf(PKG_PELOTON_ACTIVITY, PKG_PELOTON_APP)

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
        packageName !in pelotonRidePackages && hiddenPrefixes.any { packageName.startsWith(it) }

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

    private val recognizedRideSimPackages = setOf(
        "com.zwift.zwiftgame",
        "com.mywhoosh.whooshgame",
        "com.rouvy.app",
        PKG_OPENPELO_STREAMS,
        PKG_SMARTSPIN2K,
        PKG_QZ,
    )

    /**
     * Resolves which app owns the left Primary Hero card in deterministic priority order:
     *  1. Rider's explicit choice ([preferredHeroPackage]) if installed
     *  2. OpenRide (respecting [preferredOpenRide] variant) if [apiLevel] >= 29 and installed
     *  3. Grupetto (Beta or Standard) if installed
     *  4. A single other recognized ride app (Zwift, MyWhoosh, ROUVY, QZ) if exactly one is installed
     *  5. [HeroResolution.ChoosePrimary] (tapping opens the primary-app picker)
     */
    fun resolveHero(
        preferredHeroPackage: String?,
        preferredOpenRide: OpenRideVariant,
        installed: List<InstalledApp>,
        apiLevel: Int,
    ): HeroResolution {
        val byKey = installed.associateBy { it.launchKey }

        // 1. Explicit rider pin always wins when installed
        if (!preferredHeroPackage.isNullOrBlank()) {
            val pinned = if (isOpenRidePackage(preferredHeroPackage)) {
                resolveInstalledOpenRide(preferredOpenRide, byKey)?.first ?: byKey[preferredHeroPackage]
            } else {
                byKey[preferredHeroPackage]
            }
            if (pinned != null) {
                return buildHeroResult(pinned, isExplicitPin = true)
            }
        }

        // 2. OpenRide on Android 10+ (API 29+)
        if (apiLevel >= 29) {
            resolveInstalledOpenRide(preferredOpenRide, byKey)?.let { (app, _) ->
                return buildHeroResult(app, isExplicitPin = false)
            }
        }

        // 3. Grupetto (works down to API 21)
        val grupetto = byKey[PKG_GRUPETTO_BETA] ?: byKey[PKG_GRUPETTO]
        if (grupetto != null) {
            return buildHeroResult(grupetto, isExplicitPin = false)
        }

        // 4. Single other recognized ride app (don't arbitrarily pick if 2+ are installed)
        val sims = installed.filter { it.packageName in recognizedRideSimPackages }
        if (sims.size == 1) {
            return buildHeroResult(sims.first(), isExplicitPin = false)
        }

        // 5. Ask the rider to pick their go-to app
        return HeroResolution.ChoosePrimary
    }

    private fun resolveInstalledOpenRide(
        preferred: OpenRideVariant,
        byPkg: Map<String, InstalledApp>,
    ): Pair<InstalledApp, OpenRideVariant>? = when {
        preferred == OpenRideVariant.BETA && byPkg[PKG_OPENRIDE_BETA] != null ->
            byPkg[PKG_OPENRIDE_BETA]!! to OpenRideVariant.BETA
        byPkg[PKG_OPENRIDE] != null ->
            byPkg[PKG_OPENRIDE]!! to OpenRideVariant.STANDARD
        byPkg[PKG_OPENRIDE_BETA] != null ->
            byPkg[PKG_OPENRIDE_BETA]!! to OpenRideVariant.BETA
        else -> null
    }

    private fun buildHeroResult(app: InstalledApp, isExplicitPin: Boolean): HeroResolution.Resolved {
        val isOpenRide = isOpenRidePackage(app.packageName)
        val isBeta = app.packageName == PKG_OPENRIDE_BETA
        val isGrupetto = isGrupettoPackage(app.packageName)
        val subtitle = when {
            isOpenRide -> "Guided classes with live ride stats"
            isGrupetto -> "Live ride stats & watch/sensor bridge"
            isExplicitPin -> "Pinned to your main card"
            app.category == AppCategory.RIDE -> "Ready to ride"
            else -> app.subtitle ?: "Your main card"
        }
        val cta = when {
            isOpenRide -> "Take a Class"
            else -> "Open ${app.label}"
        }
        val displayApp = if (isOpenRide) app.copy(label = "OpenRide") else app
        return HeroResolution.Resolved(
            app = displayApp,
            isOpenRideBeta = isBeta,
            isExplicitPin = isExplicitPin,
            subtitle = subtitle,
            ctaLabel = cta,
        )
    }

    fun isOpenRidePackage(packageName: String): Boolean =
        packageName == PKG_OPENRIDE || packageName == PKG_OPENRIDE_BETA

    fun heroExcludedPackages(activeHeroPackage: String?): Set<String> = when {
        activeHeroPackage == null -> emptySet()
        isOpenRidePackage(activeHeroPackage) -> setOf(PKG_OPENRIDE, PKG_OPENRIDE_BETA)
        isGrupettoPackage(activeHeroPackage) -> setOf(PKG_GRUPETTO, PKG_GRUPETTO_BETA)
        else -> setOf(activeHeroPackage)
    }

    /**
     * Picks up to [limit] sensible first-run favorite apps for the right-hand Home shelf
     * (default 3 → clean 2x2 grid with All Apps).
     * Excludes the active Hero app ([heroPackage]), OpenRide when it owns the hero, stock tools, and manual-pin-only apps like Plex.
     */
    fun defaultPinned(
        installed: List<InstalledApp>,
        limit: Int = DEFAULT_PIN_COUNT,
        heroPackage: String? = PKG_OPENRIDE,
    ): List<String> {
        val heroManaged = heroExcludedPackages(heroPackage)
        return installed
            .filter {
                it.launchKey !in heroManaged &&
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
            .map { it.launchKey }
    }

    fun isGrupettoPackage(packageName: String): Boolean =
        packageName == PKG_GRUPETTO || packageName == PKG_GRUPETTO_BETA

    fun isHeroManagedPackage(packageName: String): Boolean =
        packageName == PKG_OPENRIDE || packageName == PKG_OPENRIDE_BETA

    /**
     * Returns installed apps eligible for a right-hand Home shelf slot.
     * Excludes whichever app currently owns the left Hero card ([heroPackage]) and any [excludePackages].
     */
    fun shelfCandidates(
        installed: List<InstalledApp>,
        excludePackages: Set<String> = emptySet(),
        heroPackage: String? = PKG_OPENRIDE,
    ): List<InstalledApp> {
        val heroManaged = heroExcludedPackages(heroPackage)
        return installed
            .filter { it.launchKey !in heroManaged && it.launchKey !in excludePackages }
            .sortedWith(
                compareBy<InstalledApp>(
                    { if (it.category == AppCategory.TOOLS) 1 else 0 },
                    { curated[it.packageName]?.defaultPriority ?: 400 },
                    { it.label.lowercase() },
                ),
            )
    }

    private fun categoryRank(category: AppCategory): Int = when (category) {
        AppCategory.RIDE -> 0
        AppCategory.WATCH -> 1
        AppCategory.LISTEN -> 2
        AppCategory.OTHER -> 3
        AppCategory.TOOLS -> 4
    }

    /**
     * Returns all launchable apps in a stable, category-grouped order for the flat All Apps grid:
     * Ride first, then Watch, Listen, Other, and Tools — preserving fixed spatial muscle memory.
     */
    fun allAppsOrdered(installed: List<InstalledApp>): List<InstalledApp> =
        installed.sortedWith(
            compareBy<InstalledApp>(
                { categoryRank(it.category) },
                { curated[it.packageName]?.defaultPriority ?: 900 },
                { it.label.lowercase() },
                { it.launchKey },
            ),
        )

    /**
     * Returns all launchable apps eligible to be pinned as the Primary Hero app,
     * ordered with Ride apps first, then Watch, Listen, Other, and Tools.
     */
    fun primaryHeroCandidates(installed: List<InstalledApp>): List<InstalledApp> {
        // Collapse OpenRide Standard/Beta into one picker entry (variant is controlled in App Updates)
        val hasStandardOpenRide = installed.any { it.packageName == PKG_OPENRIDE }
        return installed
            .filter { !(hasStandardOpenRide && it.packageName == PKG_OPENRIDE_BETA) }
            .sortedWith(
                compareBy<InstalledApp>(
                    { categoryRank(it.category) },
                    { curated[it.packageName]?.defaultPriority ?: 400 },
                    { it.label.lowercase() },
                    { it.launchKey },
                ),
            )
    }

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

    private val appStorePriority: Map<String, Int> = mapOf(
        "com.aurora.store" to 0,
        PKG_OPENPELO to 1,
        "dev.imranr.obtainium" to 2,
        "dev.imranr.obtainium.fdroid" to 3,
        "com.looker.droidify" to 4,
        "com.machiav3lli.fdroid" to 5,
        "org.fdroid.fdroid" to 6,
    )

    /**
     * Returns installed third-party app stores and GitHub/FOSS updaters in priority order
     * (Aurora Store first, then Obtainium, then F-Droid clients) for the Get Apps handoff.
     */
    fun installedAppStores(installed: List<InstalledApp>): List<InstalledApp> =
        installed
            .filter { it.packageName in appStorePriority }
            .sortedWith(compareBy({ appStorePriority[it.packageName] ?: 999 }, { it.packageName }))
            .distinctBy { it.label.lowercase() }

    /** Plain-English description of what everyday apps live in a given companion store. */
    fun appStoreDescription(packageName: String): String = when (packageName) {
        "com.aurora.store" -> "Find and update everyday apps like Netflix, Spotify, and Prime Video"
        PKG_OPENPELO -> "Power-user Peloton toolbox and extra community apps"
        "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid" ->
            "Keep community apps like SmartTube and Metrolist up to date"
        else -> "Install and update community streaming, music, and utility apps"
    }

    // Each OpenPelo alias is a separate game, even when only one is enabled.
    // Other packages retain a single tile across Launcher and Leanback entries.
    private fun usesActivityLaunchKey(pkg: String): Boolean = pkg == PKG_OPENPELO_STREAMS

    internal fun launchKey(pkg: String, activity: String?): String =
        if (usesActivityLaunchKey(pkg) && activity != null) "$pkg/$activity" else pkg

    fun discoverInstalled(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val byKey = linkedMapOf<String, InstalledApp>()
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
        )
        for (intent in intents) {
            val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            for (ri in resolved) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName ?: continue
                val activity = curated[pkg]?.explicitActivity ?: ai.name
                val key = launchKey(pkg, activity)
                if (isHiddenPackage(pkg) || byKey.containsKey(key)) continue
                if (pkg in pelotonRidePackages) {
                    // The query already respects runtime overrides of a component's manifest default.
                    if (!ai.exported || !ai.applicationInfo.enabled) continue
                    val permission = ai.permission
                    if (permission != null && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) continue
                }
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
                    if (usesActivityLaunchKey(pkg)) ri.loadIcon(pm) else pm.getApplicationIcon(pkg)
                } catch (_: Exception) {
                    null
                }
                val subtitle = curated[pkg]?.subtitle ?: if (category == AppCategory.OTHER) null else category.title
                val flags = ai.applicationInfo.flags
                val isSystemApp = (flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                val versionName = try {
                    pm.getPackageInfo(pkg, 0).versionName?.trim()?.takeIf { it.isNotEmpty() }
                } catch (_: Exception) {
                    null
                }
                byKey[key] = InstalledApp(
                    packageName = pkg,
                    activityName = activity,
                    label = label,
                    category = category,
                    accentColor = accent,
                    icon = icon,
                    subtitle = subtitle,
                    packageSizeBytes = AppUpdateEngine.installedPackageSizeBytes(ai.applicationInfo),
                    isSystemApp = isSystemApp,
                    versionName = versionName,
                )
            }
        }
        return byKey.values.sortedWith(
            compareBy<InstalledApp>({ it.category.ordinal }, { it.label.lowercase() }, { it.launchKey }),
        )
    }

    fun launchIntent(pm: PackageManager, app: InstalledApp): Intent? {
        val pkg = app.packageName
        if (usesActivityLaunchKey(pkg)) {
            // A package launch would silently start the first game for every tile.
            val alias = app.activityName ?: return null
            return Intent.makeMainActivity(ComponentName(pkg, alias)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // Use the checked launcher activity even if the package also has a separate INFO entry.
        val explicit = if (pkg in pelotonRidePackages) app.activityName else curated[pkg]?.explicitActivity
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
