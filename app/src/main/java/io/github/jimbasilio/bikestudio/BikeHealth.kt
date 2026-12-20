package io.github.jimbasilio.bikestudio

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Environment
import android.os.StatFs
import java.util.Locale

enum class StorageLevel(val label: String, val accent: Int) {
    HEALTHY("Healthy", StudioTheme.GREEN),
    LOW("Low storage", StudioTheme.YELLOW),
    CRITICAL("Storage critical", StudioTheme.RED),
}

data class StorageStatus(
    val freeMb: Long,
    val totalMb: Long,
    val level: StorageLevel,
) {
    val usedPercent: Int
        get() = if (totalMb > 0L) {
            (((totalMb - freeMb).coerceAtLeast(0L) * 100L) / totalMb).toInt().coerceIn(0, 100)
        } else {
            0
        }

    fun formattedFree(): String = "$freeMb MB free"

    fun formattedTotal(): String = if (totalMb >= 1024L) {
        String.format(Locale.US, "%.1f GB total", totalMb / 1024.0)
    } else {
        "$totalMb MB total"
    }
}

enum class GuardState(val badge: String, val headline: String, val detail: String, val accent: Int) {
    PROTECTED(
        "●  Bike Status",
        "You're all set",
        "Bike Studio is your Home screen and opens whenever your bike wakes up.",
        StudioTheme.GREEN,
    ),
    PARTIAL(
        "●  Review setup",
        "Peloton sign-in screen may reappear",
        "Bike Studio is your Home screen, but Peloton may ask you to sign in after the screen sleeps.",
        StudioTheme.YELLOW,
    ),
    NEEDS_SETUP(
        "●  Finish setup",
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

    const val STORAGE_CRITICAL_MB = 400L
    const val STORAGE_LOW_MB = 450L
    const val STORAGE_RECOVERY_MB = 500L

    fun evaluateStorage(freeMb: Long, wasLow: Boolean): Pair<StorageLevel, Boolean> {
        return when {
            freeMb < STORAGE_CRITICAL_MB -> StorageLevel.CRITICAL to true
            freeMb < STORAGE_LOW_MB -> StorageLevel.LOW to true
            wasLow && freeMb < STORAGE_RECOVERY_MB -> StorageLevel.LOW to true
            else -> StorageLevel.HEALTHY to false
        }
    }

    fun inspectStorage(prefs: StudioPreferences? = null): StorageStatus {
        return try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val freeMb = stat.availableBytes / (1024L * 1024L)
            val totalMb = stat.totalBytes / (1024L * 1024L)
            val (level, latched) = evaluateStorage(freeMb, prefs?.lowStorageLatched ?: false)
            prefs?.lowStorageLatched = latched
            StorageStatus(freeMb = freeMb, totalMb = totalMb, level = level)
        } catch (_: Exception) {
            StorageStatus(freeMb = 0L, totalMb = 0L, level = StorageLevel.HEALTHY)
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
