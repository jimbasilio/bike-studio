package io.github.jimbasilio.bikestudio

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Rider-facing copy for the one-time usage-metrics prompt, the Bike Status toggle, and the
 * "What's collected" sheet. Kept separate so unit tests can guard wording and glyphs.
 */
object TelemetryCopy {
    const val PROMPT_TITLE = "Share usage metrics?"
    const val PROMPT_BODY =
        "Anonymous usage metrics help improve Bike Studio — like which Peloton tablet models, " +
            "Android versions, and home screen features people actually use. Nothing personal is " +
            "collected (no accounts, Bluetooth names, songs, or non-catalog apps). Sharing is off " +
            "until you agree, and you can change your mind anytime in Bike Status."
    const val WHATS_COLLECTED = "What's collected"
    const val DECLINE = "No thanks"
    const val SHARE = "Share usage metrics"

    const val SETTINGS_SECTION = "PRIVACY"
    const val SETTINGS_TITLE = "Share usage metrics"

    fun settingsStatus(enabled: Boolean): String =
        if (enabled) "On — anonymous session and feature counts only" else "Off — nothing is sent"

    val noticeSections: List<Pair<String, List<String>>> = listOf(
        "What's sent" to listOf(
            "When a Bike Studio session starts (at most once per hour), along with your tablet model, Android version, app version, and language",
            "Basic Home setup state: sleep protection status, 3-app or 5-app grid, wallpaper style, glass tiles, spinning wheel, beta updates toggle, and whether OpenRide or Grupetto is installed",
            "Which general kind of app you launch from the main card (OpenRide, Grupetto, streaming, ride sim, or other)",
            "Whether on-bike app updates or installs for supported apps succeed, are cancelled, or fail, plus coarse update-check errors (network, busy, or server)",
            "Whether Bike Studio's crash-recovery Safe Mode was ever triggered",
        ),
        "Never sent" to listOf(
            "Your name, email, account details, or persistent device IDs",
            "Names of other apps you installed outside the supported list",
            "Bluetooth headphone names, songs, artists, or shows you watch",
            "Ride numbers (power, cadence, heart rate), Wi-Fi details, or error stack traces",
        ),
        "Good to know" to listOf(
            "Sent to Aptabase (US region). Events within one visit share a temporary random session ID that resets after an hour idle and is never tied to you",
            "Off by default — nothing is sent until you tap Share usage metrics",
            "Turn it off anytime in Bike Status. Sending stops right away and any queued events are cleared",
            "Full event table: docs/TELEMETRY.md at github.com/jimbasilio/bike-studio",
        ),
    )
}

internal data class AnalyticsEnv(
    val isDebug: Boolean,
    val osVersion: String,
    val locale: String,
    val appVersion: String,
    val appBuildNumber: String,
    val deviceModel: String,
) {
    val sdkVersion: String
        get() = "bike-studio@${appVersion.ifBlank { "0.0.0" }}"
}

internal data class PendingAnalyticsEvent(
    val eventName: String,
    val sessionId: String,
    val wallTimeMs: Long?,
    val props: Map<String, Any>,
)

internal enum class TransportOutcome {
    SENT,
    RETRYABLE_FAILURE,
    PERMANENT_FAILURE,
}

internal fun interface AnalyticsTransport {
    fun send(endpointUrl: String, appKey: String, jsonBody: String): TransportOutcome
}

/**
 * Pure-Kotlin, dependency-free Aptabase batch client.
 *
 * Uses `POST {host}/api/v0/events` with a bounded in-memory queue so cold-boot sessions before
 * Wi-Fi connects aren't lost, while strictly honoring opt-in consent on both enqueue and send.
 */
