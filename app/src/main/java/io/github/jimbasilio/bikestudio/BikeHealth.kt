package io.github.jimbasilio.bikestudio

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.util.Locale

enum class DiagnosticSeverity(val accent: Int) {
    OK(StudioTheme.GREEN),
    WARNING(StudioTheme.YELLOW),
    ACTION(StudioTheme.RED),
}

enum class DiagnosticAction {
    OPEN_HOME_SETTINGS,
    OPEN_AFFERFREE_INFO,
    OPEN_STORAGE_SETTINGS,
    OPEN_UPDATES,
    OPEN_GET_APPS,
}

data class SetupCheckItem(
    val id: String,
    val severity: DiagnosticSeverity,
    val title: String,
    val detail: String,
    val actionLabel: String? = null,
    val action: DiagnosticAction? = null,
)

enum class RiderGoal(val title: String, val tagline: String) {
    COACHED_CLASSES(
        title = "Classes",
        tagline = "Free coached cycling classes",
    ),
    WATCH_AND_STATS(
        title = "Shows + Stats",
        tagline = "Live stats over Netflix or YouTube",
    ),
    WATCH_OR_ZWIFT(
        title = "Watch / Zwift",
        tagline = "Send bike stats to your watch or Zwift",
    ),
}

data class GoalReadiness(
    val goal: RiderGoal,
    val ready: Boolean,
    val unsupported: Boolean,
    val statusLabel: String,
    val missingAppName: String? = null,
)

enum class StorageLevel(val label: String, val accent: Int) {
    HEALTHY("Healthy", StudioTheme.GREEN),
    LOW("Low storage", StudioTheme.YELLOW),
    CRITICAL("Storage critical", StudioTheme.RED),
}

data class StorageStatus(
    val freeMb: Long,
    val totalMb: Long,
    val level: StorageLevel,
    val availableBytes: Long = freeMb.coerceAtLeast(0L) * AppUpdateEngine.BYTES_PER_MB,
) {
    val usedMb: Long
        get() = (totalMb - freeMb).coerceAtLeast(0L)

    val usedPercent: Int
        get() = if (totalMb > 0L) {
            ((usedMb * 100L) / totalMb).toInt().coerceIn(0, 100)
        } else {
            0
        }

    fun formattedFree(): String = "${BikeHealth.formatMb(freeMb)} free"

    fun formattedUsedShort(): String = BikeHealth.formatCompactMb(usedMb)

    fun formattedTotalShort(): String = BikeHealth.formatCompactMb(totalMb)

    fun formattedTotal(): String = "${formattedTotalShort()} total"
}

enum class GuardState(val badge: String, val headline: String, val detail: String, val accent: Int) {
    PROTECTED(
        "Bike Status",
        "You're all set",
        "Bike Studio is your Home screen and opens whenever your bike wakes up.",
        StudioTheme.GREEN,
    ),
    PARTIAL(
        "Review setup",
        "Peloton sign-in screen may reappear",
        "Bike Studio is your Home screen, but Peloton may ask you to sign in after the screen sleeps.",
        StudioTheme.YELLOW,
    ),
    NEEDS_SETUP(
        "Finish setup",
        "Set Bike Studio as Home",
        "Make Bike Studio your default so pressing Home always brings you back here.",
        StudioTheme.RED,
    ),
}

data class BikeHealthReport(
    val guardState: GuardState,
    val isDefaultHome: Boolean,
    val currentHomePackage: String?,
    val pelotonActivityInstalled: Boolean,
    val pelotonActivityDisabled: Boolean,
    val pelotonPluginDisabled: Boolean,
    val openRideInstalled: Boolean,
    val openRideVersion: String?,
    val openRideBetaInstalled: Boolean,
    val openRideBetaVersion: String?,
    val grupettoInstalled: Boolean,
    val grupettoBetaInstalled: Boolean,
    val afferFreeInstalled: Boolean,
    val afferFreeVersion: String?,
    val storage: StorageStatus,
) {
    val preferredOpenRidePackage: String?
        get() = when {
            openRideInstalled -> AppCatalog.PKG_OPENRIDE
            openRideBetaInstalled -> AppCatalog.PKG_OPENRIDE_BETA
            else -> null
        }

    fun resolvedOpenRide(preferred: OpenRideVariant): Pair<String, OpenRideVariant>? =
        when {
            preferred == OpenRideVariant.BETA && openRideBetaInstalled ->
                AppCatalog.PKG_OPENRIDE_BETA to OpenRideVariant.BETA
            openRideInstalled ->
                AppCatalog.PKG_OPENRIDE to OpenRideVariant.STANDARD
            openRideBetaInstalled ->
                AppCatalog.PKG_OPENRIDE_BETA to OpenRideVariant.BETA
            else -> null
        }

    val preferredGrupettoPackage: String?
        get() = when {
            grupettoBetaInstalled -> AppCatalog.PKG_GRUPETTO_BETA
            grupettoInstalled -> AppCatalog.PKG_GRUPETTO
            else -> null
        }

    val grupettoLabel: String
        get() = if (grupettoBetaInstalled) "Grupetto Beta" else "Grupetto"
}

