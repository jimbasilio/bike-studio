package io.github.jimbasilio.bikestudio

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.KeyEvent

/** Enables access to Android media sessions. No notification content is read. */
class MusicAccessService : NotificationListenerService()

data class MusicTrack(
    val packageName: String,
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val playing: Boolean,
    val canToggle: Boolean,
    val canPrevious: Boolean,
    val canNext: Boolean,
)

class NowPlaying(
    context: Context,
    private val prefs: StudioPreferences,
    private val onChanged: () -> Unit,
) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(app, MusicAccessService::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var registered = false
    private var started = false
    private var controllers = emptyList<MediaController>()
    private val callbacks = mutableMapOf<MediaSession.Token, MediaController.Callback>()
    private var current: MediaController? = null
    private var pendingClear = false

    var hasAccess = false
        private set
    var track: MusicTrack? = null
        private set
    val publishers: Set<String>
        get() = controllers.map { it.packageName }.filterNot(NowPlayingRules::excluded).toSet()

    private val clearTrack = Runnable {
        pendingClear = false
        track = null
        onChanged()
    }
    private val checkAccess = object : Runnable {
        override fun run() {
            // Sessions report their own changes; only the access switch needs polling.
            if (accessEnabled() != registered) refresh()
            if (started) handler.postDelayed(this, 2000)
        }
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener {
        updateControllers(it.orEmpty())
    }

    fun start() {
        if (started) return
        started = true
        refresh()
        handler.postDelayed(checkAccess, 2000)
    }

    fun stop() {
        started = false
        handler.removeCallbacks(checkAccess)
        teardown()
    }

    fun refresh() {
        if (!started) return
        if (!accessEnabled() || manager == null) {
            revoke()
            return
        }
        try {
            if (!registered) {
                manager.addOnActiveSessionsChangedListener(sessionsChanged, component, handler)
                registered = true
            }
            hasAccess = true
            updateControllers(manager.getActiveSessions(component))
        } catch (_: SecurityException) {
            revoke()
        }
    }

    /** Packages the rider has turned on under Notification access, so setup can show what's left. */
    fun packagesWithAccess(): Set<String> = enabledListeners().map { it.packageName }.toSet()

    private fun accessEnabled(): Boolean = component in enabledListeners()

    private fun enabledListeners(): List<ComponentName> =
        Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners")
            .orEmpty().split(':').mapNotNull(ComponentName::unflattenFromString)

    fun select(packageName: String?) {
        prefs.preferredMusicPackage = packageName
        publish()
    }

    // Media-button events, the way a headset button works: SiriusXM ignores direct transport commands
    // from other apps, and Spotify doesn't always advertise a plain "play". OpenRide does the same.
    fun toggle() = sendKey { playback ->
        if (playback?.isPlaying() == true) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
    }

    fun next() = sendKey { KeyEvent.KEYCODE_MEDIA_NEXT }

    fun previous() = sendKey { KeyEvent.KEYCODE_MEDIA_PREVIOUS }

    fun openActive(): Boolean {
        val target = current ?: return false
        return runCatching { target.sessionActivity?.send() != null }.getOrDefault(false)
    }

    private fun sendKey(code: (PlaybackState?) -> Int) {
        val controller = current ?: return
        try {
            val key = code(controller.playbackState)
            controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        } catch (_: SecurityException) {
            revoke()
        }
    }

    private fun updateControllers(list: List<MediaController>) {
        if (!started || !hasAccess) return
        try {
            val musicPublishers = list.filterNot { NowPlayingRules.excluded(it.packageName) }
            val tokens = musicPublishers.map { it.sessionToken }
            if (controllers.map { it.sessionToken } != tokens) {
                unregisterControllers()
                controllers = musicPublishers
                controllers.forEach { controller ->
                    val token = controller.sessionToken
                    val callback = object : MediaController.Callback() {
                        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
                        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
                        override fun onSessionDestroyed() {
                            updateControllers(controllers.filterNot { it.sessionToken == token })
                        }
                    }
                    callbacks[token] = callback
                    controller.registerCallback(callback, handler)
                }
            }
            publish()
        } catch (_: SecurityException) {
            revoke()
        }
    }

    private fun publish() {
        if (!started || !hasAccess) {
            onChanged()
            return
        }
        try {
            val selected = NowPlayingRules.pick(
                controllers, prefs.preferredMusicPackage, prefs.lastMusicSource,
                MediaController::getPackageName, { it.playbackState?.isPlaying() == true },
                { it.metadata?.title() != null },
            )
            val metadata = selected?.metadata
            val title = metadata?.title()
            current = selected?.takeIf { title != null }
            if (selected == null || metadata == null || title == null) {
                // Keep the artwork/title briefly through a track transition, with controls inactive.
                track = track?.copy(canToggle = false, canPrevious = false, canNext = false)
                if (track != null && !pendingClear) {
                    pendingClear = true
                    handler.postDelayed(clearTrack, 1500)
                }
            } else {
                handler.removeCallbacks(clearTrack)
                pendingClear = false
                val playback = selected.playbackState
                val playing = playback?.isPlaying() == true
                val art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                val artist = sequenceOf(
                    metadata.getString(MediaMetadata.METADATA_KEY_ARTIST),
                    metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                    metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                val previous = track
                val displayArt = if (art != null) {
                    val size = maxOf(art.width, art.height)
                    if (size > 384) Bitmap.createScaledBitmap(
                        art, (art.width * 384f / size).toInt().coerceAtLeast(1),
                        (art.height * 384f / size).toInt().coerceAtLeast(1), true,
                    ) else art
                } else previous?.art?.takeIf { previous.packageName == selected.packageName && previous.title == title }
                val stableArt = previous?.art?.takeIf { displayArt != null && it.sameAs(displayArt) } ?: displayArt
                track = MusicTrack(
                    selected.packageName, title, artist, stableArt, playing,
                    canToggle = true,
                    canPrevious = playback?.supports(PlaybackState.ACTION_SKIP_TO_PREVIOUS) == true,
                    canNext = playback?.supports(PlaybackState.ACTION_SKIP_TO_NEXT) == true,
                )
                if (prefs.lastMusicSource != selected.packageName) prefs.lastMusicSource = selected.packageName
            }
            onChanged()
        } catch (_: SecurityException) {
            revoke()
        }
    }

    private fun revoke() {
        hasAccess = false
        teardown()
        onChanged()
    }

    private fun teardown() {
        handler.removeCallbacks(clearTrack)
        pendingClear = false
        unregisterControllers()
        controllers = emptyList()
        current = null
        track = null
        if (registered) {
            try {
                manager?.removeOnActiveSessionsChangedListener(sessionsChanged)
            } catch (_: SecurityException) {
                // The system may already have removed the observer when access was revoked.
            }
            registered = false
        }
    }

    private fun unregisterControllers() {
        controllers.forEach { controller ->
            val callback = callbacks.remove(controller.sessionToken)
            if (callback != null) {
                try {
                    controller.unregisterCallback(callback)
                } catch (_: SecurityException) {
                    // The access grant may have been revoked before cleanup.
                }
            }
        }
    }

    private fun MediaMetadata.title(): String? =
        getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotBlank() }

    private fun PlaybackState.isPlaying() = state == PlaybackState.STATE_PLAYING ||
        state == PlaybackState.STATE_BUFFERING || state == PlaybackState.STATE_CONNECTING

    private fun PlaybackState.supports(action: Long) = actions and action != 0L
}