internal class AnalyticsEngine(
    private val appKey: String,
    private val envProvider: () -> AnalyticsEnv,
    private val isConsented: () -> Boolean,
    private val transport: AnalyticsTransport,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val randomDigits: () -> Int = { SECURE_RANDOM.nextInt(100_000_000) },
    private val scheduleWork: (Runnable) -> Unit,
    private val scheduleDelayedFlush: (Long, Runnable) -> Unit,
) {
    private val lock = Any()
    private val pending = ArrayDeque<PendingAnalyticsEvent>()
    private var sessionId: String? = null
    private var lastActivityElapsedMs: Long = Long.MIN_VALUE
    private var hadSession: Boolean = false
    private var sessionStartedSent: Boolean = false
    private var retryScheduled: Boolean = false

    val endpointUrl: String? = resolveEventsUrl(appKey)

    fun isConfigured(): Boolean = endpointUrl != null

    /**
     * Emits `app_started` at most once per active session (1-hour idle timeout measured on
     * monotonic [elapsedRealtimeMs] so deep sleep and NTP adjustments don't skew sessions).
     * Returns true if a new session was started and queued.
     */
    fun onHomeResumed(props: Map<String, Any>): Boolean {
        if (!isConfigured() || !isConsented()) return false
        val nowElapsed = elapsedRealtimeMs()
        val trigger: String?
        synchronized(lock) {
            val expired = sessionId == null ||
                lastActivityElapsedMs == Long.MIN_VALUE ||
                nowElapsed < lastActivityElapsedMs ||
                (nowElapsed - lastActivityElapsedMs) >= SESSION_TIMEOUT_MS
            if (expired) {
                sessionId = newSessionId()
                sessionStartedSent = false
            }
            if (!sessionStartedSent) {
                trigger = if (!hadSession) "cold" else "resume"
                hadSession = true
                sessionStartedSent = true
                lastActivityElapsedMs = nowElapsed
            } else {
                lastActivityElapsedMs = nowElapsed
                // Still flush any buffered events from an earlier offline boot.
                trigger = null
            }
        }
        if (trigger != null) {
            val withTrigger = LinkedHashMap<String, Any>(props.size + 1)
            withTrigger["trigger"] = trigger
            withTrigger.putAll(props)
            track("app_started", withTrigger, touchSession = false)
            return true
        }
        flushIfPending()
        return false
    }

    fun track(
        eventName: String,
        props: Map<String, Any> = emptyMap(),
        touchSession: Boolean = true,
    ) {
        if (!isConfigured() || !isConsented()) return
        val nowElapsed = elapsedRealtimeMs()
        val nowWall = wallClockMs()
        val sanitizedProps = sanitizeProps(props)
        val activeSessionId = synchronized(lock) {
            if (touchSession) {
                val expired = sessionId == null ||
                    lastActivityElapsedMs == Long.MIN_VALUE ||
                    nowElapsed < lastActivityElapsedMs ||
                    (nowElapsed - lastActivityElapsedMs) >= SESSION_TIMEOUT_MS
                if (expired) {
                    sessionId = newSessionId()
                    sessionStartedSent = false
                }
                lastActivityElapsedMs = nowElapsed
            } else if (sessionId == null) {
                sessionId = newSessionId()
                sessionStartedSent = false
                lastActivityElapsedMs = nowElapsed
            }
            val sid = sessionId!!
            if (pending.size >= MAX_PENDING_EVENTS) {
                pending.removeFirst()
            }
            pending.addLast(
                PendingAnalyticsEvent(
                    eventName = eventName,
                    sessionId = sid,
                    wallTimeMs = nowWall.takeIf { it >= CLOCK_FLOOR_MS },
                    props = sanitizedProps,
                ),
            )
            sid
        }
        if (activeSessionId.isNotEmpty()) {
            flushIfPending()
        }
    }

    fun clearPending() {
        synchronized(lock) {
            pending.clear()
            retryScheduled = false
        }
    }

    fun pendingCount(): Int = synchronized(lock) { pending.size }

    fun flushIfPending() {
        val url = endpointUrl ?: return
        if (!isConsented()) {
            clearPending()
            return
        }
        val hasItems = synchronized(lock) { pending.isNotEmpty() }
        if (!hasItems) return
        scheduleWork {
            flushNow(url)
        }
    }

    internal fun flushNow(url: String? = endpointUrl) {
        val targetUrl = url ?: return
        if (!isConsented()) {
            clearPending()
            return
        }
        val nowWall = wallClockMs()
        val batch: List<PendingAnalyticsEvent> = synchronized(lock) {
            if (pending.isEmpty()) return
            // If any queued event lacks a valid timestamp and the system clock is still pre-NTP,
            // hold the batch in memory until the clock syncs instead of sending 1970 dates.
            val hasUntimed = pending.any { it.wallTimeMs == null }
            if (hasUntimed && nowWall < CLOCK_FLOOR_MS) {
                scheduleSingleRetryLocked()
                return
            }
            val taken = mutableListOf<PendingAnalyticsEvent>()
            while (pending.isNotEmpty() && taken.size < MAX_BATCH_SIZE) {
                val item = pending.removeFirst()
                taken.add(if (item.wallTimeMs == null) item.copy(wallTimeMs = nowWall) else item)
            }
            retryScheduled = false
            taken
        }
        if (batch.isEmpty()) return

        val env = envProvider()
        val payload = buildBatchJson(batch, env).toString()

        // Re-check consent immediately before opening a network socket.
        if (!isConsented()) {
            clearPending()
            return
        }

        val outcome = try {
            transport.send(targetUrl, appKey, payload)
        } catch (_: Throwable) {
            TransportOutcome.RETRYABLE_FAILURE
        }

        when (outcome) {
            TransportOutcome.SENT, TransportOutcome.PERMANENT_FAILURE -> {
                // Nothing to requeue; never retry 4xx payloads.
            }
            TransportOutcome.RETRYABLE_FAILURE -> {
                if (!isConsented()) {
                    clearPending()
                    return
                }
                synchronized(lock) {
                    // Put unsent events back in front while respecting the bounded cap.
                    for (i in batch.indices.reversed()) {
                        if (pending.size >= MAX_PENDING_EVENTS) break
                        pending.addFirst(batch[i])
                    }
                    scheduleSingleRetryLocked()
                }
            }
        }
    }

    private fun scheduleSingleRetryLocked() {
        if (retryScheduled) return
        retryScheduled = true
        scheduleDelayedFlush(RETRY_DELAY_MS) {
            synchronized(lock) {
                retryScheduled = false
            }
            flushIfPending()
        }
    }

    private fun newSessionId(): String {
        val nowWall = wallClockMs()
        val epochSec = if (nowWall >= CLOCK_FLOOR_MS) {
            nowWall / 1000L
        } else {
            (CLOCK_FLOOR_MS + (elapsedRealtimeMs().coerceAtLeast(0L))) / 1000L
        }
        return String.format(Locale.US, "%d%08d", epochSec, randomDigits().coerceIn(0, 99_999_999))
    }

    companion object {
        const val SESSION_TIMEOUT_MS = 60L * 60L * 1000L
        const val MAX_PENDING_EVENTS = 20
        const val MAX_BATCH_SIZE = 25
        const val RETRY_DELAY_MS = 30_000L
        /** 2026-01-01T00:00:00Z — rejects uninitialized pre-NTP RTC clocks (e.g. 1970/2016). */
        const val CLOCK_FLOOR_MS = 1_767_225_600_000L

        private val SECURE_RANDOM = SecureRandom()
        private val HOSTS = mapOf(
            "US" to "https://us.aptabase.com",
            "EU" to "https://eu.aptabase.com",
        )

        fun resolveEventsUrl(appKey: String): String? {
            val parts = appKey.trim().split("-")
            if (parts.size != 3 || parts[0] != "A" || parts[2].isBlank()) return null
            val host = HOSTS[parts[1]] ?: return null
            return "$host/api/v0/events"
        }

        fun isDebugBuild(isDebuggableFlag: Boolean, appVersion: String): Boolean =
            isDebuggableFlag || appVersion.contains("-dev.", ignoreCase = true)

        fun formatUtcTimestamp(epochMs: Long): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(Date(epochMs))
        }

        fun sanitizeProps(raw: Map<String, Any>): Map<String, Any> {
            val out = LinkedHashMap<String, Any>(raw.size)
            for ((k, v) in raw) {
                val key = k.trim()
                if (key.isEmpty()) continue
                when (v) {
                    is Boolean -> out[key] = if (v) "true" else "false"
                    is Int, is Long -> out[key] = v
                    is Double -> if (v.isFinite()) out[key] = v
                    is Float -> if (v.isFinite()) out[key] = v.toDouble()
                    is String -> if (v.isNotEmpty()) out[key] = v
                    else -> {
                        val str = v.toString().trim()
                        if (str.isNotEmpty()) out[key] = str
                    }
                }
            }
            return out
        }

        fun buildBatchJson(events: List<PendingAnalyticsEvent>, env: AnalyticsEnv): JSONArray {
            val arr = JSONArray()
            for (event in events) {
                val sys = JSONObject().apply {
                    put("isDebug", env.isDebug)
                    put("osName", "Android")
                    put("osVersion", env.osVersion)
                    put("locale", env.locale)
                    put("appVersion", env.appVersion)
                    put("appBuildNumber", env.appBuildNumber)
                    put("sdkVersion", env.sdkVersion)
                    if (env.deviceModel.isNotBlank()) {
                        put("deviceModel", env.deviceModel)
                    }
                }
                val item = JSONObject().apply {
                    put("timestamp", formatUtcTimestamp(event.wallTimeMs ?: CLOCK_FLOOR_MS))
                    put("sessionId", event.sessionId)
                    put("eventName", event.eventName)
                    put("systemProps", sys)
                    if (event.props.isNotEmpty()) {
                        val propsObj = JSONObject()
                        for ((k, v) in event.props) {
                            propsObj.put(k, v)
                        }
                        put("props", propsObj)
                    }
                }
                arr.put(item)
            }
            return arr
        }
    }
}

