package io.github.jimbasilio.bikestudio

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sign
import kotlin.random.Random

class AppUpdateEngineTest {

    @Test
    fun versionComparisonHandlesPrefixedAndSuffixedVersions() {
        assertTrue(AppUpdateEngine.compareVersions("v0.0.70", "v0.0.68") > 0)
        assertTrue(AppUpdateEngine.compareVersions("v0.0.68", "v0.0.70") < 0)
        assertEquals(0, AppUpdateEngine.compareVersions("v1.4.0", "1.4.0-real"))
        assertEquals(0, AppUpdateEngine.compareVersions("2.0", "v2.0.0"))
        assertTrue(AppUpdateEngine.compareVersions("v2.1.0-beta.1", "2.0.0") > 0)
        assertNull(AppUpdateEngine.parseVersionParts("issue100-test-2"))
        assertEquals(0, AppUpdateEngine.compareVersions("issue100-test-2", "1.4.0-real"))
    }

    @Test
    fun versionComparisonOrdersPrereleasesBelowStableWhileIgnoringBuildFlavors() {
        // Real-world OpenRide case: installed 1.6.0-rc4-real must upgrade to stable v1.6.0
        assertTrue(AppUpdateEngine.compareVersions("v1.6.0", "1.6.0-rc4-real") > 0)
        assertTrue(AppUpdateEngine.compareVersions("1.6.0-rc4-real", "v1.6.0") < 0)
        assertEquals(0, AppUpdateEngine.compareVersions("v1.6.0-rc.4", "1.6.0-rc4-real"))
        assertEquals(0, AppUpdateEngine.compareVersions("1.6.0-rc.4-real", "1.6.0-rc4-real"))
        assertEquals(0, AppUpdateEngine.compareVersions("v1.6.0-RC.4", "1.6.0-rc4"))
        assertTrue(AppUpdateEngine.compareVersions("v1.6.0-rc.10", "v1.6.0-rc.2") > 0)
        assertTrue(AppUpdateEngine.compareVersions("v1.6.0-rc.1", "v1.6.0-rc") > 0)
        assertTrue(AppUpdateEngine.compareVersions("v1.6.0-rc.4", "v1.5.0-rc1") > 0)
        assertTrue(AppUpdateEngine.compareVersions("1.6.0-rc4-real", "1.5.1") > 0)

        // Bike Studio beta and local dev builds upgrade to matching stable release
        assertTrue(AppUpdateEngine.compareVersions("v0.11.1", "0.11.1-beta.1") > 0)
        assertTrue(AppUpdateEngine.compareVersions("0.11.1-beta.2", "0.11.1-beta.1") > 0)
        assertTrue(AppUpdateEngine.compareVersions("0.11.1-beta.1", "v0.11.0") > 0)
        assertTrue(AppUpdateEngine.compareVersions("v0.11.0", "0.11.0-dev.1daae6a") > 0)
        assertEquals(0, AppUpdateEngine.compareVersions("0.11.0-dev.aaa", "0.11.0-dev.bbb"))

        // Pre-release rank chain
        val chain = listOf(
            "1.0.0-dev.1",
            "1.0.0-alpha.1",
            "1.0.0-beta.1",
            "1.0.0-pre.1",
            "1.0.0-rc.1",
            "1.0.0",
        )
        for (i in 0 until chain.lastIndex) {
            assertTrue("${chain[i]} < ${chain[i + 1]}", AppUpdateEngine.compareVersions(chain[i], chain[i + 1]) < 0)
        }
        assertEquals(0, AppUpdateEngine.compareVersions("1.0.0-pre.1", "1.0.0-preview.1"))

        // Build-flavor and metadata suffixes stay equal to stable release
        assertEquals(0, AppUpdateEngine.compareVersions("v0.3.3", "0.3.3-usb-debug"))
        assertEquals(0, AppUpdateEngine.compareVersions("v0.3.3", "0.3.3-test-key"))
        assertEquals(0, AppUpdateEngine.compareVersions("v0.3.3", "0.3.3-signed"))
        assertEquals(0, AppUpdateEngine.compareVersions("v0.3.3", "0.3.3-release"))
        assertEquals(0, AppUpdateEngine.compareVersions("1.0.0+20261223", "1.0.0"))
        assertEquals(0, AppUpdateEngine.compareVersions("1.6.0-rc.04", "1.6.0-rc.4"))

        // Huge timestamps or integer overflow in numeric tokens never crash
        assertTrue(AppUpdateEngine.compareVersions("1.0.0", "1.0.0-dev.20261223143000") > 0)
        assertTrue(AppUpdateEngine.compareVersions("1.0.0-rc.20261223143001", "1.0.0-rc.20261223143000") > 0)
        assertNull(AppUpdateEngine.parseVersionParts("v999999999999.0.0"))
    }

    @Test
    fun versionComparatorIsAntisymmetricTransitiveAndDeterministic() {
        val versions = listOf(
            "0.0.85",
            "v0.11.0-dev.1daae6a",
            "0.11.0",
            "0.11.1-alpha.1",
            "0.11.1-beta.1",
            "0.11.1-beta.2",
            "0.11.1-beta.10",
            "0.11.1-pre.1",
            "0.11.1-preview.1",
            "0.11.1-rc",
            "0.11.1-rc.1",
            "0.11.1",
            "1.4.0-real",
            "v1.4.0",
            "1.6",
            "1.6.0-rc.2",
            "1.6.0-rc4-real",
            "v1.6.0-rc.4",
            "1.6.0-rc.10",
            "1.6.0-real",
            "v1.6.0",
            "1.6.0+build.9",
        )
        val parsed = versions.map { AppUpdateEngine.parseVersion(it)!! }
        for (a in parsed) {
            assertEquals(0, AppUpdateEngine.compareParsed(a, a))
            for (b in parsed) {
                val ab = AppUpdateEngine.compareParsed(a, b).sign
                val ba = AppUpdateEngine.compareParsed(b, a).sign
                assertEquals(-ab, ba)
                for (c in parsed) {
                    val bc = AppUpdateEngine.compareParsed(b, c).sign
                    val ac = AppUpdateEngine.compareParsed(a, c).sign
                    if (ab >= 0 && bc >= 0) assertTrue(ac >= 0)
                    if (ab > 0 && bc >= 0) assertTrue(ac > 0)
                    if (ab >= 0 && bc > 0) assertTrue(ac > 0)
                }
            }
        }

        val canonical = parsed.sortedWith(AppUpdateEngine::compareParsed)
        val rng = Random(42)
        repeat(10) {
            assertEquals(canonical, parsed.shuffled(rng).sortedWith(AppUpdateEngine::compareParsed))
        }
    }

