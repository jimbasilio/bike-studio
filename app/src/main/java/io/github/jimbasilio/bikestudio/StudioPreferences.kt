package io.github.jimbasilio.bikestudio

import android.content.Context
import android.content.pm.PackageManager

enum class OpenRideVariant(val id: String) {
    STANDARD("standard"),
    BETA("beta");

    companion object {
        fun fromId(raw: String?): OpenRideVariant = values().firstOrNull { it.id == raw } ?: STANDARD
    }
}

enum class TelemetryConsent(val id: String) {
    UNASKED("unasked"),
    GRANTED("granted"),
    DECLINED("declined");

    companion object {
        fun fromId(raw: String?): TelemetryConsent = entries.firstOrNull { it.id == raw } ?: UNASKED
    }
}

enum class HomeLayout(val id: String, val rows: Int, val capacity: Int, val label: String) {
    THREE_APPS("three_apps", rows = 2, capacity = 3, label = "3 apps"),
    FIVE_APPS("five_apps", rows = 3, capacity = 5, label = "5 apps");

    companion object {
        fun fromId(raw: String?): HomeLayout = values().firstOrNull { it.id == raw } ?: THREE_APPS
    }
}

/**
 * Explicit fixed-slot Home shelf configuration: [layout] picks 2x2 (3 apps + All Apps) or
 * 2x3 (5 apps + All Apps), and [slots] always holds 5 fixed positions (`null` = empty slot)
 * so adding or removing an app never unexpectedly reflows neighboring tiles.
 */
data class HomeConfig(
    val layout: HomeLayout,
    val slots: List<String?>,
) {
    init {
        require(slots.size == StudioPreferences.MAX_PINS) {
            "HomeConfig must always contain exactly ${StudioPreferences.MAX_PINS} slots"
        }
    }

    fun visibleSlots(): List<String?> = slots.take(layout.capacity)

    fun withSlot(index: Int, packageName: String?): HomeConfig {
        if (index !in 0 until StudioPreferences.MAX_PINS) return this
        val next = slots.toMutableList()
        if (packageName != null) {
            for (i in next.indices) {
                if (next[i] == packageName) next[i] = null
            }
        }
        next[index] = packageName
        return copy(slots = next)
    }

    /**
     * Places [packageName] into [index]. If [packageName] is already in another slot,
     * swaps the two slots instead of leaving a hole.
     */
    fun assignSlot(index: Int, packageName: String?): HomeConfig {
        if (index !in 0 until StudioPreferences.MAX_PINS) return this
        if (packageName == null) return withSlot(index, null)
        val existingIdx = slots.indexOf(packageName)
        if (existingIdx == index) return this
        val next = slots.toMutableList()
        if (existingIdx >= 0) {
            val displaced = next[index]
            next[index] = packageName
            next[existingIdx] = displaced
        } else {
            next[index] = packageName
        }
        return copy(slots = next)
    }

    fun swapSlots(a: Int, b: Int): HomeConfig {
        if (a !in 0 until StudioPreferences.MAX_PINS || b !in 0 until StudioPreferences.MAX_PINS || a == b) return this
        val next = slots.toMutableList()
        val tmp = next[a]
        next[a] = next[b]
        next[b] = tmp
        return copy(slots = next)
    }

    fun sanitized(installedPackages: Set<String>): HomeConfig =
        copy(slots = slots.map { pkg -> pkg?.takeIf { it in installedPackages } })

    companion object {
        fun fromOrdered(packages: List<String>, layout: HomeLayout? = null): HomeConfig {
            val cleaned = packages.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(StudioPreferences.MAX_PINS)
            val resolvedLayout = layout ?: if (cleaned.size > HomeLayout.THREE_APPS.capacity) {
                HomeLayout.FIVE_APPS
            } else {
                HomeLayout.THREE_APPS
            }
            val padded = List(StudioPreferences.MAX_PINS) { idx -> cleaned.getOrNull(idx) }
            return HomeConfig(layout = resolvedLayout, slots = padded)
        }
    }
}

class StudioPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    internal var homeAppearance: HomeAppearance
        get() = HomeAppearance(
            wallpaper = HomeWallpaper.fromId(prefs.getString(KEY_HOME_WALLPAPER, null)),
            glassOverride = if (prefs.contains(KEY_HOME_GLASS)) prefs.getBoolean(KEY_HOME_GLASS, false) else null,
            flywheel = prefs.getBoolean(KEY_HOME_FLYWHEEL, true),
        )
        set(value) {
            val edit = prefs.edit()
                .putString(KEY_HOME_WALLPAPER, value.wallpaper.id)
                .putBoolean(KEY_HOME_FLYWHEEL, value.flywheel)
            if (value.glassOverride == null) edit.remove(KEY_HOME_GLASS)
            else edit.putBoolean(KEY_HOME_GLASS, value.glassOverride)
            edit.apply()
        }

    var preferredMusicPackage: String?
        get() = prefs.getString("preferred_music_package", null)
        set(value) = prefs.edit().putString("preferred_music_package", value).apply()

    /** Set after the first music app choice; the setup offer then shows once, on the next return Home. */
    var musicSetupOffer: String?
        get() = prefs.getString("music_setup_offer", null)
        set(value) = prefs.edit().putString("music_setup_offer", value).apply()

    /** The music app a rider set out to install, kept until they open it so Home can pick up from there. */
    var musicSetupTarget: String?
        get() = prefs.getString("music_setup_target", null)
        set(value) = prefs.edit().putString("music_setup_target", value).apply()

    var auroraGuideShown: Boolean
        get() = prefs.getBoolean("aurora_guide_shown", false)
        set(value) = prefs.edit().putBoolean("aurora_guide_shown", value).apply()

    var lastMusicSource: String?
        get() = prefs.getString("last_music_source", null)
        set(value) = prefs.edit().putString("last_music_source", value).apply()

    var preferredOpenRide: OpenRideVariant
        get() = OpenRideVariant.fromId(prefs.getString(KEY_PREFERRED_OPENRIDE, null))
        set(value) = prefs.edit().putString(KEY_PREFERRED_OPENRIDE, value.id).apply()

    /** Explicit primary hero launch key (`null` = Automatic resolution). */
    var primaryHeroPackage: String?
        get() = prefs.getString(KEY_PRIMARY_HERO_PACKAGE, null)?.trim()?.takeIf { it.isNotEmpty() }
        set(value) {
            val cleaned = value?.trim()?.takeIf { it.isNotEmpty() }
            if (cleaned == null) {
                prefs.edit().remove(KEY_PRIMARY_HERO_PACKAGE).apply()
            } else {
                prefs.edit().putString(KEY_PRIMARY_HERO_PACKAGE, cleaned).apply()
            }
        }

    var onboardingComplete: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_DONE, value).apply()

    var lastUpdateCheckMs: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, value).apply()

    var lastCatalogFetchMs: Long
        get() = prefs.getLong(KEY_LAST_CATALOG_FETCH_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CATALOG_FETCH_MS, value).apply()

    val cachedCatalogEtag: String?
        get() = prefs.getString(KEY_CATALOG_ETAG, null)

    val cachedCatalogJson: String?
        get() = prefs.getString(KEY_CATALOG_JSON, null)

    fun saveCatalogCache(etag: String?, json: String, nowMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_CATALOG_ETAG, etag)
            .putString(KEY_CATALOG_JSON, json)
            .putLong(KEY_LAST_CATALOG_FETCH_MS, nowMs)
            .apply()
    }

    fun isDisclaimerAccepted(appId: String): Boolean =
        prefs.getBoolean("disclaimer_ack_$appId", false)

    fun markDisclaimerAccepted(appId: String) {
        prefs.edit().putBoolean("disclaimer_ack_$appId", true).apply()
    }

    var includeBetaUpdates: Boolean
        get() = prefs.getBoolean(KEY_INCLUDE_BETA_UPDATES, false)
        set(value) = prefs.edit().putBoolean(KEY_INCLUDE_BETA_UPDATES, value).apply()

    var telemetryConsent: TelemetryConsent
        get() = TelemetryConsent.fromId(prefs.getString(KEY_TELEMETRY_CONSENT, null))
        set(value) = prefs.edit().putString(KEY_TELEMETRY_CONSENT, value.id).apply()

    val telemetryEnabled: Boolean
        get() = telemetryConsent == TelemetryConsent.GRANTED

    var lowStorageLatched: Boolean
        get() = prefs.getBoolean(KEY_LOW_STORAGE_LATCHED, false)
        set(value) = prefs.edit().putBoolean(KEY_LOW_STORAGE_LATCHED, value).apply()

    fun cachedEtag(repo: String): String? = prefs.getString("etag_$repo", null)

    fun cachedReleasesJson(repo: String): String? = prefs.getString("releases_$repo", null)

    fun saveReleasesCache(repo: String, etag: String?, json: String) {
        prefs.edit()
            .putString("etag_$repo", etag)
            .putString("releases_$repo", json)
            .apply()
    }

    fun hasCustomHomeConfig(): Boolean = prefs.contains(KEY_HOME_SLOTS) || prefs.contains(KEY_PINNED_APPS)

    /** Upgrade a package-only pin to the game the old package launch actually opened. */
    fun migrateStreamPins(installed: List<InstalledApp>, pm: PackageManager) {
        val pkg = AppCatalog.PKG_OPENPELO_STREAMS
        if (installed.none { it.packageName == pkg }) return
        val config = loadHomeConfig(emptyList())
        val wasHero = primaryHeroPackage == pkg
        val slot = config.slots.indexOf(pkg)
        if (!wasHero && slot < 0) return

        val activity = pm.getLaunchIntentForPackage(pkg)?.component?.className
            ?: pm.getLeanbackLaunchIntentForPackage(pkg)?.component?.className
        val migratedKey = resolveMigratedStreamKey(pkg, installed, activity) ?: return
        if (wasHero) primaryHeroPackage = migratedKey
        if (slot >= 0) saveHomeConfig(config.withSlot(slot, migratedKey))
    }

    fun loadHomeConfig(defaultPackages: List<String>): HomeConfig {
        val rawSlots = prefs.getString(KEY_HOME_SLOTS, null)
        if (rawSlots != null) {
            val parts = rawSlots.split("|", limit = MAX_PINS)
            val slots = List(MAX_PINS) { idx ->
                parts.getOrNull(idx)?.trim()?.takeIf { it.isNotEmpty() }
            }
            val layout = HomeLayout.fromId(prefs.getString(KEY_HOME_LAYOUT, null))
            return HomeConfig(layout = layout, slots = slots)
        }
        // One-time seamless migration from legacy ordered pinned_packages
        if (prefs.contains(KEY_PINNED_APPS)) {
            return HomeConfig.fromOrdered(pinnedPackages())
        }
        return HomeConfig.fromOrdered(defaultPackages, HomeLayout.THREE_APPS)
    }

    fun saveHomeConfig(config: HomeConfig) {
        val encoded = config.slots.joinToString("|") { it.orEmpty() }
        prefs.edit()
            .putString(KEY_HOME_LAYOUT, config.layout.id)
            .putString(KEY_HOME_SLOTS, encoded)
            .remove(KEY_PINNED_APPS)
            .apply()
    }

    fun clearCustomHomeConfig() {
        prefs.edit()
            .remove(KEY_HOME_LAYOUT)
            .remove(KEY_HOME_SLOTS)
            .remove(KEY_PINNED_APPS)
            .apply()
    }

    fun hasCustomPins(): Boolean = prefs.contains(KEY_PINNED_APPS)

    fun pinnedPackages(): List<String> {
        val raw = prefs.getString(KEY_PINNED_APPS, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    /** Crash-loop guard: records recent launch timestamps; 2 crashes within 15s triggers safe mode. */
    fun recordLaunchAndCheckSafeMode(nowMs: Long = System.currentTimeMillis()): Boolean {
        val lastFail = prefs.getLong(KEY_LAST_START_MS, 0L)
        val completed = prefs.getBoolean(KEY_LAST_START_OK, true)
        val streak = if (!completed && nowMs - lastFail in 1..15_000L) {
            prefs.getInt(KEY_CRASH_STREAK, 0) + 1
        } else {
            0
        }
        prefs.edit()
            .putLong(KEY_LAST_START_MS, nowMs)
            .putBoolean(KEY_LAST_START_OK, false)
            .putInt(KEY_CRASH_STREAK, streak)
            .apply()
        return streak >= 2
    }

    fun markLaunchHealthy() {
        prefs.edit()
            .putBoolean(KEY_LAST_START_OK, true)
            .putInt(KEY_CRASH_STREAK, 0)
            .apply()
    }

    val pendingSelfUpdateNonce: String?
        get() = prefs.getString(KEY_PENDING_SELF_UPDATE_NONCE, null)

    val pendingSelfUpdateSessionId: Int
        get() = prefs.getInt(KEY_PENDING_SELF_UPDATE_SESSION, -1)

    val pendingSelfUpdateVersion: String?
        get() = prefs.getString(KEY_PENDING_SELF_UPDATE_VERSION, null)

    val pendingSelfUpdateTimestampMs: Long
        get() = prefs.getLong(KEY_PENDING_SELF_UPDATE_TS, 0L)

    /** Uses synchronous commit() so metadata survives SIGKILL during a self-update. */
    fun savePendingSelfUpdate(
        nonce: String,
        sessionId: Int,
        version: String? = null,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        prefs.edit()
            .putString(KEY_PENDING_SELF_UPDATE_NONCE, nonce)
            .putInt(KEY_PENDING_SELF_UPDATE_SESSION, sessionId)
            .putString(KEY_PENDING_SELF_UPDATE_VERSION, version)
            .putLong(KEY_PENDING_SELF_UPDATE_TS, timestampMs)
            .commit()
    }

    /** Records completed self-update version and clears pending state synchronously. */
    fun markSelfUpdateCompleted(version: String?) {
        prefs.edit()
            .remove(KEY_PENDING_SELF_UPDATE_NONCE)
            .remove(KEY_PENDING_SELF_UPDATE_SESSION)
            .remove(KEY_PENDING_SELF_UPDATE_VERSION)
            .remove(KEY_PENDING_SELF_UPDATE_TS)
            .putString(KEY_COMPLETED_SELF_UPDATE_VERSION, version.orEmpty())
            .commit()
    }

    fun consumeCompletedSelfUpdateVersion(): String? {
        if (!prefs.contains(KEY_COMPLETED_SELF_UPDATE_VERSION)) return null
        val version = prefs.getString(KEY_COMPLETED_SELF_UPDATE_VERSION, "")
        prefs.edit().remove(KEY_COMPLETED_SELF_UPDATE_VERSION).apply()
        return version
    }

    fun clearPendingSelfUpdate() {
        prefs.edit()
            .remove(KEY_PENDING_SELF_UPDATE_NONCE)
            .remove(KEY_PENDING_SELF_UPDATE_SESSION)
            .remove(KEY_PENDING_SELF_UPDATE_VERSION)
            .remove(KEY_PENDING_SELF_UPDATE_TS)
            .apply()
    }

    companion object {
        const val MAX_PINS = 5
        private const val PREFS_NAME = "bike_studio_v2"
        private const val KEY_PREFERRED_OPENRIDE = "preferred_openride"
        private const val KEY_PRIMARY_HERO_PACKAGE = "primary_hero_package"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_HOME_LAYOUT = "home_layout"
        private const val KEY_HOME_WALLPAPER = "home_wallpaper"
        private const val KEY_HOME_GLASS = "home_glass"
        private const val KEY_HOME_FLYWHEEL = "home_flywheel"
        private const val KEY_HOME_SLOTS = "home_slots"
        private const val KEY_PINNED_APPS = "pinned_packages"
        private const val KEY_LAST_START_MS = "last_start_ms"
        private const val KEY_LAST_START_OK = "last_start_ok"
        private const val KEY_CRASH_STREAK = "crash_streak"
        private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
        private const val KEY_LAST_CATALOG_FETCH_MS = "last_catalog_fetch_ms"
        private const val KEY_CATALOG_ETAG = "catalog_etag"
        private const val KEY_CATALOG_JSON = "catalog_json"
        private const val KEY_INCLUDE_BETA_UPDATES = "include_beta_updates"
        private const val KEY_TELEMETRY_CONSENT = "telemetry_consent"
        private const val KEY_LOW_STORAGE_LATCHED = "low_storage_latched"
        private const val KEY_PENDING_SELF_UPDATE_NONCE = "pending_self_update_nonce"
        private const val KEY_PENDING_SELF_UPDATE_SESSION = "pending_self_update_session"
        private const val KEY_PENDING_SELF_UPDATE_VERSION = "pending_self_update_version"
        private const val KEY_PENDING_SELF_UPDATE_TS = "pending_self_update_ts"
        private const val KEY_COMPLETED_SELF_UPDATE_VERSION = "completed_self_update_version"

        /**
         * Resolves the stream [InstalledApp.launchKey] to replace a legacy package-only pin.
         * Requires an exact match against [launchActivity] (the game the previous package launch
         * actually opened); returns `null` on a transient mismatch so the stored pin is kept
         * untouched for retry rather than overwritten with a guess.
         */
        internal fun resolveMigratedStreamKey(
            pkg: String,
            installed: List<InstalledApp>,
            launchActivity: String?,
        ): String? {
            if (launchActivity.isNullOrBlank()) return null
            val expectedKey = AppCatalog.launchKey(pkg, launchActivity)
            return installed.firstOrNull { it.packageName == pkg && it.launchKey == expectedKey }?.launchKey
        }
    }
}
