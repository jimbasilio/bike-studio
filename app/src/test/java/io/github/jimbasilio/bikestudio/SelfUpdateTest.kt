package io.github.jimbasilio.bikestudio

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SelfUpdateTest {

    @Test
    fun apkProviderFileNameValidationRejectsTraversalAndNonApks() {
        assertTrue(UpdateApkProvider.isValidApkFileName("bike-studio-v0.11.1-a1b2c3d4.apk"))
        assertTrue(UpdateApkProvider.isValidApkFileName("update_1.apk"))
        assertFalse(UpdateApkProvider.isValidApkFileName(null))
        assertFalse(UpdateApkProvider.isValidApkFileName(""))
        assertFalse(UpdateApkProvider.isValidApkFileName("../bike-studio.apk"))
        assertFalse(UpdateApkProvider.isValidApkFileName("foo/bar.apk"))
        assertFalse(UpdateApkProvider.isValidApkFileName("a..b.apk"))
        assertFalse(UpdateApkProvider.isValidApkFileName("bike-studio.txt"))
        assertFalse(UpdateApkProvider.isValidApkFileName("bike-studio.apk.sha256"))
    }

    @Test
    fun apkProviderResolvesOnlyFilesInsideSelfUpdateCacheDir() {
        val tmpCache = Files.createTempDirectory("bike-studio-cache-test").toFile()
        try {
            val selfDir = File(tmpCache, "self-updates").apply { mkdirs() }
            val validApk = File(selfDir, "bike-studio-v0.11.1-deadbeef.apk").apply {
                writeText("apk-bytes")
            }
            File(tmpCache, "outside.apk").writeText("outside")

            val resolved = UpdateApkProvider.resolveApkFile(tmpCache, validApk.name)
            assertNotNull(resolved)
            assertEquals(validApk.canonicalFile, resolved)

            assertNull(UpdateApkProvider.resolveApkFile(tmpCache, "missing.apk"))
            assertNull(UpdateApkProvider.resolveApkFile(tmpCache, "../outside.apk"))
        } finally {
            tmpCache.deleteRecursively()
        }
    }

    @Test
    fun pendingSelfUpdateFreshnessWindowGatesStaleOrExternalInstalls() {
        val now = 1_700_000_000_000L
        assertTrue(SelfUpdateReceiver.isFreshPendingSelfUpdate("nonce-1", now - 5_000L, now))
        assertTrue(SelfUpdateReceiver.isFreshPendingSelfUpdate("nonce-1", now, now))
        assertTrue(
            SelfUpdateReceiver.isFreshPendingSelfUpdate(
                "nonce-1",
                now - SelfUpdateReceiver.SELF_UPDATE_FRESH_WINDOW_MS,
                now,
            ),
        )
        assertFalse(
            SelfUpdateReceiver.isFreshPendingSelfUpdate(
                "nonce-1",
                now - SelfUpdateReceiver.SELF_UPDATE_FRESH_WINDOW_MS - 1L,
                now,
            ),
        )
        assertFalse(SelfUpdateReceiver.isFreshPendingSelfUpdate("nonce-1", now + 10_000L, now))
        assertFalse(SelfUpdateReceiver.isFreshPendingSelfUpdate(null, now - 1_000L, now))
        assertFalse(SelfUpdateReceiver.isFreshPendingSelfUpdate("", now - 1_000L, now))
        assertFalse(SelfUpdateReceiver.isFreshPendingSelfUpdate("nonce-1", 0L, now))
    }

    @Test
    fun directAutoRelaunchPolicyRespectsAndroid10BalAndOverlayExemption() {
        assertTrue(SelfUpdateReceiver.canAutoRelaunchDirectly(Build.VERSION_CODES.N, canDrawOverlays = false))
        assertTrue(SelfUpdateReceiver.canAutoRelaunchDirectly(Build.VERSION_CODES.P, canDrawOverlays = false))
        assertFalse(SelfUpdateReceiver.canAutoRelaunchDirectly(Build.VERSION_CODES.Q, canDrawOverlays = false))
        assertTrue(SelfUpdateReceiver.canAutoRelaunchDirectly(Build.VERSION_CODES.Q, canDrawOverlays = true))
        assertFalse(SelfUpdateReceiver.canAutoRelaunchDirectly(Build.VERSION_CODES.TIRAMISU, canDrawOverlays = false))
        assertTrue(SelfUpdateReceiver.canAutoRelaunchDirectly(Build.VERSION_CODES.TIRAMISU, canDrawOverlays = true))
    }

    @Test
    fun notificationTitleFormattingHandlesPresentAndBlankVersions() {
        assertEquals("Bike Studio updated to v0.11.1", SelfUpdateReceiver.formatNotificationTitle("v0.11.1"))
        assertEquals("Bike Studio updated", SelfUpdateReceiver.formatNotificationTitle(""))
        assertEquals("Bike Studio updated", SelfUpdateReceiver.formatNotificationTitle(null))
    }
}