    @Test
    fun evaluateAppOffersStableUpdateOverInstalledRcBuild() {
        val openRide = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_OPENRIDE }
        val releases = listOf(
            ReleaseInfo(
                tagName = "v1.6.0",
                title = "OpenRide 1.6.0",
                publishedDate = "2026-12-23",
                body = "- Seven-zone power gauge",
                prerelease = false,
                apkName = "openride-real-13.apk",
                apkDownloadUrl = "https://github.com/digitalducktape/openride/releases/download/v1.6.0/openride-real-13.apk",
                apkSizeBytes = 102955694,
            ),
            ReleaseInfo(
                tagName = "v1.5.0",
                title = "OpenRide 1.5.0",
                publishedDate = "2026-12-20",
                body = "- Older release",
                prerelease = false,
                apkName = "openride-real-12.apk",
                apkDownloadUrl = "https://github.com/digitalducktape/openride/releases/download/v1.5.0/openride-real-12.apk",
                apkSizeBytes = 102509726,
            ),
        )

        val rcStatus = AppUpdateEngine.evaluateApp(openRide, "1.6.0-rc4-real", 12L, releases)
        assertTrue(rcStatus.hasUpdate)
        assertEquals("v1.6.0", rcStatus.latestRelease?.tagName)
        assertEquals(listOf("v1.6.0"), rcStatus.newerReleases.map { it.tagName })

