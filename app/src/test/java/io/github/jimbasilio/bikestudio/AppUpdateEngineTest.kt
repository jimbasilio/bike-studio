package io.github.jimbasilio.bikestudio

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        assertTrue(msg.contains("Security check failed"))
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
}
