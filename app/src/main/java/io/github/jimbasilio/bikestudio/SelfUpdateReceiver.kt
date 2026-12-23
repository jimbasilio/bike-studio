package io.github.jimbasilio.bikestudio

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * Runs right after Android replaces Bike Studio during an in-app self-update.
 * - On Android 7-9 (or when overlay permission is granted), returns straight to Home automatically.
 * - On Android 10+ where background activity launches are blocked after process kill, posts a
 *   1-tap high-priority notification as a fallback in case the rider taps Done instead of Open.
 */
class SelfUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = StudioPreferences(context)
        if (!isFreshPendingSelfUpdate(
                nonce = prefs.pendingSelfUpdateNonce,
                timestampMs = prefs.pendingSelfUpdateTimestampMs,
                nowMs = System.currentTimeMillis(),
            )
        ) {
            return
        }

        val version = prefs.pendingSelfUpdateVersion
        prefs.markSelfUpdateCompleted(version)
        UpdateApkProvider.cleanupStagedSelfUpdates(context)

        val homeIntent = buildHomeIntent(context)
        val canDrawOverlays = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(context)
        if (canAutoRelaunchDirectly(Build.VERSION.SDK_INT, canDrawOverlays)) {
            val launched = runCatching { context.startActivity(homeIntent) }.isSuccess
            if (launched) return
        }

        postUpdatedNotification(context, homeIntent, version)
    }

    @SuppressLint("MissingPermission") // Checked via areNotificationsEnabled() on API 33+; optional fallback banner
    private fun postUpdatedNotification(context: Context, homeIntent: Intent, version: String?) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !nm.areNotificationsEnabled()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    SELF_UPDATE_CHANNEL_ID,
                    "Bike Studio updates",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Notifies when Bike Studio finishes updating so you can return Home in one tap."
                }
                nm.createNotificationChannel(channel)
            }

            val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
            val pending = PendingIntent.getActivity(
                context,
                SELF_UPDATE_NOTIFICATION_ID,
                homeIntent,
                piFlags,
            )

            val title = formatNotificationTitle(version)
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, SELF_UPDATE_CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context).setPriority(Notification.PRIORITY_HIGH)
            }
            val notification = builder
                .setSmallIcon(R.drawable.ic_launcher_bike)
                .setContentTitle(title)
                .setContentText("Tap to return Home")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            nm.notify(SELF_UPDATE_NOTIFICATION_ID, notification)
        } catch (_: Exception) {
            // Android 13+ may block notifications if POST_NOTIFICATIONS wasn't granted;
            // the Android installer screen still shows an Open button to return Home.
        }
    }

    companion object {
        const val SELF_UPDATE_FRESH_WINDOW_MS = 10L * 60L * 1000L
        const val SELF_UPDATE_NOTIFICATION_ID = 4101
        const val SELF_UPDATE_CHANNEL_ID = "bike_studio_updates"

        fun isFreshPendingSelfUpdate(nonce: String?, timestampMs: Long, nowMs: Long): Boolean {
            if (nonce.isNullOrBlank()) return false
            if (timestampMs <= 0L) return false
            return (nowMs - timestampMs) in 0L..SELF_UPDATE_FRESH_WINDOW_MS
        }

        fun canAutoRelaunchDirectly(apiLevel: Int, canDrawOverlays: Boolean): Boolean =
            apiLevel < Build.VERSION_CODES.Q || canDrawOverlays

        fun formatNotificationTitle(version: String?): String {
            val clean = version?.trim().orEmpty()
            return if (clean.isNotEmpty()) "Bike Studio updated to $clean" else "Bike Studio updated"
        }

        fun buildHomeIntent(context: Context): Intent =
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                setPackage(context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

        fun cancelUpdateNotification(context: Context) {
            try {
                context.getSystemService(NotificationManager::class.java)
                    ?.cancel(SELF_UPDATE_NOTIFICATION_ID)
            } catch (_: Exception) {
            }
        }
    }
}
