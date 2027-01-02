package io.github.jimbasilio.bikestudio

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioAnalyticsTest {

    private val baseWallMs = 1_798_761_600_000L // 2027-01-01T00:00:00Z
    private val defaultEnv = AnalyticsEnv(
        isDebug = false,
        osVersion = "10",
        locale = "en-US",
        appVersion = "0.12.0",
        appBuildNumber = "20",
        deviceModel = "PLTN-TTR01",
    )

    private class Harness(
        appKey: String = "A-US-2768645612",
        var consented: Boolean = false,
        var wallMs: Long = 1_798_761_600_000L,
        var elapsedMs: Long = 10_000L,
        var env: AnalyticsEnv = AnalyticsEnv(
            isDebug = false,
            osVersion = "10",
            locale = "en-US",
            appVersion = "0.12.0",
            appBuildNumber = "20",
            deviceModel = "PLTN-TTR01",
        ),
        var nextOutcome: TransportOutcome = TransportOutcome.SENT,
    ) {
        val sentPayloads = mutableListOf<Pair<String, String>>()
        val delayedTasks = mutableListOf<Pair<Long, Runnable>>()
        private var randSeq = 12_345_678

        val engine = AnalyticsEngine(
            appKey = appKey,
            envProvider = { env },
            isConsented = { consented },
            transport = AnalyticsTransport { url, key, body ->
                assertEquals("A-US-2768645612", key)
                sentPayloads += url to body
                nextOutcome
            },
            wallClockMs = { wallMs },
            elapsedRealtimeMs = { elapsedMs },
            randomDigits = { randSeq++ },
            scheduleWork = { runnable -> runnable.run() },
            scheduleDelayedFlush = { delayMs, runnable -> delayedTasks += delayMs to runnable },
        )
    }

    @Test
    fun resolveEventsUrlHandlesUsEuAndInvalidKeys() {
        assertEquals("https://us.aptabase.com/api/v0/events", AnalyticsEngine.resolveEventsUrl("A-US-2768645612"))
        assertEquals("https://eu.aptabase.com/api/v0/events", AnalyticsEngine.resolveEventsUrl("A-EU-1234567890"))
        assertNull(AnalyticsEngine.resolveEventsUrl(""))
        assertNull(AnalyticsEngine.resolveEventsUrl("A-XX-1234567890"))
        assertNull(AnalyticsEngine.resolveEventsUrl("A-US-"))
        assertNull(AnalyticsEngine.resolveEventsUrl("not-a-key"))
    }

    @Test
    fun isDebugBuildSeparatesDebugAndDevFromBetaAndStable() {
        assertTrue(AnalyticsEngine.isDebugBuild(isDebuggableFlag = true, appVersion = "0.12.0"))
        assertTrue(AnalyticsEngine.isDebugBuild(isDebuggableFlag = false, appVersion = "0.12.0-beta.1-dev.c884b58"))
        assertFalse(AnalyticsEngine.isDebugBuild(isDebuggableFlag = false, appVersion = "0.12.0-beta.1"))
        assertFalse(AnalyticsEngine.isDebugBuild(isDebuggableFlag = false, appVersion = "0.12.0"))
    }

    @Test
    fun emptyKeyDisablesAnalyticsCompletely() {
        val h = Harness(appKey = "", consented = true)
        assertFalse(h.engine.isConfigured())
        assertFalse(h.engine.onHomeResumed(mapOf("guard_state" to "protected")))
        h.engine.track("telemetry_enabled", mapOf("source" to "first_run"))
        assertTrue(h.sentPayloads.isEmpty())
        assertEquals(0, h.engine.pendingCount())
    }

    @Test
    fun earlierEventInSessionDoesNotSuppressInitialAppStarted() {
        val h = Harness(consented = true)
        h.engine.track("telemetry_enabled", mapOf("source" to "first_run"))
        assertEquals(1, h.sentPayloads.size)

        // First onHomeResumed after opt-in must still emit app_started for the same session.
        assertTrue(h.engine.onHomeResumed(mapOf("guard_state" to "protected")))
        assertEquals(2, h.sentPayloads.size)

        val first = JSONArray(h.sentPayloads[0].second).getJSONObject(0)
        val second = JSONArray(h.sentPayloads[1].second).getJSONObject(0)
        assertEquals("telemetry_enabled", first.getString("eventName"))
        assertEquals("app_started", second.getString("eventName"))
        assertEquals("cold", second.getJSONObject("props").getString("trigger"))
        assertEquals(first.getString("sessionId"), second.getString("sessionId"))

        // Second resume within the same hour must not emit another app_started.
        h.elapsedMs += 60_000L
        assertFalse(h.engine.onHomeResumed(mapOf("guard_state" to "protected")))
        assertEquals(2, h.sentPayloads.size)
    }

    @Test
    fun strictOptInSendsNothingUntilConsented() {
        val h = Harness(consented = false)
        assertFalse(h.engine.onHomeResumed(mapOf("guard_state" to "protected")))
        h.engine.track("hero_launched", mapOf("bucket" to "openride"))
        assertTrue(h.sentPayloads.isEmpty())
        assertEquals(0, h.engine.pendingCount())
    }

    @Test
    fun sessionStartsOncePerHourUsingMonotonicClock() {
        val h = Harness(consented = true)
        assertTrue(h.engine.onHomeResumed(mapOf("guard_state" to "protected", "glass" to true)))
        assertEquals(1, h.sentPayloads.size)

        // Rapid return Home within the same hour must not emit a duplicate app_started.
        h.elapsedMs += 5 * 60 * 1000L
        assertFalse(h.engine.onHomeResumed(mapOf("guard_state" to "protected")))
        assertEquals(1, h.sentPayloads.size)

        // Wall-clock NTP jump alone should NOT rotate the session if monotonic idle < 1h.
        h.wallMs += 5 * 60 * 60 * 1000L
        h.elapsedMs += 10 * 60 * 1000L
        assertFalse(h.engine.onHomeResumed(mapOf("guard_state" to "protected")))
        assertEquals(1, h.sentPayloads.size)

        // After >= 1 hour of monotonic idle, a new session starts with trigger=resume and a new sessionId.
        h.elapsedMs += AnalyticsEngine.SESSION_TIMEOUT_MS
        assertTrue(h.engine.onHomeResumed(mapOf("guard_state" to "protected")))
        assertEquals(2, h.sentPayloads.size)

        val first = JSONArray(h.sentPayloads[0].second).getJSONObject(0)
        val second = JSONArray(h.sentPayloads[1].second).getJSONObject(0)
        assertEquals("cold", first.getJSONObject("props").getString("trigger"))
        assertEquals("resume", second.getJSONObject("props").getString("trigger"))
        assertNotEquals(first.getString("sessionId"), second.getString("sessionId"))
    }

    @Test
    fun batchJsonFormatsSystemPropsAndCoercesBooleansToStrings() {
        val h = Harness(consented = true)
        h.engine.onHomeResumed(
            mapOf(
                "guard_state" to "protected",
                "has_openride" to true,
                "has_grupetto" to false,
                "home_layout" to "three_apps",
                "wallpaper" to "northern_lights",
                "glass" to true,
                "flywheel" to true,
                "beta_updates" to false,
            ),
        )
        assertEquals(1, h.sentPayloads.size)
        val (url, body) = h.sentPayloads[0]
        assertEquals("https://us.aptabase.com/api/v0/events", url)

        val arr = JSONArray(body)
        assertEquals(1, arr.length())
        val obj = arr.getJSONObject(0)
        assertEquals("app_started", obj.getString("eventName"))
        assertEquals("2027-01-01T00:00:00.000Z", obj.getString("timestamp"))
        assertTrue(obj.getString("sessionId").matches(Regex("^\\d{18,}$")))

        val sys = obj.getJSONObject("systemProps")
        assertEquals(false, sys.getBoolean("isDebug"))
        assertEquals("Android", sys.getString("osName"))
        assertEquals("10", sys.getString("osVersion"))
        assertEquals("en-US", sys.getString("locale"))
        assertEquals("0.12.0", sys.getString("appVersion"))
        assertEquals("20", sys.getString("appBuildNumber"))
        assertEquals("bike-studio@0.12.0", sys.getString("sdkVersion"))
        assertEquals("PLTN-TTR01", sys.getString("deviceModel"))

        val props = obj.getJSONObject("props")
        assertEquals("cold", props.getString("trigger"))
        assertEquals("protected", props.getString("guard_state"))
        assertEquals("true", props.get("has_openride"))
        assertEquals("false", props.get("has_grupetto"))
        assertEquals("true", props.get("glass"))
    }

    @Test
    fun offlineRetryRequeuesAndDropsOnPermanentFailure() {
        val h = Harness(consented = true, nextOutcome = TransportOutcome.RETRYABLE_FAILURE)
        h.engine.track("hero_launched", mapOf("bucket" to "openride"))
        assertEquals(1, h.engine.pendingCount())
        assertEquals(1, h.delayedTasks.size)
        assertEquals(AnalyticsEngine.RETRY_DELAY_MS, h.delayedTasks[0].first)

        // Turning off consent clears the buffered queue immediately and blocks the retry.
        h.consented = false
        h.engine.clearPending()
        assertEquals(0, h.engine.pendingCount())
        h.nextOutcome = TransportOutcome.SENT
        h.delayedTasks[0].second.run()
        assertEquals(1, h.sentPayloads.size) // no extra send after opt-out

        // Permanent 4xx failure drops the batch and never schedules retries.
        h.consented = true
        h.delayedTasks.clear()
        h.nextOutcome = TransportOutcome.PERMANENT_FAILURE
        h.engine.track("hero_launched", mapOf("bucket" to "streaming"))
        assertEquals(0, h.engine.pendingCount())
        assertTrue(h.delayedTasks.isEmpty())
    }

    @Test
    fun pendingQueueCapsAtMaxEventsDroppingOldest() {
        val h = Harness(consented = true, nextOutcome = TransportOutcome.RETRYABLE_FAILURE)
        for (i in 1..25) {
            h.engine.track("event_$i")
        }
        assertEquals(AnalyticsEngine.MAX_PENDING_EVENTS, h.engine.pendingCount())

        h.sentPayloads.clear()
        h.nextOutcome = TransportOutcome.SENT
        h.engine.flushNow()
        assertEquals(1, h.sentPayloads.size)
        val batch = JSONArray(h.sentPayloads[0].second)
        assertEquals(AnalyticsEngine.MAX_PENDING_EVENTS, batch.length())
        assertEquals("event_6", batch.getJSONObject(0).getString("eventName"))
        assertEquals("event_25", batch.getJSONObject(batch.length() - 1).getString("eventName"))
    }

    @Test
    fun clockSanityGuardHoldsPreNtpEventsUntilClockSyncs() {
        val h = Harness(consented = true, wallMs = 1_451_606_400_000L) // 2016-01-01 pre-NTP RTC
        h.engine.track("app_started", mapOf("trigger" to "cold"))
        assertTrue(h.sentPayloads.isEmpty())
        assertEquals(1, h.engine.pendingCount())
        assertEquals(1, h.delayedTasks.size)

        // Once NTP syncs, the delayed retry backfills a valid timestamp and sends cleanly.
        h.wallMs = baseWallMs
        h.delayedTasks[0].second.run()
        assertEquals(1, h.sentPayloads.size)
        assertEquals(0, h.engine.pendingCount())
        val sent = JSONArray(h.sentPayloads[0].second).getJSONObject(0)
        assertEquals("2027-01-01T00:00:00.000Z", sent.getString("timestamp"))
    }

    @Test
    fun bucketAndCatalogHelpersNeverLeakArbitraryPackageNames() {
        assertEquals(
            "openride",
            StudioAnalytics.heroBucket(InstalledApp(AppCatalog.PKG_OPENRIDE, null, "OpenRide", AppCategory.RIDE, 0)),
        )
        assertEquals(
            "openride_beta",
            StudioAnalytics.heroBucket(InstalledApp(AppCatalog.PKG_OPENRIDE_BETA, null, "OpenRide Beta", AppCategory.RIDE, 0)),
        )
        assertEquals(
            "grupetto",
            StudioAnalytics.heroBucket(InstalledApp(AppCatalog.PKG_GRUPETTO, null, "Grupetto", AppCategory.RIDE, 0)),
        )
        assertEquals(
            "streaming",
            StudioAnalytics.heroBucket(InstalledApp("com.netflix.mediaclient", null, "Netflix", AppCategory.WATCH, 0)),
        )
        assertEquals(
            "ride_sim",
            StudioAnalytics.heroBucket(InstalledApp("com.zwift.zwiftgame", null, "Zwift", AppCategory.RIDE, 0)),
        )
        assertEquals(
            "other",
            StudioAnalytics.heroBucket(InstalledApp("com.example.private.app", null, "My Secret App", AppCategory.OTHER, 0)),
        )

        assertEquals("bike_studio", StudioAnalytics.trackedAppId("io.github.jimbasilio.bikestudio"))
        assertEquals("openride", StudioAnalytics.trackedAppId(AppCatalog.PKG_OPENRIDE))
        assertEquals("aurora_store", StudioAnalytics.trackedAppId(AppCatalog.PKG_AURORA))
        assertEquals("other", StudioAnalytics.trackedAppId("com.example.unknown"))

        assertEquals("rate_limit", StudioAnalytics.classifyUpdateErrorKind(listOf(UpdateErrorKind.NETWORK, UpdateErrorKind.RATE_LIMIT)))
        assertEquals("network", StudioAnalytics.classifyUpdateErrorKind(listOf(UpdateErrorKind.SERVER, UpdateErrorKind.NETWORK)))
        assertEquals("server", StudioAnalytics.classifyUpdateErrorKind(listOf(UpdateErrorKind.SERVER)))
        assertNull(StudioAnalytics.classifyUpdateErrorKind(emptyList()))
    }
}
