package io.github.jimbasilio.bikestudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeHealthTest {
    @Test
    fun `not default home always reports NEEDS_SETUP`() {
        assertEquals(
            GuardState.NEEDS_SETUP,
            BikeHealth.evaluateState(
                isDefaultHome = false,
                pelotonActivityInstalled = true,
                pelotonActivityDisabled = true,
            ),
        )
    }

    @Test
    fun `default home with enabled peloton activity reports PARTIAL`() {
        assertEquals(
            GuardState.PARTIAL,
            BikeHealth.evaluateState(
                isDefaultHome = true,
                pelotonActivityInstalled = true,
                pelotonActivityDisabled = false,
            ),
        )
    }

    @Test
    fun `default home with disabled peloton activity reports PROTECTED`() {
        assertEquals(
            GuardState.PROTECTED,
            BikeHealth.evaluateState(
                isDefaultHome = true,
                pelotonActivityInstalled = true,
                pelotonActivityDisabled = true,
            ),
        )
    }

    @Test
    fun `storage evaluation applies thresholds and 50mb recovery hysteresis`() {
        assertEquals(StorageLevel.HEALTHY to false, BikeHealth.evaluateStorage(705, wasLow = false))
        assertEquals(StorageLevel.HEALTHY to false, BikeHealth.evaluateStorage(600, wasLow = false))
        assertEquals(StorageLevel.LOW to true, BikeHealth.evaluateStorage(599, wasLow = false))
        assertEquals(StorageLevel.CRITICAL to true, BikeHealth.evaluateStorage(499, wasLow = false))

        // Hysteresis: stays LOW until recovering to >= 650 MB
        assertEquals(StorageLevel.LOW to true, BikeHealth.evaluateStorage(625, wasLow = true))
        assertEquals(StorageLevel.HEALTHY to false, BikeHealth.evaluateStorage(650, wasLow = true))

        // Comma-formatted MB free space and GB total/used formatting
        val sample = StorageStatus(freeMb = 1420, totalMb = 10445, level = StorageLevel.HEALTHY)
        assertEquals("1,420 MB free", sample.formattedFree())
        assertEquals("8.8 GB", sample.formattedUsedShort())
        assertEquals("10.2 GB", sample.formattedTotalShort())
        assertEquals("10.2 GB total", sample.formattedTotal())
    }

    @Test
    fun `resolvedOpenRide respects preference and falls back cleanly`() {
        val base = BikeHealthReport(
            guardState = GuardState.PROTECTED,
            isDefaultHome = true,
            currentHomePackage = "io.github.jimbasilio.bikestudio",
            pelotonActivityInstalled = true,
            pelotonActivityDisabled = true,
            pelotonPluginDisabled = false,
            openRideInstalled = true,
            openRideVersion = "1.4.0-real",
            openRideBetaInstalled = true,
            openRideBetaVersion = "1.4.0-afferfree-beta",
            grupettoInstalled = true,
            grupettoBetaInstalled = false,
            afferFreeInstalled = true,
            afferFreeVersion = "0.3.0",
            storage = StorageStatus(780, 4096, StorageLevel.HEALTHY),
        )
        assertEquals(AppCatalog.PKG_OPENRIDE to OpenRideVariant.STANDARD, base.resolvedOpenRide(OpenRideVariant.STANDARD))
        assertEquals(AppCatalog.PKG_OPENRIDE_BETA to OpenRideVariant.BETA, base.resolvedOpenRide(OpenRideVariant.BETA))

        // If Beta was selected but later uninstalled, fall back to Standard cleanly
        val stdOnly = base.copy(openRideBetaInstalled = false, openRideBetaVersion = null)
        assertEquals(AppCatalog.PKG_OPENRIDE to OpenRideVariant.STANDARD, stdOnly.resolvedOpenRide(OpenRideVariant.BETA))
    }

    @Test
    fun `setup check marks dual-app setup with AfferFree green and flags missing AfferFree on OpenRide 1_5_0`() {
        val withAfferFree = BikeHealthReport(
            guardState = GuardState.PROTECTED,
            isDefaultHome = true,
            currentHomePackage = "io.github.jimbasilio.bikestudio",
            pelotonActivityInstalled = true,
            pelotonActivityDisabled = true,
            pelotonPluginDisabled = false,
            openRideInstalled = true,
            openRideVersion = "1.5.0-real",
            openRideBetaInstalled = false,
            openRideBetaVersion = null,
            grupettoInstalled = true,
            grupettoBetaInstalled = false,
            afferFreeInstalled = true,
            afferFreeVersion = "0.3.0",
            storage = StorageStatus(920, 4096, StorageLevel.HEALTHY),
        )
        val findingsWith = BikeHealth.checkSetup(withAfferFree, apiLevel = 29)
        assertEquals(listOf("sensor_sharing_ready"), findingsWith.map { it.id })
        assertEquals(DiagnosticSeverity.OK, findingsWith.single().severity)

        val withoutAfferFree = withAfferFree.copy(afferFreeInstalled = false, afferFreeVersion = null)
        val findingsWithout = BikeHealth.checkSetup(withoutAfferFree, apiLevel = 29)
        val sharing = findingsWithout.firstOrNull { it.id == "sensor_sharing_needed" }
        assertTrue("Expected sensor_sharing_needed warning on OpenRide 1.5.0 + Grupetto without AfferFree", sharing != null)
        assertEquals(DiagnosticSeverity.WARNING, sharing?.severity)
        assertEquals(DiagnosticAction.OPEN_UPDATES, sharing?.action)

        // Once OpenRide 1.5.1+ ships multi-provider discovery, dual-app without AfferFree is clean
        val openRide151 = withoutAfferFree.copy(openRideVersion = "1.5.1-real")
        assertEquals(listOf("setup_clean"), BikeHealth.checkSetup(openRide151, apiLevel = 29).map { it.id })
    }

    @Test
    fun `setup check reports clean for single-app OpenRide without standalone AfferFree`() {
        val report = BikeHealthReport(
            guardState = GuardState.PROTECTED,
            isDefaultHome = true,
            currentHomePackage = "io.github.jimbasilio.bikestudio",
            pelotonActivityInstalled = true,
            pelotonActivityDisabled = true,
            pelotonPluginDisabled = false,
            openRideInstalled = true,
            openRideVersion = "1.5.0-real",
            openRideBetaInstalled = false,
            openRideBetaVersion = null,
            grupettoInstalled = false,
            grupettoBetaInstalled = false,
            afferFreeInstalled = false,
            afferFreeVersion = null,
            storage = StorageStatus(920, 4096, StorageLevel.HEALTHY),
        )
        val findings = BikeHealth.checkSetup(report, apiLevel = 29)
        assertEquals(listOf("setup_clean"), findings.map { it.id })
    }

    @Test
    fun `missing riding app finding routes to Get Apps instead of Updates`() {
        val report = BikeHealthReport(
            guardState = GuardState.PROTECTED,
            isDefaultHome = true,
            currentHomePackage = "io.github.jimbasilio.bikestudio",
            pelotonActivityInstalled = true,
            pelotonActivityDisabled = true,
            pelotonPluginDisabled = true,
            openRideInstalled = false,
            openRideVersion = null,
            openRideBetaInstalled = false,
            openRideBetaVersion = null,
            grupettoInstalled = false,
            grupettoBetaInstalled = false,
            afferFreeInstalled = false,
            afferFreeVersion = null,
            storage = StorageStatus(1200, 4096, StorageLevel.HEALTHY),
        )
        val findings = BikeHealth.checkSetup(report, apiLevel = 29)
        val missing = findings.firstOrNull { it.id == "no_riding_app" }
        assertTrue("Expected no_riding_app finding", missing != null)
        assertEquals(DiagnosticAction.OPEN_GET_APPS, missing?.action)
        assertEquals("Open Get Apps", missing?.actionLabel)
    }

    @Test
    fun `goal readiness marks Coached Classes unsupported on Android 7 and Grupetto goals ready`() {
        val report = BikeHealthReport(
            guardState = GuardState.PROTECTED,
            isDefaultHome = true,
            currentHomePackage = "io.github.jimbasilio.bikestudio",
            pelotonActivityInstalled = true,
            pelotonActivityDisabled = true,
            pelotonPluginDisabled = false,
            openRideInstalled = false,
            openRideVersion = null,
            openRideBetaInstalled = false,
            openRideBetaVersion = null,
            grupettoInstalled = true,
            grupettoBetaInstalled = false,
            afferFreeInstalled = false,
            afferFreeVersion = null,
            storage = StorageStatus(920, 4096, StorageLevel.HEALTHY),
        )
        val classesGoal = BikeHealth.evaluateGoal(RiderGoal.COACHED_CLASSES, report, apiLevel = 24)
        assertFalse(classesGoal.ready)
        assertTrue(classesGoal.unsupported)

        val watchGoal = BikeHealth.evaluateGoal(RiderGoal.WATCH_OR_ZWIFT, report, apiLevel = 24)
        assertTrue(watchGoal.ready)
    }

    @Test
    fun `shows and stats goal accepts OpenRide without Grupetto and only suggests what is missing`() {
        val none = BikeHealthReport(
            guardState = GuardState.PROTECTED,
            isDefaultHome = true,
            currentHomePackage = "io.github.jimbasilio.bikestudio",
            pelotonActivityInstalled = true,
            pelotonActivityDisabled = true,
            pelotonPluginDisabled = false,
            openRideInstalled = false,
            openRideVersion = null,
            openRideBetaInstalled = false,
            openRideBetaVersion = null,
            grupettoInstalled = false,
            grupettoBetaInstalled = false,
            afferFreeInstalled = false,
            afferFreeVersion = null,
            storage = StorageStatus(920, 4096, StorageLevel.HEALTHY),
        )
        val current = none.copy(openRideInstalled = true, openRideVersion = "1.6.0-real")
        val old = none.copy(openRideInstalled = true, openRideVersion = "1.3.0-real")

        fun shows(report: BikeHealthReport, apiLevel: Int = 29) =
            BikeHealth.evaluateGoal(RiderGoal.WATCH_AND_STATS, report, apiLevel)

        assertTrue(shows(current).ready)
        assertTrue(shows(none.copy(openRideInstalled = true, openRideVersion = "1.4.0-real")).ready)
        assertTrue(shows(none.copy(openRideBetaInstalled = true, openRideBetaVersion = "1.6.0-rc.4")).ready)
        assertTrue(shows(none.copy(grupettoInstalled = true), apiLevel = 24).ready)
        assertTrue(shows(old.copy(grupettoInstalled = true)).ready)

        assertFalse(shows(old).ready)
        assertEquals("Update OpenRide", shows(old).statusLabel)
        assertEquals("Install OpenRide", shows(none).statusLabel)
        assertEquals("Install Grupetto", shows(none, apiLevel = 28).statusLabel)

        // Watches and Zwift still need Grupetto, even with OpenRide installed.
        val watch = BikeHealth.evaluateGoal(RiderGoal.WATCH_OR_ZWIFT, current, apiLevel = 29)
        assertFalse(watch.ready)
        assertEquals("Install Grupetto", watch.statusLabel)
    }

    @Test
    fun `apk signature continuity check rejects mismatched certs and accepts matching or rotation history`() {
        assertTrue(ApkInstaller.signaturesMatch(setOf("aaa"), setOf("aaa")))
        assertTrue(ApkInstaller.signaturesMatch(setOf("aaa"), setOf("bbb", "aaa")))
        assertFalse(ApkInstaller.signaturesMatch(setOf("aaa"), setOf("bbb")))
        assertTrue(ApkInstaller.signaturesMatch(emptySet(), setOf("bbb")))
    }

    @Test
    fun `topBarStatus prioritizes critical storage and missing ride apps over softer warnings`() {
        val healthy = BikeHealthReport(
            guardState = GuardState.PROTECTED,
            isDefaultHome = true,
            currentHomePackage = "io.github.jimbasilio.bikestudio",
            pelotonActivityInstalled = true,
            pelotonActivityDisabled = true,
            pelotonPluginDisabled = false,
            openRideInstalled = true,
            openRideVersion = "1.5.0",
            openRideBetaInstalled = false,
            openRideBetaVersion = null,
            grupettoInstalled = true,
            grupettoBetaInstalled = false,
            afferFreeInstalled = false,
            afferFreeVersion = null,
            storage = StorageStatus(920, 4096, StorageLevel.HEALTHY),
        )
        assertEquals("Bike Status", BikeHealth.topBarStatus(healthy).first)

        // Flow 6b: simultaneous OTA PARTIAL + critical storage surfaces critical storage first
        val otaPlusCritical = healthy.copy(
            guardState = GuardState.PARTIAL,
            pelotonActivityDisabled = false,
            storage = StorageStatus(280, 4096, StorageLevel.CRITICAL),
        )
        assertTrue(BikeHealth.topBarStatus(otaPlusCritical).first.contains("Storage critical"))
        assertEquals(StudioTheme.RED, BikeHealth.topBarStatus(otaPlusCritical).second)

        // Missing ride app surfaces on top bar even when Home setup is PROTECTED
        val noRideApps = healthy.copy(openRideInstalled = false, grupettoInstalled = false)
        assertEquals("Add a riding app", BikeHealth.topBarStatus(noRideApps).first)

        // Low storage outranks PARTIAL review-setup warning
        val otaPlusLow = healthy.copy(
            guardState = GuardState.PARTIAL,
            pelotonActivityDisabled = false,
            storage = StorageStatus(420, 4096, StorageLevel.LOW),
        )
        assertTrue(BikeHealth.topBarStatus(otaPlusLow).first.contains("Low storage"))
    }

    @Test
    fun `friendlyHomeLabel avoids exposing raw package names`() {
        assertEquals("Bike Studio", BikeHealth.friendlyHomeLabel(true, "io.github.jimbasilio.bikestudio"))
        assertEquals("Peloton", BikeHealth.friendlyHomeLabel(false, AppCatalog.PKG_PELOTON_LAUNCHER))
        assertEquals("Peloton", BikeHealth.friendlyHomeLabel(false, AppCatalog.PKG_PELOTON_ACTIVITY))
        assertEquals("Lawnchair", BikeHealth.friendlyHomeLabel(false, "app.lawnchair", "Lawnchair"))
        assertEquals("Another launcher", BikeHealth.friendlyHomeLabel(false, "com.unknown.home", null))
        assertEquals("Not set", BikeHealth.friendlyHomeLabel(false, null, null))
    }
}