object BikeHealth {
    fun evaluateState(
        isDefaultHome: Boolean,
        pelotonActivityInstalled: Boolean,
        pelotonActivityDisabled: Boolean,
    ): GuardState {
        if (!isDefaultHome) return GuardState.NEEDS_SETUP
        if (!pelotonActivityInstalled || pelotonActivityDisabled) return GuardState.PROTECTED
        return GuardState.PARTIAL
    }

    const val STORAGE_CRITICAL_MB = 500L
    const val STORAGE_LOW_MB = 600L
    const val STORAGE_RECOVERY_MB = 650L

    fun formatMb(mb: Long): String = String.format(Locale.US, "%,d MB", mb.coerceAtLeast(0L))

    fun formatCompactMb(mb: Long): String {
        val safe = mb.coerceAtLeast(0L)
        return if (safe >= 1024L) {
            String.format(Locale.US, "%.1f GB", safe / 1024.0)
        } else {
            formatMb(safe)
        }
    }

    /**
     * Pure read-only Setup Check. Never mutates apps or settings; separates diagnosis
     * from explicit user-authorized actions.
     */
    fun checkSetup(
        report: BikeHealthReport,
        apiLevel: Int = Build.VERSION.SDK_INT,
    ): List<SetupCheckItem> {
        val findings = mutableListOf<SetupCheckItem>()

        if (!report.isDefaultHome) {
            findings.add(
                SetupCheckItem(
                    id = "default_home",
                    severity = DiagnosticSeverity.ACTION,
                    title = "Peloton Home is back",
                    detail = "Set Bike Studio as your home screen again.",
                    actionLabel = "Set as Home",
                    action = DiagnosticAction.OPEN_HOME_SETTINGS,
                ),
            )
        } else if (report.pelotonActivityInstalled && !report.pelotonActivityDisabled) {
            findings.add(
                SetupCheckItem(
                    id = "peloton_wake",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Peloton sign-in may reappear",
                    detail = "Your rides still work — needs a quick one-time fix from a computer.",
                ),
            )
        }

        val hasOpenRide = report.openRideInstalled || report.openRideBetaInstalled
        val hasGrupetto = report.grupettoInstalled || report.grupettoBetaInstalled
        val openRideVer = report.openRideVersion ?: report.openRideBetaVersion
        val openRideNeedsBridgeWithGrupetto = hasOpenRide &&
            hasGrupetto &&
            (openRideVer.isNullOrBlank() || AppUpdateEngine.compareVersions(openRideVer, "1.5.1") < 0)

        if (hasOpenRide && hasGrupetto && report.afferFreeInstalled) {
            findings.add(
                SetupCheckItem(
                    id = "sensor_sharing_ready",
                    severity = DiagnosticSeverity.OK,
                    title = "Shared bike sensors ready",
                    detail = "If your numbers drop out, restart both riding apps.",
                ),
            )
        } else if (openRideNeedsBridgeWithGrupetto && !report.afferFreeInstalled) {
            findings.add(
                SetupCheckItem(
                    id = "sensor_sharing_needed",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Sharing the bike sensor",
                    detail = "Stats dropping out? Install AfferFree so OpenRide and Grupetto share sensors.",
                    actionLabel = "Open App Updates",
                    action = DiagnosticAction.OPEN_UPDATES,
                ),
            )
        }

        if (!hasOpenRide && !hasGrupetto) {
            findings.add(
                SetupCheckItem(
                    id = "no_riding_app",
                    severity = DiagnosticSeverity.ACTION,
                    title = "Add a riding app",
                    detail = "Open Get Apps to install OpenRide or Grupetto.",
                    actionLabel = "Open Get Apps",
                    action = DiagnosticAction.OPEN_GET_APPS,
                ),
            )
        }

        if (apiLevel < 29 && !hasOpenRide) {
            findings.add(
                SetupCheckItem(
                    id = "legacy_android_openride",
                    severity = DiagnosticSeverity.OK,
                    title = "Older Android tablet",
                    detail = "This tablet runs Android ${androidVersionLabel(apiLevel)} — Grupetto works great here.",
                ),
            )
        }

        if (report.storage.level == StorageLevel.CRITICAL || report.storage.level == StorageLevel.LOW) {
            findings.add(
                SetupCheckItem(
                    id = "low_storage",
                    severity = if (report.storage.level == StorageLevel.CRITICAL) DiagnosticSeverity.ACTION else DiagnosticSeverity.WARNING,
                    title = "Low storage (${report.storage.formattedFree()})",
                    detail = "Remove unused apps to free up space for updates.",
                    actionLabel = "Open Storage",
                    action = DiagnosticAction.OPEN_STORAGE_SETTINGS,
                ),
            )
        }

        if (findings.isEmpty()) {
            findings.add(
                SetupCheckItem(
                    id = "setup_clean",
                    severity = DiagnosticSeverity.OK,
                    title = "You're good to go",
                    detail = "Your riding setup looks good.",
                ),
            )
        }
        return findings
    }

