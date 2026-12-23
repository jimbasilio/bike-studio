package io.github.jimbasilio.bikestudio

/** Music sources that may be discovered automatically. Other publishers require an explicit choice. */
object NowPlayingRules {
    val knownPackages = setOf(
        "com.spotify.music", "com.spotify.tv.android", "com.metrolist.music",
        "com.apple.android.music", "com.pandora.android", "com.sirius",
        "com.audible.application", "com.amazon.mp3", "com.google.android.apps.youtube.music",
        "com.maxrave.simpmusic", "com.dd3boh.outertune", "tv.plex.labs.plexamp",
    )

    private val excludedPrefixes = setOf(
        "com.netflix.", "org.smarttube.", "com.teamsmart.", "com.liskovsoft.",
        "com.google.android.youtube", "com.peloton.", "com.onepeloton.",
        "dev.digitalducktape.openride", "com.spop.poverlay", "org.afferfree",
        "io.github.jimbasilio.bikestudio", "com.zwift.", "com.mywhoosh.",
        "com.amazon.avod.", "com.disney.", "com.hulu.", "com.hbo.", "com.wbd.",
        "com.peacocktv.", "com.apple.atve.", "org.jellyfin.", "com.plexapp.",
    )

    fun excluded(pkg: String): Boolean = excludedPrefixes.any(pkg::startsWith)

    fun <T> pick(
        sessions: List<T>,
        preferred: String?,
        lastSource: String?,
        packageName: (T) -> String,
        isPlaying: (T) -> Boolean,
        hasTitle: (T) -> Boolean,
    ): T? {
        val eligible = sessions.filter {
            val pkg = packageName(it)
            !excluded(pkg) && (pkg == preferred || pkg in knownPackages) && hasTitle(it)
        }
        return eligible.firstOrNull { packageName(it) == preferred && isPlaying(it) }
            ?: eligible.firstOrNull { packageName(it) == preferred }
            ?: eligible.firstOrNull { isPlaying(it) }
            ?: eligible.firstOrNull { packageName(it) == lastSource }
            ?: eligible.firstOrNull()
    }
}
