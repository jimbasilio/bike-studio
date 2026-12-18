package io.github.jimbasilio.bikestudio

import android.content.Context

enum class RideMode(val id: String, val label: String, val summary: String) {
    FULL_STUDIO(
        "full_studio",
        "OpenRide + Grupetto  ·  Recommended",
        "Take guided classes and see ride stats over any app. Connect your watch with Grupetto.",
    ),
    OPENRIDE_ONLY(
        "openride_only",
        "OpenRide Only",
        "Take guided classes with built-in stats — nothing extra running.",
    ),
    ADVANCED(
        "advanced",
        "Early Access",
        "Show test versions of ride apps on Home alongside Grupetto.",
    );

    companion object {
        fun fromId(raw: String?): RideMode = values().firstOrNull { it.id == raw } ?: FULL_STUDIO
    }
}

class StudioPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var rideMode: RideMode
        get() = RideMode.fromId(prefs.getString(KEY_RIDE_MODE, null))
        set(value) = prefs.edit().putString(KEY_RIDE_MODE, value.id).apply()

    var onboardingComplete: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_DONE, value).apply()

    var includePrereleases: Boolean
        get() = prefs.getBoolean(KEY_INCLUDE_PRERELEASES, false)
        set(value) = prefs.edit().putBoolean(KEY_INCLUDE_PRERELEASES, value).apply()

    var lastUpdateCheckMs: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, value).apply()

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

    fun hasCustomPins(): Boolean = prefs.contains(KEY_PINNED_APPS)

    fun pinnedPackages(): List<String> {
        val raw = prefs.getString(KEY_PINNED_APPS, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun setPinnedPackages(packages: List<String>) {
        val cleaned = packages.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_PINS)
        prefs.edit().putString(KEY_PINNED_APPS, cleaned.joinToString(",")).apply()
    }

    fun clearCustomPins() {
        prefs.edit().remove(KEY_PINNED_APPS).apply()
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

    companion object {
        const val MAX_PINS = 5
        private const val PREFS_NAME = "bike_studio_v2"
        private const val KEY_RIDE_MODE = "ride_mode"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_PINNED_APPS = "pinned_packages"
        private const val KEY_LAST_START_MS = "last_start_ms"
        private const val KEY_LAST_START_OK = "last_start_ok"
        private const val KEY_CRASH_STREAK = "crash_streak"
        private const val KEY_INCLUDE_PRERELEASES = "include_prereleases"
        private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
        private const val KEY_LOW_STORAGE_LATCHED = "low_storage_latched"
    }
}
