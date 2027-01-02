package io.github.jimbasilio.bikestudio

/** A music service a rider can name, and the app that plays it on the bike. */
data class MusicService(
    val name: String,
    val packageName: String,
    val appLabel: String = name,
    val note: String? = null,
)

/** What to help with next, so a rider who picked a service gets as far as hearing a song. */
enum class MusicSetupStep { NONE, OPEN_APP, FINISH_APP_SETUP, TURN_ON_CONTROLS }

object MusicSetup {
    const val PKG_METROLIST = "com.metrolist.music"

    val youTubeMusic = MusicService("YouTube Music", PKG_METROLIST, appLabel = "Metrolist")
    val services = listOf(
        youTubeMusic,
        MusicService("Spotify", "com.spotify.music"),
        MusicService("Apple Music", "com.apple.android.music", note = "Not tried with Bike Studio yet"),
    )

    /** Metrolist's regular build. The "-foss" build can't update itself, so never match it. */
    val metrolist = TrackedApp(
        id = "metrolist",
        packageName = PKG_METROLIST,
        displayName = "Metrolist",
        repo = "MetrolistGroup/Metrolist",
        assetRegex = Regex("^Metrolist\\.apk$"),
        minSdk = 24,
        tier = CatalogTier.ESSENTIALS,
        signerSha256 = setOf("e32c4f2efd7ee9548faee22e45a60425f7728a55a610fd5e8ab9364f74b7bcc9"),
    )

    /**
     * @param target the app the rider set out to install, until it is first opened
     * @param offerPending true from opening a music app until the follow-up help has been shown
     * @param appReady false while the chosen app still has first-run steps that block OpenRide
     */
    fun nextStep(
        target: String?,
        preferred: String?,
        installed: Set<String>,
        offerPending: Boolean,
        appReady: Boolean,
        controlsOn: Boolean,
    ): MusicSetupStep = when {
        target != null && target in installed -> MusicSetupStep.OPEN_APP
        !offerPending -> MusicSetupStep.NONE
        preferred != null && preferred in installed && !appReady -> MusicSetupStep.FINISH_APP_SETUP
        !controlsOn -> MusicSetupStep.TURN_ON_CONTROLS
        else -> MusicSetupStep.NONE
    }
}