    fun evaluateGoal(
        goal: RiderGoal,
        report: BikeHealthReport,
        apiLevel: Int = Build.VERSION.SDK_INT,
    ): GoalReadiness {
        val hasOpenRide = report.openRideInstalled || report.openRideBetaInstalled
        val hasGrupetto = report.grupettoInstalled || report.grupettoBetaInstalled
        return when (goal) {
            RiderGoal.COACHED_CLASSES -> when {
                hasOpenRide -> GoalReadiness(goal, ready = true, unsupported = false, statusLabel = "Ready for classes")
                apiLevel < 29 -> GoalReadiness(goal, ready = false, unsupported = true, statusLabel = "Needs Android 10+")
                else -> GoalReadiness(goal, ready = false, unsupported = false, statusLabel = "Install OpenRide", missingAppName = "OpenRide")
            }
            RiderGoal.WATCH_AND_STATS -> when {
                hasGrupetto || openRideFloatsStats(report) ->
                    GoalReadiness(goal, ready = true, unsupported = false, statusLabel = "Ready to watch and ride")
                hasOpenRide -> GoalReadiness(goal, ready = false, unsupported = false, statusLabel = "Update OpenRide", missingAppName = "OpenRide")
                // OpenRide needs Android 10+, so Grupetto covers older tablets.
                apiLevel < 29 -> GoalReadiness(goal, ready = false, unsupported = false, statusLabel = "Install Grupetto", missingAppName = "Grupetto")
                else -> GoalReadiness(goal, ready = false, unsupported = false, statusLabel = "Install OpenRide", missingAppName = "OpenRide")
            }
            RiderGoal.WATCH_OR_ZWIFT -> if (hasGrupetto) {
                GoalReadiness(goal, ready = true, unsupported = false, statusLabel = "Ready to connect")
            } else {
                GoalReadiness(goal, ready = false, unsupported = false, statusLabel = "Install Grupetto", missingAppName = "Grupetto")
            }
        }
    }

    /** OpenRide can float live stats over other apps since 1.4.0. */
    private fun openRideFloatsStats(report: BikeHealthReport): Boolean =
        (report.openRideInstalled && AppUpdateEngine.compareVersions(report.openRideVersion, "1.4.0") >= 0) ||
            (report.openRideBetaInstalled && AppUpdateEngine.compareVersions(report.openRideBetaVersion, "1.4.0") >= 0)

    private fun androidVersionLabel(apiLevel: Int): String = when {
        apiLevel >= 33 -> "13+"
        apiLevel == 31 || apiLevel == 32 -> "12"
        apiLevel == 30 -> "11"
        apiLevel == 29 -> "10"
        apiLevel == 28 -> "9"
        apiLevel >= 26 -> "8"
        else -> "7"
    }

    fun evaluateStorage(freeMb: Long, wasLow: Boolean): Pair<StorageLevel, Boolean> {
        return when {
            freeMb < STORAGE_CRITICAL_MB -> StorageLevel.CRITICAL to true
            freeMb < STORAGE_LOW_MB -> StorageLevel.LOW to true
            wasLow && freeMb < STORAGE_RECOVERY_MB -> StorageLevel.LOW to true
            else -> StorageLevel.HEALTHY to false
        }
    }

    fun availableDataBytes(): Long = try {
        StatFs(Environment.getDataDirectory().path).availableBytes
    } catch (_: Exception) {
        -1L
    }

