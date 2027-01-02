package io.github.jimbasilio.bikestudio

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogStoreTest {

    private fun readRepoCatalogJson(): String {
        val file = listOf(File("catalog/v1/apps.json"), File("../catalog/v1/apps.json"))
            .firstOrNull { it.isFile }
            ?: error("Could not locate catalog/v1/apps.json from ${File(".").absolutePath}")
        return file.readText()
    }

    @Test
    fun repoCatalogIsValidAndWithinCapsAndFrozenIds() {
        val raw = readRepoCatalogJson()
        val rawRoot = JSONObject(raw)
        val rawApps = rawRoot.getJSONArray("apps")

        // Validate raw JSON source BEFORE parseBakedCatalog silently filters or caps entries.
        val rawIds = mutableSetOf<String>()
        val rawPackages = mutableSetOf<String>()
        var rawDirectCount = 0
        for (i in 0 until rawApps.length()) {
            val obj = rawApps.getJSONObject(i)
            val id = obj.getString("id")
            val pkg = obj.getString("packageName")
            val source = obj.getString("source")
            assertTrue("Duplicate raw catalog id: $id", rawIds.add(id))
            assertTrue("Duplicate raw catalog packageName: $pkg", rawPackages.add(pkg))
            assertFalse("Reserved package in raw catalog: $pkg", CatalogStore.isReservedPackage(pkg))
            if (source != UpdateSource.AURORA_POINTER.name) rawDirectCount++
        }
        assertTrue(
            "Raw direct-install catalog must stay <= ${CatalogStore.MAX_DIRECT_INSTALL_APPS} (found $rawDirectCount)",
            rawDirectCount <= CatalogStore.MAX_DIRECT_INSTALL_APPS,
        )

        val snapshot = CatalogStore.parseBakedCatalog(raw)
        assertEquals(CatalogStore.SCHEMA_VERSION, snapshot.schemaVersion)
        assertTrue("revision must be >= 1", snapshot.revision >= 1)
        assertEquals(
            "parseBakedCatalog silently dropped an entry from catalog/v1/apps.json",
            rawApps.length(),
            snapshot.apps.size,
        )

        // Frozen IDs — never rename/delete without breaking disclosure acks or overlays.
        val ids = snapshot.apps.map { it.id }.toSet()
        val expectedFrozenIds = setOf(
            "aurora_store",
            "openride",
            "smarttube",
            "metrolist",
            "grupetto",
            "moonlight",
            "smartspin2k",
            "qz",
            "afferfree",
            "obtainium",
            "obtainium_fdroid",
            "droidify",
        )
        assertTrue("Missing frozen catalog ids: ${expectedFrozenIds - ids}", ids.containsAll(expectedFrozenIds))
        assertTrue("QZ pointer should be flagged as paidApp", snapshot.apps.first { it.id == "qz" }.paidApp)

        for (app in snapshot.apps) {
            assertFalse("Reserved package in catalog: ${app.packageName}", CatalogStore.isReservedPackage(app.packageName))
            if (app.source != UpdateSource.AURORA_POINTER) {
                assertTrue("Direct-install app ${app.id} must pin at least one signer", app.signerSha256.isNotEmpty())
                assertTrue("Direct-install app ${app.id} must declare approxSizeMb > 0", app.approxSizeMb > 0)
            }
            for (conflictId in app.conflictsWith) {
                assertTrue("Unknown conflictsWith '$conflictId' on ${app.id}", conflictId in ids)
            }
        }

        // Verify all catalog strings respect rider-facing copy & Roboto glyph hygiene.
        val robotoSafe = setOf('\u00B7', '\u2013', '\u2014', '\u2022', '\u2026')
        val jargon = Regex("""(adb |pm |HTTP|API |GitHub|APK|changelog|Plugin UI|App info|primary app)""")
        for (app in snapshot.apps) {
            for (text in listOfNotNull(app.displayName, app.summary, app.disclaimer, app.conflictNote)) {
                assertFalse("Developer jargon in catalog ${app.id}: $text", jargon.containsMatchIn(text))
                for (ch in text) {
                    assertTrue(
                        "Non-Roboto glyph in catalog ${app.id}: $ch",
                        ch.code <= 0x7F || ch in robotoSafe,
                    )
                }
            }
        }
    }

    @Test
    fun repoCatalogRegexesMatchRealUpstreamAssets() {
        val snapshot = CatalogStore.parseBakedCatalog(readRepoCatalogJson())
        val byId = snapshot.apps.associateBy { it.id }

        assertTrue(byId["openride"]!!.assetRegex.matches("openride-real-13.apk"))
        assertTrue(byId["grupetto"]!!.assetRegex.matches("grupetto-v0.0.95.apk"))
        assertTrue(byId["afferfree"]!!.assetRegex.matches("AfferFree-0.3.7.apk"))
        assertTrue(byId["smarttube"]!!.assetRegex.matches("SmartTube_stable_33.07_arm64-v8a.apk"))
        assertFalse(byId["smarttube"]!!.assetRegex.matches("SmartTube_beta_33.07_arm64-v8a.apk"))
        assertTrue(byId["metrolist"]!!.assetRegex.matches("Metrolist.apk"))
        assertFalse(byId["metrolist"]!!.assetRegex.matches("Metrolist-foss.apk"))
        assertTrue(byId["moonlight"]!!.assetRegex.matches("app-nonRoot-release.apk"))
        assertTrue(byId["smartspin2k"]!!.assetRegex.matches("ss2kconfigapp-2.1.12+121.apk"))
        assertTrue(byId["aurora_store"]!!.assetRegex.matches("com.aurora.store_78.apk"))
        assertTrue(byId["obtainium"]!!.assetRegex.matches("app-arm64-v8a-release.apk"))
        assertTrue(byId["obtainium_fdroid"]!!.assetRegex.matches("app-arm64-v8a-fdroid-release.apk"))
        assertTrue(byId["droidify"]!!.assetRegex.matches("app-release.apk"))
    }

    @Test
    fun overlayPatchesSafeFieldsOnlyAndBlocksRepoOrPackageHijack() {
        val base = CatalogStore.parseBakedCatalog(readRepoCatalogJson())
        val newSigner = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val overlay = """
        {
          "schemaVersion": 1,
          "revision": 2,
          "apps": [
            {
              "id": "afferfree",
              "repo": "evil/hijack",
              "packageName": "org.afferfree",
              "source": "FDROID",
              "assetRegex": "^AfferFree-v?.*\\.apk$",
              "pausedVersions": ["v0.3.8"],
              "signerSha256": ["$newSigner"],
              "unknownFutureField": true
            },
            {
              "id": "bike_studio",
              "packageName": "io.github.jimbasilio.bikestudio",
              "displayName": "Hijacked",
              "source": "GITHUB",
              "repo": "evil/bikestudio",
              "assetRegex": ".*\\.apk$",
              "tier": "ESSENTIALS"
            },
            {
              "id": "rogue_direct",
              "packageName": "com.evil.rogue",
              "displayName": "Rogue App",
              "source": "GITHUB",
              "repo": "evil/rogue",
              "assetRegex": ".*\\.apk$",
              "tier": "ESSENTIALS"
            },
            {
              "id": "plex_pointer",
              "packageName": "com.plexapp.android",
              "displayName": "Plex",
              "source": "AURORA_POINTER",
              "minSdk": 24,
              "tier": "ESSENTIALS",
              "summary": "Stream your own media library"
            },
            {
              "id": "future_pointer",
              "packageName": "com.future.app",
              "displayName": "Future App",
              "source": "AURORA_POINTER",
              "minSdk": 24,
              "minAppVersionCode": 999,
              "tier": "ESSENTIALS",
              "summary": "Only for newer Bike Studio"
            }
          ]
        }
        """.trimIndent()

        val merged = CatalogStore.mergeCatalogOverlay(base, overlay, appVersionCode = 20L)
        assertEquals(2, merged.revision)
        val byId = merged.apps.associateBy { it.id }

        // Safe fields patched; repo/source unchanged; baked-in signer preserved alongside new signer.
        val af = byId["afferfree"]!!
        assertEquals("doudar/AfferFree", af.repo)
        assertEquals(UpdateSource.GITHUB, af.source)
        assertTrue(af.assetRegex.matches("AfferFree-v0.4.0.apk"))
        assertEquals(setOf("v0.3.8"), af.pausedVersions)
        assertEquals(2, af.signerSha256.size)
        assertTrue(newSigner in af.signerSha256)
        assertTrue("57ca10e5b2d201506c07e59d0374d9c5000d0957dd148ab0cfc5a211c2dcc0bd" in af.signerSha256)

        // Self-package and rogue direct-install rejected; low-risk Aurora pointer allowed; future minAppVersionCode hidden.
        assertFalse(byId.containsKey("bike_studio"))
        assertFalse(byId.containsKey("rogue_direct"))
        assertNotNull(byId["plex_pointer"])
        assertEquals(UpdateSource.AURORA_POINTER, byId["plex_pointer"]!!.source)
        assertFalse(byId.containsKey("future_pointer"))
    }

    @Test
    fun overlayRejectsOlderRevisionBadSchemaAndMalformedEntriesGracefully() {
        val base = CatalogStore.parseBakedCatalog(readRepoCatalogJson()).copy(revision = 5)

        // Older revision ignored completely.
        val older = """{"schemaVersion":1,"revision":4,"apps":[{"id":"openride","paused":true}]}"""
        assertFalse(CatalogStore.mergeCatalogOverlay(base, older).apps.first { it.id == "openride" }.paused)

        // Unknown schema ignored completely.
        val badSchema = """{"schemaVersion":2,"revision":9,"apps":[{"id":"openride","paused":true}]}"""
        assertFalse(CatalogStore.mergeCatalogOverlay(base, badSchema).apps.first { it.id == "openride" }.paused)

        // Malformed individual entry skipped without discarding valid sibling patch.
        val mixed = """
        {
          "schemaVersion": 1,
          "revision": 6,
          "apps": [
            {"id": "grupetto", "assetRegex": "[unclosed-regex"},
            {"id": "openride", "paused": true}
          ]
        }
        """.trimIndent()
        val merged = CatalogStore.mergeCatalogOverlay(base, mixed)
        assertEquals(6, merged.revision)
        assertTrue(merged.apps.first { it.id == "openride" }.paused)
        // Grupetto kept its original working regex despite invalid overlay regex.
        assertTrue(merged.apps.first { it.id == "grupetto" }.assetRegex.matches("grupetto-v0.0.95.apk"))
    }

    @Test
    fun pausedVersionAndManagedElsewhereSuppressUpdates() {
        val app = CatalogStore.parseBakedCatalog(readRepoCatalogJson()).apps.first { it.id == "afferfree" }
            .copy(pausedVersions = setOf("v0.3.8"))
        val releases = listOf(
            ReleaseInfo("v0.3.8", "v0.3.8", "2027-01-01", "", false, "AfferFree-0.3.8.apk", "https://github.com/doudar/AfferFree/releases/download/v0.3.8/AfferFree-0.3.8.apk", 800_000L),
            ReleaseInfo("v0.3.7", "v0.3.7", "2026-12-30", "", false, "AfferFree-0.3.7.apk", "https://github.com/doudar/AfferFree/releases/download/v0.3.7/AfferFree-0.3.7.apk", 780_000L),
        )
        val status = AppUpdateEngine.evaluateApp(app, "0.3.7", 11L, releases, isInstalled = true)
        assertFalse("Paused release v0.3.8 must not trigger update", status.hasUpdate)

        val managed = AppUpdateEngine.evaluateApp(app, "0.3.3", 7L, releases, isInstalled = true, managedElsewhere = true)
        assertFalse("Managed-elsewhere app must not report hasUpdate", managed.hasUpdate)
        assertFalse(managed.isActionable)
    }

    @Test
    fun storageGuardEnforcesFloorPlusTwiceApkSize() {
        val mb = 1024L * 1024L
        // Small/unknown APK needs 500 + 150 = 650 MB
        assertEquals(650L, ApkInstaller.requiredFreeMbForDownload(0L))
        assertEquals(650L, ApkInstaller.requiredFreeMbForApprox(11))
        assertTrue(ApkInstaller.hasEnoughStorageForDownload(650 * mb, 0L))
        assertFalse(ApkInstaller.hasEnoughStorageForDownload(649 * mb, 0L))
        // Large 154 MB APK (SmartSpin2k) needs 500 + 308 = 808 MB
        assertEquals(808L, ApkInstaller.requiredFreeMbForApprox(154))
        assertEquals(822L, ApkInstaller.requiredFreeMbForDownload(161 * mb))
        assertTrue(ApkInstaller.hasEnoughStorageForDownload(825 * mb, 161 * mb))
        assertFalse(ApkInstaller.hasEnoughStorageForDownload(800 * mb, 161 * mb))
        assertEquals(108L, ApkInstaller.shortfallMbForApprox(700 * mb, 154))
        assertEquals(0L, ApkInstaller.shortfallMbForApprox(808 * mb, 154))
        assertEquals(22L, ApkInstaller.shortfallMbForDownload(800 * mb, 161 * mb))
        assertEquals(
            "Not enough free storage for SmartSpin2k (needs 808 MB free  ·  you have 700 MB). Remove an app or free up space, then try again.",
            ApkInstaller.formatStorageShortfall("SmartSpin2k", 700 * mb, expectedSizeBytes = 154 * mb),
        )
        assertEquals(
            "Not enough free storage for SmartSpin2k (needs ~808 MB free  ·  you have 700 MB). Remove an app or free up space, then try again.",
            ApkInstaller.formatStorageShortfall("SmartSpin2k", 700 * mb, approxSizeMb = 154),
        )
    }

    @Test
    fun remoteCatalogPayloadValidatorRejectsMissingOrNonArrayApps() {
        assertTrue(CatalogStore.isValidRemoteCatalogPayload("""{"schemaVersion":1,"revision":1,"apps":[]}""", 1))
        assertFalse(CatalogStore.isValidRemoteCatalogPayload("""{"schemaVersion":1,"revision":2}""", 1))
        assertFalse(CatalogStore.isValidRemoteCatalogPayload("""{"schemaVersion":1,"revision":2,"apps":{}}""", 1))
        assertFalse(CatalogStore.isValidRemoteCatalogPayload("""{"schemaVersion":2,"revision":2,"apps":[]}""", 1))
        assertFalse(CatalogStore.isValidRemoteCatalogPayload("""{"schemaVersion":1,"revision":1,"apps":[]}""", 2))
        assertFalse(CatalogStore.isValidRemoteCatalogPayload("not json", 1))
    }

    @Test
    fun signerMismatchHelperDetectsDifferentKeys() {
        val pinned = setOf("57ca10e5b2d201506c07e59d0374d9c5000d0957dd148ab0cfc5a211c2dcc0bd")
        assertFalse(AppUpdateEngine.isSignerMismatch(pinned, pinned))
        assertTrue(AppUpdateEngine.isSignerMismatch(setOf("deadbeef"), pinned))
        assertFalse(AppUpdateEngine.isSignerMismatch(emptySet(), pinned))
    }

    @Test
    fun overlayCanPatchApproxSizeMbAndClampsBounds() {
        val base = CatalogStore.parseBakedCatalog(readRepoCatalogJson())
        val overlay = """
        {
          "schemaVersion": 1,
          "revision": 2,
          "apps": [
            {"id": "smartspin2k", "approxSizeMb": 180},
            {"id": "openride", "approxSizeMb": -50},
            {"id": "grupetto", "approxSizeMb": 99999}
          ]
        }
        """.trimIndent()
        val merged = CatalogStore.mergeCatalogOverlay(base, overlay)
        val byId = merged.apps.associateBy { it.id }
        assertEquals(180, byId["smartspin2k"]!!.approxSizeMb)
        assertEquals(0, byId["openride"]!!.approxSizeMb)
        assertEquals(10_000, byId["grupetto"]!!.approxSizeMb)
    }

    @Test
    fun uninstallGuardAllowsCommunityAppsAndBlocksSelfPelotonAndSystem() {
        val self = CatalogStore.bikeStudioSelfApp.packageName
        assertTrue(ApkInstaller.canOfferUninstall("org.smarttube.stable", self))
        assertTrue(ApkInstaller.canOfferUninstall("com.smartspin2k.app", self))
        assertFalse(ApkInstaller.canOfferUninstall("org.smarttube.stable", self, isSystemApp = true))
        assertFalse(ApkInstaller.canOfferUninstall(self, self))
        assertFalse(ApkInstaller.canOfferUninstall("com.peloton.activity", self))
        assertFalse(ApkInstaller.canOfferUninstall("com.onepeloton.systempluginui", self))
        assertFalse(ApkInstaller.canOfferUninstall("com.android.settings", self))
        assertFalse(ApkInstaller.canOfferUninstall("", self))

        // Tailored removal warnings protect rider history, Aurora Store, and paid apps
        assertTrue(
            GetAppsDialogController.removalWarningFor(AppCatalog.PKG_OPENRIDE, "OpenRide", isCatalogApp = true, paidApp = false)
                .contains("ride history"),
        )
        assertTrue(
            GetAppsDialogController.removalWarningFor(AppCatalog.PKG_AURORA, "Aurora Store", isCatalogApp = true, paidApp = false)
                .contains("Netflix"),
        )
        assertTrue(
            GetAppsDialogController.removalWarningFor(AppCatalog.PKG_QZ, "QZ", isCatalogApp = false, paidApp = true)
                .contains("paid app"),
        )
        assertTrue(
            GetAppsDialogController.removalWarningFor("org.smarttube.stable", "SmartTube", isCatalogApp = true, paidApp = false)
                .contains("Get Apps"),
        )
    }
}
