package io.github.jimbasilio.bikestudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingRulesTest {
    private data class Session(val pkg: String, val playing: Boolean, val title: Boolean = true)
    private val spotify = Session("com.spotify.music", false)
    private val metrolist = Session("com.metrolist.music", true)
    private val netflix = Session("com.netflix.mediaclient", true)
    private fun pick(vararg sessions: Session, preferred: String? = null, last: String? = null) =
        NowPlayingRules.pick(sessions.toList(), preferred, last, Session::pkg, Session::playing, Session::title)

    @Test fun chosenAppWinsEvenPaused() {
        assertEquals(spotify, pick(metrolist, spotify, preferred = spotify.pkg))
    }

    @Test fun playingKnownMusicWinsOverPaused() {
        assertEquals(metrolist, pick(spotify, metrolist, last = spotify.pkg))
    }

    @Test fun videoNeverReplacesPausedMusic() {
        assertEquals(spotify, pick(netflix, spotify))
        assertNull(pick(netflix, preferred = netflix.pkg))
        assertNull(pick(Session("org.smarttube.stable", true), Session("com.google.android.youtube", true)))
    }

    @Test fun lastRecognizedPausedAppWins() {
        val paused = metrolist.copy(playing = false)
        assertEquals(spotify, pick(paused, spotify, last = spotify.pkg))
    }

    @Test fun unknownPublisherRequiresExplicitChoice() {
        val unknown = Session("example.player", true)
        assertNull(pick(unknown))
        assertEquals(unknown, pick(unknown, preferred = unknown.pkg))
    }

    @Test fun emptyTrackAndMultipleSessions() {
        assertEquals(metrolist, pick(metrolist.copy(title = false), metrolist))
        assertNull(pick(spotify.copy(title = false)))
    }

    @Test fun playingSessionWinsWithinChosenPackage() {
        val playingSpotify = spotify.copy(playing = true)
        assertEquals(playingSpotify, pick(spotify, playingSpotify, preferred = spotify.pkg))
    }

    @Test fun unavailablePreferredAppDoesNotMaskMusic() {
        assertEquals(metrolist, pick(metrolist, preferred = "com.spotify.music"))
    }

    @Test fun youtubeMusicIsRecognized() {
        val music = Session("com.google.android.apps.youtube.music", true)
        assertEquals(music, pick(music))
    }
}