        val stableStatus = AppUpdateEngine.evaluateApp(openRide, "1.6.0-real", 13L, releases)
        assertFalse(stableStatus.hasUpdate)
        assertTrue(stableStatus.newerReleases.isEmpty())
    }

    @Test
    fun downloadUrlAllowlistEnforcesGithubHttpsOnly() {
        assertTrue(AppUpdateEngine.isAllowedDownloadUrl("https://github.com/doudar/grupetto/releases/download/v0.0.70/grupetto-v0.0.70.apk"))
        assertTrue(AppUpdateEngine.isAllowedDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/12345"))
        assertTrue(AppUpdateEngine.isAllowedDownloadUrl("https://release-assets.githubusercontent.com/abc.apk"))
        assertFalse(AppUpdateEngine.isAllowedDownloadUrl("http://github.com/doudar/grupetto/releases/download/v0.0.70/grupetto.apk"))
        assertFalse(AppUpdateEngine.isAllowedDownloadUrl("https://evil.example.com/grupetto.apk"))
        assertFalse(AppUpdateEngine.isAllowedDownloadUrl("https://github.com.evil.com/grupetto.apk"))
    }

    @Test
    fun parseReleasesFiltersDraftsPrereleasesAndNonApkAssets() {
        val sampleJson = """
            [
              {
                "tag_name": "v1.5.0-rc1",
                "name": "OpenRide 1.5 RC1",
                "draft": false,
                "prerelease": true,
                "published_at": "2026-12-19T01:00:00Z",
                "body": "- Beta tweak",
                "assets": [
                  {"name": "openride-real-12.apk", "size": 10000, "browser_download_url": "https://github.com/digitalducktape/openride/releases/download/v1.5.0-rc1/openride-real-12.apk"}
                ]
              },
              {
                "tag_name": "v1.4.0",
                "name": "OpenRide 1.4",
                "draft": false,
                "prerelease": false,
                "published_at": "2026-12-06T22:59:56Z",
                "body": "### Highlights\n- Floating mini-modal\n- See [docs](https://example.com)",
                "assets": [
                  {"name": "floating-bubble.png", "size": 500, "browser_download_url": "https://github.com/digitalducktape/openride/releases/download/v1.4.0/floating-bubble.png"},
                  {"name": "openride-real-11.apk", "size": 12345678, "browser_download_url": "https://github.com/digitalducktape/openride/releases/download/v1.4.0/openride-real-11.apk"}
                ]
              },
              {
                "tag_name": "v9.9.9",
                "draft": true,
                "prerelease": false,
                "published_at": "2026-12-20T00:00:00Z",
                "body": "secret draft",
                "assets": []
              }
            ]
        """.trimIndent()

        val regex = Regex("^openride-real-.*\\.apk$", RegexOption.IGNORE_CASE)
        val stableOnly = AppUpdateEngine.parseReleasesJson(sampleJson, regex, includePrereleases = false)
        assertEquals(1, stableOnly.size)
        assertEquals("v1.4.0", stableOnly[0].tagName)
        assertEquals("openride-real-11.apk", stableOnly[0].apkName)
        assertEquals("2026-12-06", stableOnly[0].publishedDate)

        val withPre = AppUpdateEngine.parseReleasesJson(sampleJson, regex, includePrereleases = true)
        assertEquals(2, withPre.size)
        assertEquals("v1.5.0-rc1", withPre[0].tagName)
    }

    @Test
    fun evaluateAppCollectsAllIntermediateChangelogsNewestFirst() {
        val grupetto = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_GRUPETTO }
        val releases = listOf(
            ReleaseInfo("v0.0.68", "v0.0.68", "2026-12-07", "Older", false, "grupetto-v0.0.68.apk", "https://github.com/doudar/grupetto/releases/download/v0.0.68/grupetto-v0.0.68.apk", 100),
            ReleaseInfo("v0.0.70", "v0.0.70", "2026-12-18", "- Add watch HR", false, "grupetto-v0.0.70.apk", "https://github.com/doudar/grupetto/releases/download/v0.0.70/grupetto-v0.0.70.apk", 200),
            ReleaseInfo("v0.0.69", "v0.0.69", "2026-12-18", "- Fix BLE race", false, "grupetto-v0.0.69.apk", "https://github.com/doudar/grupetto/releases/download/v0.0.69/grupetto-v0.0.69.apk", 150),
        )

        val status = AppUpdateEngine.evaluateApp(grupetto, "v0.0.68", 70, releases)
        assertTrue(status.hasUpdate)
        assertEquals("v0.0.70", status.latestRelease?.tagName)
        assertEquals(listOf("v0.0.70", "v0.0.69"), status.newerReleases.map { it.tagName })

        val combined = AppUpdateEngine.formatCombinedChangelog(status.newerReleases)
        assertTrue(combined.contains("v0.0.70  ·  2026-12-18"))
        assertTrue(combined.contains("• Add watch HR"))
        assertTrue(combined.contains("v0.0.69  ·  2026-12-18"))
        assertTrue(combined.contains("• Fix BLE race"))
    }

    @Test
    fun batchUpgradeAlwaysPlacesSelfUpdateLast() {
        val selfApp = AppUpdateEngine.defaultTrackedApps.first { it.isSelf }
        val grupetto = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_GRUPETTO }
        val openRide = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_OPENRIDE }

        val relSelf = ReleaseInfo("v2.1.0", "v2.1.0", "2026-12-18", "New", false, "bike-studio-v2.1.0.apk", "https://github.com/jimbasilio/bike-studio/releases/download/v2.1.0/bike-studio-v2.1.0.apk", 100)
        val relGrup = ReleaseInfo("v0.0.70", "v0.0.70", "2026-12-18", "New", false, "grupetto-v0.0.70.apk", "https://github.com/doudar/grupetto/releases/download/v0.0.70/grupetto-v0.0.70.apk", 100)
        val relOpen = ReleaseInfo("v1.4.0", "v1.4.0", "2026-12-06", "Current", false, "openride-real-11.apk", "https://github.com/digitalducktape/openride/releases/download/v1.4.0/openride-real-11.apk", 100)

        val statuses = listOf(
            AppUpdateEngine.evaluateApp(selfApp, "2.0.0", 2, listOf(relSelf)),
            AppUpdateEngine.evaluateApp(openRide, "1.4.0-real", 11, listOf(relOpen)),
            AppUpdateEngine.evaluateApp(grupetto, "v0.0.68", 70, listOf(relGrup)),
        )

        val ordered = AppUpdateEngine.orderForBatchUpgrade(statuses)
        assertEquals(listOf(AppCatalog.PKG_GRUPETTO, selfApp.packageName), ordered.map { it.app.packageName })
    }

    @Test
    fun formatChangelogCleansMarkdownIntoReadableBullets() {
        val raw = "## Grupetto Release v0.0.70\n\n**Version:** `v0.0.70`\n\n### Changes\n- Added [BLE HR](https://github.com/doudar/grupetto/pull/131)\n* Fixed startup race\n"
        val formatted = AppUpdateEngine.formatChangelog(raw)
        assertFalse(formatted.contains("**"))
        assertFalse(formatted.contains("##"))
        assertFalse(formatted.contains("https://"))
        assertTrue(formatted.contains("• Added BLE HR"))
        assertTrue(formatted.contains("• Fixed startup race"))
    }

    @Test
    fun explainInstallFailureClarifiesSigningMismatch() {
        val msg = ApkInstaller.explainInstallFailure(
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package signatures do not match",
            "Grupetto",
        )
        assertTrue(msg.contains("another source"))
        assertTrue(msg.contains("signed differently"))
        assertTrue(msg.contains("Grupetto"))
    }

    @Test
    fun afferFreeAssetMatchingHandlesTestKeyAndReleaseApks() {
        val afferFree = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_AFFERFREE }
        val sampleJson = """
            [
              {
                "tag_name": "v0.3.0",
                "name": "AfferFree v0.3.0",
                "draft": false,
                "prerelease": false,
                "published_at": "2026-12-19T22:00:00Z",
                "body": "- Bike+ USB and Original Bike SensorData",
                "assets": [
                  {"name": "AfferFree-0.3.0-cli.zip", "size": 965423, "browser_download_url": "https://github.com/doudar/AfferFree/releases/download/v0.3.0/AfferFree-0.3.0-cli.zip"},
                  {"name": "AfferFree-0.3.0-client.aar", "size": 12414, "browser_download_url": "https://github.com/doudar/AfferFree/releases/download/v0.3.0/AfferFree-0.3.0-client.aar"},
                  {"name": "AfferFree-0.3.0-test-key.apk", "size": 710229, "browser_download_url": "https://github.com/doudar/AfferFree/releases/download/v0.3.0/AfferFree-0.3.0-test-key.apk"}
                ]
              },
              {
                "tag_name": "v0.2.1",
                "name": "AfferFree v0.2.1",
                "draft": false,
                "prerelease": true,
                "published_at": "2026-12-19T17:16:00Z",
                "body": "- USB Host preview",
                "assets": [
                  {"name": "AfferFree-0.2.1-usb-debug.apk", "size": 920671, "browser_download_url": "https://github.com/doudar/AfferFree/releases/download/v0.2.1/AfferFree-0.2.1-usb-debug.apk"}
                ]
              }
            ]
        """.trimIndent()

        val stable = AppUpdateEngine.parseReleasesJson(sampleJson, afferFree.assetRegex, includePrereleases = false, prereleaseAssetRegex = afferFree.prereleaseAssetRegex)
        assertEquals(1, stable.size)
        assertEquals("AfferFree-0.3.0-test-key.apk", stable[0].apkName)

        val withPre = AppUpdateEngine.parseReleasesJson(sampleJson, afferFree.assetRegex, includePrereleases = true, prereleaseAssetRegex = afferFree.prereleaseAssetRegex)
        assertEquals(2, withPre.size)
        assertEquals("AfferFree-0.3.0-test-key.apk", withPre[0].apkName)
        assertEquals("AfferFree-0.2.1-usb-debug.apk", withPre[1].apkName)
    }

    @Test
    fun evaluateAppSupportsFreshInstallWithoutTriggeringUpdateBadge() {
        val afferFree = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_AFFERFREE }
        val rel = ReleaseInfo("v0.3.0", "v0.3.0", "2026-12-20", "- Initial USB release", false, "AfferFree-0.3.0-usb-release.apk", "https://github.com/doudar/AfferFree/releases/download/v0.3.0/AfferFree-0.3.0-usb-release.apk", 850000)

        val status = AppUpdateEngine.evaluateApp(afferFree, "", 0L, listOf(rel), isInstalled = false)
        assertFalse(status.isInstalled)
        assertFalse(status.hasUpdate)
        assertTrue(status.canFreshInstall)
        assertTrue(status.isActionable)
        assertEquals("v0.3.0", status.latestRelease?.tagName)
        assertTrue(AppUpdateEngine.orderForBatchUpgrade(listOf(status)).isEmpty())
    }

    @Test
    fun trackedAppMinSdkBoundariesGateAndroid7To10Correctly() {
        val openRide = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_OPENRIDE }
        val afferFree = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_AFFERFREE }
        val grupetto = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_GRUPETTO }
        val self = AppUpdateEngine.defaultTrackedApps.first { it.isSelf }

        // API 24–25 (Android 7): OpenRide & AfferFree unsupported; Grupetto & Bike Studio supported
        assertFalse(openRide.isSupportedOn(24))
        assertFalse(openRide.isSupportedOn(25))
        assertFalse(afferFree.isSupportedOn(24))
        assertFalse(afferFree.isSupportedOn(25))
        assertTrue(grupetto.isSupportedOn(24))
        assertTrue(self.isSupportedOn(24))

        // API 26–28 (Android 8–9): AfferFree becomes supported; OpenRide still requires 29
        assertTrue(afferFree.isSupportedOn(26))
        assertTrue(afferFree.isSupportedOn(28))
        assertFalse(openRide.isSupportedOn(28))

        // API 29+ (Android 10+): all four supported
        assertTrue(openRide.isSupportedOn(29))
        assertEquals("Android 10", openRide.minAndroidLabel())
        assertEquals("Android 8", afferFree.minAndroidLabel())

        // Unsupported status can never report hasUpdate / canFreshInstall / isActionable
        val rel = ReleaseInfo("v1.5.0", "v1.5.0", "2026-12-20", "notes", false, "openride-real-12.apk", "https://github.com/digitalducktape/openride/releases/download/v1.5.0/openride-real-12.apk", 1000)
        val unsupported = AppUpdateStatus(
            app = openRide,
            installedVersion = "",
            installedVersionCode = 0L,
            latestRelease = rel,
            newerReleases = listOf(rel),
            isInstalled = false,
            isUnsupported = true,
        )
        assertFalse(unsupported.hasUpdate)
        assertFalse(unsupported.canFreshInstall)
        assertFalse(unsupported.isActionable)
    }

    @Test
    fun afferFreeOnlyShowsInUpdatesWhenAlreadyInstalled() {
        val afferFree = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_AFFERFREE }
        val openRide = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_OPENRIDE }
        val grupetto = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_GRUPETTO }
        val self = AppUpdateEngine.defaultTrackedApps.first { it.isSelf }

        assertTrue(afferFree.onlyIfInstalled)
        assertFalse(openRide.onlyIfInstalled)
        assertFalse(grupetto.onlyIfInstalled)
        assertFalse(self.onlyIfInstalled)
    }

    @Test
    fun formatChangelogStripsFullChangelogAndTrailingPrUrls() {
        val raw = """
            ## What's Changed
            - Faster 700c vector wheel animation by @jimbasilio in https://github.com/jimbasilio/bike-studio/pull/12
            - Long-press any app tile for App info

            **Full Changelog**: https://github.com/jimbasilio/bike-studio/compare/v0.9.5...v0.9.6
        """.trimIndent()

        val formatted = AppUpdateEngine.formatChangelog(raw)
        assertFalse(formatted.contains("Full Changelog", ignoreCase = true))
        assertFalse(formatted.contains("https://github.com/"))
        assertTrue(formatted.contains("• Faster 700c vector wheel animation"))
        assertTrue(formatted.contains("• Long-press any app tile for App info"))
    }

    @Test
    fun shouldClearTerminalStateWhenFailedAppIsUninstalledOrReplaced() {
        val before = PackageSnapshot(versionCode = 21, lastUpdateTime = 1_000L)
        val failedInstalled = InstallProgress.Failed(
            packageName = AppCatalog.PKG_AFFERFREE,
            displayName = "AfferFree",
            message = "Security check failed — installed AfferFree was signed differently than this official release.",
            packageSnapshot = before,
        )

        // Same installed package -> keep error visible
        assertFalse(ApkInstaller.shouldClearTerminalState(failedInstalled, before))
        // User uninstalled the app -> stale error must clear
        assertTrue(ApkInstaller.shouldClearTerminalState(failedInstalled, null))
        // User upgraded the app externally -> stale error must clear
        assertTrue(ApkInstaller.shouldClearTerminalState(failedInstalled, PackageSnapshot(31, 2_000L)))
        // Same version reinstalled (e.g. different signing key, new lastUpdateTime) -> stale error must clear
        assertTrue(ApkInstaller.shouldClearTerminalState(failedInstalled, PackageSnapshot(21, 2_000L)))

        // Failed fresh install (not installed before) stays while still not installed, clears once installed
        val failedFresh = InstallProgress.Failed(
            packageName = AppCatalog.PKG_AFFERFREE,
            displayName = "AfferFree",
            message = "Download failed",
            packageSnapshot = null,
        )
        assertFalse(ApkInstaller.shouldClearTerminalState(failedFresh, null))
        assertTrue(ApkInstaller.shouldClearTerminalState(failedFresh, PackageSnapshot(31, 3_000L)))

        // Succeeded banner stays while post-install snapshot matches, clears if subsequently uninstalled
        val succeeded = InstallProgress.Succeeded(
            packageName = AppCatalog.PKG_AFFERFREE,
            displayName = "AfferFree",
            version = "v0.3.1",
            packageSnapshot = PackageSnapshot(31, 3_000L),
        )
        assertFalse(ApkInstaller.shouldClearTerminalState(succeeded, PackageSnapshot(31, 3_000L)))
        assertTrue(ApkInstaller.shouldClearTerminalState(succeeded, null))

        // Active/idle states are never cleared by package reconciliation
        assertFalse(ApkInstaller.shouldClearTerminalState(InstallProgress.Idle, null))
        assertFalse(
            ApkInstaller.shouldClearTerminalState(
                InstallProgress.AwaitingConfirmation(AppCatalog.PKG_AFFERFREE, "AfferFree", "v0.3.1"),
                null,
            ),
        )
    }

    @Test
    fun shouldHandleInstallBroadcastFiltersOtherInstancesStaleAndDuplicatePrompts() {
        val owner = "installer-A"
        val other = "installer-B"
        val invalid = PackageInstaller.SessionInfo.INVALID_ID

        // Owning installer with matching active session handles initial confirmation
        assertTrue(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = 42,
                receivedSessionId = 42,
                confirmedSessionId = invalid,
                status = PackageInstaller.STATUS_PENDING_USER_ACTION,
            ),
        )

        // Second StudioActivity instance in same process must ignore broadcast
        assertFalse(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = other,
                receivedInstallerId = owner,
                activeSessionId = 42,
                receivedSessionId = 42,
                confirmedSessionId = invalid,
                status = PackageInstaller.STATUS_PENDING_USER_ACTION,
            ),
        )

        // Duplicate confirmation prompt for the same session is suppressed
        assertFalse(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = 42,
                receivedSessionId = 42,
                confirmedSessionId = 42,
                status = PackageInstaller.STATUS_PENDING_USER_ACTION,
            ),
        )

        // Terminal result (success/failure/abort) for that confirmed session is still handled
        assertTrue(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = 42,
                receivedSessionId = 42,
                confirmedSessionId = 42,
                status = PackageInstaller.STATUS_SUCCESS,
            ),
        )

        // Stale broadcast for a different session or when idle is ignored
        assertFalse(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = 42,
                receivedSessionId = 19,
                confirmedSessionId = invalid,
                status = PackageInstaller.STATUS_PENDING_USER_ACTION,
            ),
        )
        assertFalse(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = invalid,
                receivedSessionId = 42,
                confirmedSessionId = invalid,
                status = PackageInstaller.STATUS_SUCCESS,
            ),
        )
        assertFalse(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = invalid,
                receivedSessionId = 42,
                confirmedSessionId = invalid,
                status = PackageInstaller.STATUS_FAILURE,
            ),
        )

        // Terminal abort/failure after confirmation is still handled
        assertTrue(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = 42,
                receivedSessionId = 42,
                confirmedSessionId = 42,
                status = PackageInstaller.STATUS_FAILURE_ABORTED,
            ),
        )
        assertTrue(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = 42,
                receivedSessionId = 42,
                confirmedSessionId = 42,
                status = PackageInstaller.STATUS_FAILURE_CONFLICT,
            ),
        )

        // Missing session ID extra with matching owner & active session still passes
        assertTrue(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = 42,
                receivedSessionId = invalid,
                confirmedSessionId = invalid,
                status = PackageInstaller.STATUS_PENDING_USER_ACTION,
            ),
        )

        // New session after a previously confirmed session is allowed to prompt
        assertTrue(
            ApkInstaller.shouldHandleInstallBroadcast(
                expectedInstallerId = owner,
                receivedInstallerId = owner,
                activeSessionId = 43,
                receivedSessionId = 43,
                confirmedSessionId = 42,
                status = PackageInstaller.STATUS_PENDING_USER_ACTION,
            ),
        )
    }

    @Test
    fun formatSelfUpdateToastOnlyMatchesSuccessfulSelfUpdate() {
        val selfPkg = "io.github.jimbasilio.bikestudio"
        assertEquals(
            "Bike Studio updated to v0.9.11",
            ApkInstaller.formatSelfUpdateToast(PackageInstaller.STATUS_SUCCESS, selfPkg, selfPkg, "v0.9.11"),
        )
        assertEquals(
            "Bike Studio updated",
            ApkInstaller.formatSelfUpdateToast(PackageInstaller.STATUS_SUCCESS, selfPkg, selfPkg, ""),
        )
        assertNull(
            ApkInstaller.formatSelfUpdateToast(PackageInstaller.STATUS_FAILURE, selfPkg, selfPkg, "v0.9.11"),
        )
        assertEquals(
            "Bike Studio updated",
            ApkInstaller.formatSelfUpdateToast(PackageInstaller.STATUS_SUCCESS, selfPkg, selfPkg, null),
        )
        assertNull(
            ApkInstaller.formatSelfUpdateToast(PackageInstaller.STATUS_FAILURE_ABORTED, selfPkg, selfPkg, "v0.9.11"),
        )
        assertNull(
            ApkInstaller.formatSelfUpdateToast(PackageInstaller.STATUS_SUCCESS, AppCatalog.PKG_GRUPETTO, selfPkg, "v0.0.70"),
        )
    }

    @Test
    fun isValidSelfUpdateColdStartRejectsSpoofedOrStaleIntents() {
        val invalid = PackageInstaller.SessionInfo.INVALID_ID
        assertTrue(ApkInstaller.isValidSelfUpdateColdStart("nonce-1", "nonce-1", 42, 42))
        assertTrue(ApkInstaller.isValidSelfUpdateColdStart("nonce-1", "nonce-1", 42, invalid))
        assertFalse(ApkInstaller.isValidSelfUpdateColdStart("nonce-1", "wrong", 42, 42))
        assertFalse(ApkInstaller.isValidSelfUpdateColdStart("nonce-1", null, 42, 42))
        assertFalse(ApkInstaller.isValidSelfUpdateColdStart(null, "nonce-1", 42, 42))
        assertFalse(ApkInstaller.isValidSelfUpdateColdStart("", "", 42, 42))
        assertFalse(ApkInstaller.isValidSelfUpdateColdStart("nonce-1", "nonce-1", invalid, 42))
        assertFalse(ApkInstaller.isValidSelfUpdateColdStart("nonce-1", "nonce-1", 42, 99))
    }

    @Test
    fun downloadFailuresAreExplainedWithoutTechnicalText() {
        val ssl = ApkInstaller.describeDownloadFailure(
            javax.net.ssl.SSLHandshakeException("java.security.cert.CertPathValidatorException: Trust anchor not found"),
        )
        assertTrue(ssl.contains("date and time"))
        assertFalse(ssl.contains("java."))
        assertTrue(ApkInstaller.describeDownloadFailure(java.net.UnknownHostException("Unable to resolve host")).contains("Wi-Fi"))
        assertTrue(ApkInstaller.describeDownloadFailure(java.io.IOException("write failed: ENOSPC (No space left)")).contains("storage"))
        assertEquals("Install cancelled for safety.", ApkInstaller.describeDownloadFailure(SecurityException("Install cancelled for safety.")))
    }

    @Test
    fun betaChannelIncludesPrereleaseTagsAndAvoidsDowngradesWhenTurnedOff() {
        val json = """
            [
              {
                "tag_name": "v0.11.6",
                "name": "v0.11.6",
                "draft": false,
                "prerelease": false,
                "published_at": "2027-01-03T10:00:00Z",
                "body": "Stable hotfix",
                "assets": [
                  {"name": "bike-studio-v0.11.6.apk", "browser_download_url": "https://github.com/jimbasilio/bike-studio/releases/download/v0.11.6/bike-studio-v0.11.6.apk", "size": 900000}
                ]
              },
              {
                "tag_name": "v0.12.0-beta.2",
                "name": "v0.12.0-beta.2",
                "draft": false,
                "prerelease": false,
                "published_at": "2027-01-02T10:00:00Z",
                "body": "Unflagged beta tag",
                "assets": [
                  {"name": "bike-studio-v0.12.0-beta.2.apk", "browser_download_url": "https://github.com/jimbasilio/bike-studio/releases/download/v0.12.0-beta.2/bike-studio-v0.12.0-beta.2.apk", "size": 950000}
                ]
              },
              {
                "tag_name": "v0.12.0-beta.1",
                "name": "v0.12.0-beta.1",
                "draft": false,
                "prerelease": true,
                "published_at": "2027-01-01T10:00:00Z",
                "body": "First beta",
                "assets": [
                  {"name": "bike-studio-v0.12.0-beta.1.apk", "browser_download_url": "https://github.com/jimbasilio/bike-studio/releases/download/v0.12.0-beta.1/bike-studio-v0.12.0-beta.1.apk", "size": 940000}
                ]
              }
            ]
        """.trimIndent()
        val app = AppUpdateEngine.defaultTrackedApps.first { it.isSelf }

        // Stable-only channel ignores both prerelease=true and unflagged -beta tags
        val stableReleases = AppUpdateEngine.parseReleasesJson(json, app.assetRegex, includePrereleases = false)
        assertEquals(listOf("v0.11.6"), stableReleases.map { it.tagName })

        // Beta channel includes both and ranks v0.12.0-beta.2 above the newer-dated v0.11.6 hotfix
        val betaReleases = AppUpdateEngine.parseReleasesJson(json, app.assetRegex, includePrereleases = true)
        assertTrue(betaReleases.first { it.tagName == "v0.12.0-beta.2" }.prerelease)
        val fromStable = AppUpdateEngine.evaluateApp(app, "0.11.5", 19L, betaReleases)
        assertTrue(fromStable.hasUpdate)
        assertEquals("v0.12.0-beta.2", fromStable.latestRelease?.tagName)

        // Turning beta OFF while on v0.12.0-beta.1 never offers a downgrade to v0.11.6
        val onBetaStableOnly = AppUpdateEngine.evaluateApp(app, "0.12.0-beta.1", 20L, stableReleases)
        assertFalse(onBetaStableOnly.hasUpdate)
        assertTrue(AppUpdateEngine.isPrereleaseVersion("0.12.0-beta.1"))
        assertFalse(AppUpdateEngine.isPrereleaseVersion("0.11.6"))
    }

    @Test
    fun versionOrderingCoversBetaRcAndNumericBetaSequence() {
        val sequence = listOf(
            "0.11.5",
            "0.12.0-beta.1",
            "0.12.0-beta.2",
            "0.12.0-beta.10",
            "0.12.0-rc.1",
            "0.12.0",
        )
        for (i in 0 until sequence.lastIndex) {
            assertTrue(
                "Expected ${sequence[i + 1]} > ${sequence[i]}",
                AppUpdateEngine.compareVersions(sequence[i + 1], sequence[i]) > 0,
            )
        }
        assertEquals(0, AppUpdateEngine.compareVersions("v1.7.0-rc.2", "1.7.0-rc2"))
    }

    @Test
    fun abiSelectionPrefersInstalledAndDeviceAbiAndRejectsIncompatibleBuilds() {
        val smartTube = AppUpdateEngine.defaultTrackedApps.first { it.packageName == "org.smarttube.stable" }
        val json = """
            [
              {
                "tag_name": "33.07",
                "draft": false,
                "prerelease": true,
                "published_at": "2027-01-02T00:00:00Z",
                "body": "Beta build (different package ID)",
                "assets": [
                  {"name": "SmartTube_beta_33.07_arm64-v8a.apk", "browser_download_url": "https://github.com/yuliskov/SmartTube/releases/download/33.07/SmartTube_beta_33.07_arm64-v8a.apk", "size": 100}
                ]
              },
              {
                "tag_name": "33.07s",
                "draft": false,
                "prerelease": false,
                "published_at": "2027-01-01T00:00:00Z",
                "body": "Stable build",
                "assets": [
                  {"name": "SmartTube_stable_33.07_x86.apk", "browser_download_url": "https://github.com/yuliskov/SmartTube/releases/download/33.07s/SmartTube_stable_33.07_x86.apk", "size": 100},
                  {"name": "SmartTube_stable_33.07_arm64-v8a.apk", "browser_download_url": "https://github.com/yuliskov/SmartTube/releases/download/33.07s/SmartTube_stable_33.07_arm64-v8a.apk", "size": 100},
                  {"name": "SmartTube_stable_33.07_armeabi-v7a.apk", "browser_download_url": "https://github.com/yuliskov/SmartTube/releases/download/33.07s/SmartTube_stable_33.07_armeabi-v7a.apk", "size": 100},
                  {"name": "SmartTube_stable_33.07_universal.apk", "browser_download_url": "https://github.com/yuliskov/SmartTube/releases/download/33.07s/SmartTube_stable_33.07_universal.apk", "size": 100}
                ]
              }
            ]
        """.trimIndent()

        // Even with beta enabled, SmartTube_beta_* must never match org.smarttube.stable
        val arm64Releases = AppUpdateEngine.parseReleasesJson(
            json, smartTube.assetRegex, includePrereleases = true, supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
        )
        val stable64 = arm64Releases.first { it.tagName == "33.07s" }
        assertEquals("SmartTube_stable_33.07_arm64-v8a.apk", stable64.apkName)
        assertNull(arm64Releases.first { it.tagName == "33.07" }.apkDownloadUrl)

        // 32-bit Bike Gen 2 picks armeabi-v7a
        val arm32Releases = AppUpdateEngine.parseReleasesJson(
            json, smartTube.assetRegex, includePrereleases = false, supportedAbis = listOf("armeabi-v7a"),
        )
        assertEquals("SmartTube_stable_33.07_armeabi-v7a.apk", arm32Releases.single().apkName)

        // Arm64-only asset is rejected on a 32-bit device
        val arm64Only = listOf(
            AppUpdateEngine.CandidateAsset("app-arm64-v8a-release.apk", "https://github.com/o/r/a.apk", 10L, null),
        )
        assertNull(AppUpdateEngine.selectBestAsset(arm64Only, listOf("armeabi-v7a")))

        // Installed ABI preference keeps split-ABI apps on their installed ABI
        val obtainiumAssets = listOf(
            AppUpdateEngine.CandidateAsset("app-release.apk", "https://github.com/o/r/u.apk", 10L, null),
            AppUpdateEngine.CandidateAsset("app-armeabi-v7a-release.apk", "https://github.com/o/r/32.apk", 10L, null),
            AppUpdateEngine.CandidateAsset("app-arm64-v8a-release.apk", "https://github.com/o/r/64.apk", 10L, null),
        )
        assertEquals(
            "app-armeabi-v7a-release.apk",
            AppUpdateEngine.selectBestAsset(obtainiumAssets, listOf("arm64-v8a", "armeabi-v7a"), installedAbi = "armeabi-v7a")?.fileName,
        )
        // x86_64 must not match x86
        assertEquals("x86_64", AppUpdateEngine.extractAssetAbi("app-x86_64-release.apk"))
        assertEquals("x86", AppUpdateEngine.extractAssetAbi("app-x86-release.apk"))
    }

    @Test
    fun obtainiumFlavorsAndAfferFreeRegexesMatchCorrectAssets() {
        val std = AppUpdateEngine.defaultTrackedApps.first { it.packageName == "dev.imranr.obtainium" }
        val fdroid = AppUpdateEngine.defaultTrackedApps.first { it.packageName == "dev.imranr.obtainium.fdroid" }
        assertTrue(std.assetRegex.matches("app-arm64-v8a-release.apk"))
        assertTrue(std.assetRegex.matches("app-release.apk"))
        assertFalse(std.assetRegex.matches("app-arm64-v8a-fdroid-release.apk"))
        assertTrue(fdroid.assetRegex.matches("app-arm64-v8a-fdroid-release.apk"))
        assertTrue(fdroid.assetRegex.matches("app-fdroid-release.apk"))
        assertFalse(fdroid.assetRegex.matches("app-arm64-v8a-release.apk"))

        val afferFree = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_AFFERFREE }
        assertTrue(afferFree.assetRegex.matches("AfferFree-0.3.7.apk"))
        assertTrue(afferFree.assetRegex.matches("AfferFree-0.3.3-test-key.apk"))
    }

    @Test
    fun fdroidAuroraStoreUsesSuggestedVersionCodeAndStrictAllowlist() {
        val aurora = AppUpdateEngine.defaultTrackedApps.first { it.packageName == AppCatalog.PKG_AURORA }
        val json = """
            {"packageName":"com.aurora.store","suggestedVersionCode":76,"packages":[{"versionName":"4.8.6","versionCode":78},{"versionName":"4.8.5","versionCode":77},{"versionName":"4.8.4","versionCode":76}]}
        """.trimIndent()

        val stable = AppUpdateEngine.parseFdroidPackageJson(aurora.packageName, json, includePrereleases = false)
        assertEquals(1, stable.size)
        assertEquals(76L, stable.single().versionCode)
        assertEquals("4.8.4", stable.single().tagName)
        assertEquals("https://f-droid.org/repo/com.aurora.store_76.apk", stable.single().apkDownloadUrl)
        assertFalse(stable.single().prerelease)

        val beta = AppUpdateEngine.parseFdroidPackageJson(aurora.packageName, json, includePrereleases = true)
        assertEquals(78L, beta.single().versionCode)
        assertEquals("4.8.6", beta.single().tagName)
        assertTrue(beta.single().prerelease)

        assertTrue(AppUpdateEngine.evaluateApp(aurora, "4.8.3", 75L, stable).hasUpdate)
        assertFalse(AppUpdateEngine.evaluateApp(aurora, "4.8.4", 76L, stable).hasUpdate)
        assertTrue(AppUpdateEngine.evaluateApp(aurora, "4.8.4", 76L, beta).hasUpdate)

        // Strict URL allowlist per source
        assertTrue(AppUpdateEngine.isAllowedDownloadUrl("https://f-droid.org/repo/com.aurora.store_76.apk", UpdateSource.FDROID, "com.aurora.store"))
        assertFalse(AppUpdateEngine.isAllowedDownloadUrl("https://f-droid.org/repo/com.aurora.store_76.apk", UpdateSource.GITHUB))
        assertFalse(AppUpdateEngine.isAllowedDownloadUrl("https://f-droid.org.evil.com/repo/com.aurora.store_76.apk", UpdateSource.FDROID, "com.aurora.store"))
        assertFalse(AppUpdateEngine.isAllowedDownloadUrl("https://f-droid.org/repo/other.pkg_76.apk", UpdateSource.FDROID, "com.aurora.store"))
        assertFalse(AppUpdateEngine.isAllowedDownloadUrl("https://user@github.com/o/r/a.apk", UpdateSource.GITHUB))
    }

    @Test
    fun manifestDeclaresQueriesForAllTrackedApps() {
        val manifestFile = listOf(
            java.io.File("src/main/AndroidManifest.xml"),
            java.io.File("app/src/main/AndroidManifest.xml"),
        ).first { it.isFile }
        val xml = manifestFile.readText()
        for (app in AppUpdateEngine.defaultTrackedApps) {
            if (app.isSelf) continue
            assertTrue(
                "Missing <package android:name=\"${app.packageName}\" /> in AndroidManifest.xml <queries>",
                xml.contains("android:name=\"${app.packageName}\""),
            )
        }
    }

    @Test
    fun formatPackageSizeHandlesExactApproximateAndGbBoundaries() {
        val mb = AppUpdateEngine.BYTES_PER_MB
        assertNull(AppUpdateEngine.formatPackageSize(0L))
        assertNull(AppUpdateEngine.formatPackageSize(-100L))
        assertEquals("< 1 MB", AppUpdateEngine.formatPackageSize(762_000L))
        assertEquals("1 MB", AppUpdateEngine.formatPackageSize(mb))
        assertEquals("3 MB", AppUpdateEngine.formatPackageSize(3L * mb))
        assertEquals("98 MB", AppUpdateEngine.formatPackageSize((98.2 * mb).toLong()))
        assertEquals("154 MB", AppUpdateEngine.formatPackageSize((153.7 * mb).toLong()))
        // Rounds before selecting GB so 1023.6 MiB renders as 1.0 GB instead of 1024 MB
        assertEquals("1.0 GB", AppUpdateEngine.formatPackageSize((1023.6 * mb).toLong()))
        assertEquals("1.5 GB", AppUpdateEngine.formatPackageSize((1536.0 * mb).toLong()))

        // Catalog approximate fallback when exact bytes are unavailable (e.g. Get Apps / F-Droid)
        assertEquals("~9 MB", AppUpdateEngine.formatPackageSize(0L, approxSizeMb = 9))
        assertEquals("~154 MB", AppUpdateEngine.formatPackageSize(0L, approxSizeMb = 154))
        assertEquals("~1.0 GB", AppUpdateEngine.formatPackageSize(0L, approxSizeMb = 1024))
        // Exact bytes always win over approximate catalog size
        assertEquals("100 MB", AppUpdateEngine.formatPackageSize(100L * mb, approxSizeMb = 98))
    }

    @Test
    fun formatBatchDownloadSizeCombinesExactApproxAndUnknownUpdates() {
        val mb = AppUpdateEngine.BYTES_PER_MB
        val openRide = AppUpdateEngine.defaultTrackedApps.first { it.id == "openride" }
        val grupetto = AppUpdateEngine.defaultTrackedApps.first { it.id == "grupetto" }
        val aurora = AppUpdateEngine.defaultTrackedApps.first { it.id == "aurora_store" }
        val unknownApp = grupetto.copy(id = "unknown", approxSizeMb = 0)

        fun updateStatus(app: TrackedApp, sizeBytes: Long): AppUpdateStatus {
            val rel = ReleaseInfo("v2.0.0", "v2.0.0", "2027-01-01", "", false, "a.apk", "https://github.com/o/r/a.apk", sizeBytes)
            return AppUpdateStatus(app, "1.0.0", 1L, rel, listOf(rel), isInstalled = true)
        }

        // Exact sizes only
        assertEquals(
            "101 MB",
            AppUpdateEngine.formatBatchDownloadSize(
                listOf(updateStatus(openRide, 98L * mb), updateStatus(grupetto, 3L * mb)),
            ),
        )
        // Mixed exact + catalog approx (F-Droid Aurora Store with apkSizeBytes == 0)
        assertEquals(
            "~107 MB",
            AppUpdateEngine.formatBatchDownloadSize(
                listOf(updateStatus(openRide, 98L * mb), updateStatus(aurora, 0L)),
            ),
        )
        // Mixed exact + completely unknown appends + (without redundant ~)
        assertEquals(
            "98 MB+",
            AppUpdateEngine.formatBatchDownloadSize(
                listOf(updateStatus(openRide, 98L * mb), updateStatus(unknownApp, 0L)),
            ),
        )
        // All unknown returns null cleanly
        assertNull(
            AppUpdateEngine.formatBatchDownloadSize(
                listOf(updateStatus(unknownApp, 0L)),
            ),
        )
        // Up-to-date apps are ignored
        val upToDate = AppUpdateStatus(openRide, "2.0.0", 2L, null, emptyList(), isInstalled = true)
        assertNull(AppUpdateEngine.formatBatchDownloadSize(listOf(upToDate)))
    }
}