/**
 * Process-scoped analytics facade for Bike Studio.
 *
 * Completely no-ops unless the rider has explicitly opted in via [StudioPreferences.telemetryConsent].
 * Never throws, never blocks the UI thread, and never shuts down across Activity recreations.
 */
object StudioAnalytics {
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 5_000

    private val daemonFactory = ThreadFactory { runnable ->
        Thread({
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            } catch (_: Throwable) {
            }
            runnable.run()
        }, "bikestudio-metrics").apply { isDaemon = true }
    }

    private val worker: ThreadPoolExecutor = ThreadPoolExecutor(
        1,
        1,
        30L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(32),
        daemonFactory,
        ThreadPoolExecutor.DiscardOldestPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    private val retryScheduler: ScheduledExecutorService = ScheduledThreadPoolExecutor(1, daemonFactory).apply {
        setKeepAliveTime(30L, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var engine: AnalyticsEngine? = null

    @Volatile
    private var cachedConsent: Boolean = false

    fun init(context: Context) {
        if (engine != null) return
        synchronized(this) {
            if (engine != null) return
            val ctx = context.applicationContext
            appContext = ctx
            cachedConsent = try {
                StudioPreferences(ctx).telemetryEnabled
            } catch (_: Throwable) {
                false
            }
            val cachedEnv by lazy { readEnvironment(ctx) }
            engine = AnalyticsEngine(
                appKey = BuildConfig.APTABASE_APP_KEY,
                envProvider = { cachedEnv },
                isConsented = { cachedConsent },
                transport = ::sendOverUrlConnection,
                scheduleWork = { task ->
                    try {
                        worker.execute(task)
                    } catch (_: Throwable) {
                    }
                },
                scheduleDelayedFlush = { delayMs, task ->
                    try {
                        retryScheduler.schedule(task, delayMs, TimeUnit.MILLISECONDS)
                    } catch (_: Throwable) {
                    }
                },
            )
        }
    }

    fun setConsent(enabled: Boolean) {
        cachedConsent = enabled
        if (!enabled) {
            try {
                engine?.clearPending()
            } catch (_: Throwable) {
            }
        }
    }

    internal fun onHomeResumed(
        context: Context,
        report: BikeHealthReport,
        homeConfig: HomeConfig,
        appearance: HomeAppearance,
        includeBetaUpdates: Boolean,
    ) {
        safeRun(context) {
            it.onHomeResumed(
                mapOf(
                    "guard_state" to report.guardState.name.lowercase(Locale.ROOT),
                    "has_openride" to (report.openRideInstalled || report.openRideBetaInstalled),
                    "has_grupetto" to (report.grupettoInstalled || report.grupettoBetaInstalled),
                    "home_layout" to homeConfig.layout.id,
                    "wallpaper" to appearance.wallpaper.id,
                    "glass" to appearance.glass,
                    "flywheel" to appearance.flywheel,
                    "beta_updates" to includeBetaUpdates,
                ),
            )
        }
    }

    fun trackTelemetryEnabled(context: Context, source: String) {
        safeRun(context) {
            it.track("telemetry_enabled", mapOf("source" to source))
        }
    }

    fun trackHeroLaunched(context: Context, app: InstalledApp) {
        safeRun(context) {
            it.track("hero_launched", mapOf("bucket" to heroBucket(app)))
        }
    }

    fun trackAppInstall(context: Context, packageName: String, isUpdate: Boolean, result: String) {
        safeRun(context) {
            it.track(
                "app_install",
                mapOf(
                    "app_id" to trackedAppId(packageName),
                    "kind" to if (isUpdate) "update" else "install",
                    "result" to result,
                ),
            )
        }
    }

    fun trackUpdateCheckFailed(context: Context, reason: String) {
        safeRun(context) {
            it.track("update_check_failed", mapOf("reason" to reason))
        }
    }

    fun trackSafeModeEntered(context: Context, reason: String) {
        safeRun(context) {
            it.track("safe_mode_entered", mapOf("reason" to reason))
        }
    }

    fun onConsentDisabled() {
        setConsent(false)
    }

    /** Maps a launched hero app into a coarse privacy-safe bucket (never arbitrary package names). */
    internal fun heroBucket(app: InstalledApp): String = when {
        app.packageName == AppCatalog.PKG_OPENRIDE -> "openride"
        app.packageName == AppCatalog.PKG_OPENRIDE_BETA -> "openride_beta"
        AppCatalog.isGrupettoPackage(app.packageName) -> "grupetto"
        app.category == AppCategory.WATCH -> "streaming"
        app.category == AppCategory.RIDE -> "ride_sim"
        else -> "other"
    }

    /** Maps a supported package to a fixed curated slug; unknown packages become "other". */
    internal fun trackedAppId(packageName: String): String = when (packageName) {
        "io.github.jimbasilio.bikestudio" -> "bike_studio"
        AppCatalog.PKG_OPENRIDE -> "openride"
        AppCatalog.PKG_OPENRIDE_BETA -> "openride_beta"
        AppCatalog.PKG_GRUPETTO -> "grupetto"
        AppCatalog.PKG_GRUPETTO_BETA -> "grupetto_beta"
        AppCatalog.PKG_AFFERFREE -> "afferfree"
        "org.smarttube.stable" -> "smarttube"
        "com.metrolist.music" -> "metrolist"
        "com.limelight" -> "moonlight"
        "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid" -> "obtainium"
        "com.looker.droidify" -> "droidify"
        AppCatalog.PKG_AURORA -> "aurora_store"
        "com.smartspin2k.app" -> "smartspin2k"
        else -> "other"
    }

    /** Summarizes one or more typed update-check error kinds into a single coarse reason, or null. */
    internal fun classifyUpdateErrorKind(kinds: List<UpdateErrorKind>): String? {
        if (kinds.isEmpty()) return null
        return when {
            UpdateErrorKind.RATE_LIMIT in kinds -> UpdateErrorKind.RATE_LIMIT.metricValue
            UpdateErrorKind.NETWORK in kinds -> UpdateErrorKind.NETWORK.metricValue
            else -> UpdateErrorKind.SERVER.metricValue
        }
    }

    private inline fun safeRun(context: Context, block: (AnalyticsEngine) -> Unit) {
        try {
            init(context)
            val e = engine ?: return
            block(e)
        } catch (_: Throwable) {
        }
    }

    private fun readEnvironment(context: Context): AnalyticsEnv {
        val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        var appVersion = ""
        var buildNumber = "0"
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            appVersion = info.versionName?.trim().orEmpty()
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            buildNumber = code.toString()
        } catch (_: Throwable) {
        }
        return AnalyticsEnv(
            isDebug = AnalyticsEngine.isDebugBuild(isDebuggable, appVersion),
            osVersion = Build.VERSION.RELEASE.orEmpty(),
            locale = Locale.getDefault().toLanguageTag(),
            appVersion = appVersion,
            appBuildNumber = buildNumber,
            deviceModel = Build.MODEL.orEmpty(),
        )
    }

    private fun sendOverUrlConnection(endpointUrl: String, appKey: String, jsonBody: String): TransportOutcome {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                useCaches = false
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("App-Key", appKey)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(jsonBody)
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            try {
                stream?.use { input ->
                    val buf = ByteArray(1024)
                    while (input.read(buf) >= 0) {
                        // Drain response body cleanly so the connection can be released.
                    }
                }
            } catch (_: IOException) {
            }
            when {
                code in 200..299 -> TransportOutcome.SENT
                code in 400..499 -> TransportOutcome.PERMANENT_FAILURE
                else -> TransportOutcome.RETRYABLE_FAILURE
            }
        } catch (_: IOException) {
            TransportOutcome.RETRYABLE_FAILURE
        } catch (_: Throwable) {
            TransportOutcome.PERMANENT_FAILURE
        } finally {
            conn?.disconnect()
        }
    }
}
