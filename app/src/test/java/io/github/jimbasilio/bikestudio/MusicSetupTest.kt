package io.github.jimbasilio.bikestudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSetupTest {
    private val spotify = "com.spotify.music"
    private val metrolist = MusicSetup.PKG_METROLIST

    private fun step(
        target: String? = null,
        preferred: String? = null,
        installed: Set<String> = setOf(spotify, metrolist),
        offerPending: Boolean = false,
        appReady: Boolean = true,
        controlsOn: Boolean = false,
    ) = MusicSetup.nextStep(target, preferred, installed, offerPending, appReady, controlsOn)

    @Test
    fun `a newly installed app is opened first`() {
        assertEquals(MusicSetupStep.OPEN_APP, step(target = spotify))
        assertEquals(MusicSetupStep.OPEN_APP, step(target = spotify, preferred = metrolist, offerPending = true))
    }

    @Test
    fun `an abandoned install never nags`() {
        assertEquals(MusicSetupStep.NONE, step(target = spotify, installed = emptySet()))
    }

    @Test
    fun `unfinished app setup comes before controls`() {
        assertEquals(MusicSetupStep.FINISH_APP_SETUP, step(preferred = metrolist, offerPending = true, appReady = false))
        assertEquals(MusicSetupStep.TURN_ON_CONTROLS, step(preferred = metrolist, offerPending = true))
    }

    @Test
    fun `nothing is offered once help was shown or everything is on`() {
        assertEquals(MusicSetupStep.NONE, step(preferred = metrolist, appReady = false))
        assertEquals(MusicSetupStep.NONE, step(preferred = spotify, offerPending = true, controlsOn = true))
    }

    @Test
    fun `an uninstalled app has no setup left to finish`() {
        assertEquals(
            MusicSetupStep.TURN_ON_CONTROLS,
            step(preferred = metrolist, installed = emptySet(), offerPending = true, appReady = false),
        )
    }

    @Test
    fun `only metrolist's self-updating android build is chosen`() {
        val sha = "8d51dd7ee5bcb2328b2c8aa14620c3cf94fd40a8573cd26aa6476d841e2b2977"
        val base = "https://github.com/MetrolistGroup/Metrolist/releases/download/v14.2.0"
        val names = listOf("Metrolist-foss.apk", "Metrolist-mapping.txt", "Metrolist.ipa", "Metrolist.apk")
        val assets = names.joinToString(",") {
            """{"name":"$it","size":5,"digest":"sha256:$sha","browser_download_url":"$base/$it"}"""
        }
        val release = AppUpdateEngine.parseReleasesJson(
            """[{"tag_name":"v14.2.0","assets":[$assets]}]""", MusicSetup.metrolist.assetRegex,
        ).single()
        assertEquals("Metrolist.apk", release.apkName)
        assertEquals(sha, release.apkSha256)
        assertTrue(AppUpdateEngine.evaluateApp(MusicSetup.metrolist, "", 0L, listOf(release), false).canFreshInstall)
        assertTrue(MusicSetup.metrolist.isSupportedOn(24))
        // Tracked in Updates only when already installed so riders who skip YouTube Music see no clutter.
        val tracked = AppUpdateEngine.defaultTrackedApps.firstOrNull { it.packageName == metrolist }
        assertTrue(tracked != null && tracked.onlyIfInstalled && tracked.group == UpdateGroup.OTHER)
    }

    @Test
    fun `malformed checksums are ignored`() {
        assertNull(AppUpdateEngine.parseSha256Digest(null))
        assertNull(AppUpdateEngine.parseSha256Digest(""))
        assertNull(AppUpdateEngine.parseSha256Digest("sha512:abcd"))
        assertNull(AppUpdateEngine.parseSha256Digest("sha256:xyz"))
    }
}