    fun inspectStorage(prefs: StudioPreferences? = null): StorageStatus {
        return try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val availBytes = stat.availableBytes.coerceAtLeast(0L)
            val freeMb = availBytes / AppUpdateEngine.BYTES_PER_MB
            val totalMb = stat.totalBytes / AppUpdateEngine.BYTES_PER_MB
            val (level, latched) = evaluateStorage(freeMb, prefs?.lowStorageLatched ?: false)
            prefs?.lowStorageLatched = latched
            StorageStatus(freeMb = freeMb, totalMb = totalMb, level = level, availableBytes = availBytes)
        } catch (_: Exception) {
            StorageStatus(freeMb = 0L, totalMb = 0L, level = StorageLevel.HEALTHY, availableBytes = 0L)
        }
    }

    fun inspect(context: Context, prefs: StudioPreferences? = null): BikeHealthReport {
        val pm = context.packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val homePkg = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val isHome = homePkg == context.packageName

        val pelotonInfo = getAppInfo(pm, AppCatalog.PKG_PELOTON_ACTIVITY)
        val pelotonInstalled = pelotonInfo != null
        val pelotonDisabled = pelotonInfo != null && !pelotonInfo.enabled

        val pluginInfo = getAppInfo(pm, AppCatalog.PKG_PELOTON_PLUGIN_UI)
        val pluginDisabled = pluginInfo != null && !pluginInfo.enabled

        val openRideVer = getVersionName(pm, AppCatalog.PKG_OPENRIDE)
        val openRideBetaVer = getVersionName(pm, AppCatalog.PKG_OPENRIDE_BETA)
        val afferFreeVersion = getVersionName(pm, AppCatalog.PKG_AFFERFREE)

        return BikeHealthReport(
            guardState = evaluateState(isHome, pelotonInstalled, pelotonDisabled),
            isDefaultHome = isHome,
            currentHomePackage = homePkg,
            pelotonActivityInstalled = pelotonInstalled,
            pelotonActivityDisabled = pelotonDisabled,
            pelotonPluginDisabled = pluginDisabled,
            openRideInstalled = openRideVer != null,
            openRideVersion = openRideVer,
            openRideBetaInstalled = openRideBetaVer != null,
            openRideBetaVersion = openRideBetaVer,
            grupettoInstalled = isInstalled(pm, AppCatalog.PKG_GRUPETTO),
            grupettoBetaInstalled = isInstalled(pm, AppCatalog.PKG_GRUPETTO_BETA),
            afferFreeInstalled = afferFreeVersion != null,
            afferFreeVersion = afferFreeVersion,
            storage = inspectStorage(prefs),
        )
    }

    /**
     * Picks the single highest-severity status to surface on the top-bar Bike Status pill so
     * critical storage or missing ride apps are never hidden behind a softer setup warning.
     */
    fun topBarStatus(report: BikeHealthReport): Pair<String, Int> {
        val hasRideApp = report.openRideInstalled ||
            report.openRideBetaInstalled ||
            report.grupettoInstalled ||
            report.grupettoBetaInstalled
        return when {
            report.storage.level == StorageLevel.CRITICAL ->
                "Storage critical  ·  ${report.storage.formattedFree()}" to StudioTheme.RED
            report.guardState == GuardState.NEEDS_SETUP ->
                report.guardState.badge to report.guardState.accent
            !hasRideApp ->
                "Add a riding app" to StudioTheme.YELLOW
            report.storage.level == StorageLevel.LOW ->
                "Low storage  ·  ${report.storage.formattedFree()}" to StudioTheme.YELLOW
            report.guardState == GuardState.PARTIAL ->
                report.guardState.badge to report.guardState.accent
            else ->
                report.guardState.badge to report.guardState.accent
        }
    }

    /** Plain-English display name for the active Home screen package (avoids raw package IDs). */
    fun friendlyHomeLabel(isDefaultHome: Boolean, currentHomePackage: String?, resolvedAppLabel: String? = null): String {
        if (isDefaultHome) return "Bike Studio"
        val pkg = currentHomePackage?.trim().orEmpty()
        if (pkg.isEmpty()) return "Not set"
        return when {
            pkg == AppCatalog.PKG_PELOTON_LAUNCHER || pkg == AppCatalog.PKG_PELOTON_ACTIVITY || pkg.startsWith("com.peloton.") ->
                "Peloton"
            !resolvedAppLabel.isNullOrBlank() -> resolvedAppLabel
            else -> "Another launcher"
        }
    }

    private fun getVersionName(pm: PackageManager, pkg: String): String? =
        try {
            pm.getPackageInfo(pkg, 0).versionName?.trim().orEmpty()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    private fun getAppInfo(pm: PackageManager, pkg: String) =
        try {
            pm.getApplicationInfo(pkg, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    private fun isInstalled(pm: PackageManager, pkg: String): Boolean =
        try {
            pm.getPackageInfo(pkg, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
}
