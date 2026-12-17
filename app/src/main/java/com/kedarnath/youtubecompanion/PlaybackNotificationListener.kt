
package com.kedarnath.youtubecompanion

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.content.ComponentName
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper

class PlaybackNotificationListener : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())

    private val monitor = object : Runnable {
        override fun run() {
            monitorYouTube()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        handler.removeCallbacks(monitor)
        handler.post(monitor)
    }

    override fun onListenerDisconnected() {
        handler.removeCallbacks(monitor)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        monitorYouTube()
    }

    private fun monitorYouTube() {
        try {
            val component = ComponentName(
                this,
                PlaybackNotificationListener::class.java
            )

            val controllers =
                getSystemService(android.media.session.MediaSessionManager::class.java)
                    .getActiveSessions(component)

            val youtube = controllers.firstOrNull {
                it.packageName == "com.google.android.youtube"
            }

            val prefs = getSharedPreferences(
                "youtube_companion",
                MODE_PRIVATE
            )

            if (youtube == null) {
                prefs.edit()
                    .putBoolean("youtube_detected", false)
                    .apply()
                return
            }

            val metadata = youtube.metadata
            val state = youtube.playbackState

            val position = state?.position ?: 0L
            val playbackStatus = when (state?.state) {
                PlaybackState.STATE_PLAYING -> "Playing"
                PlaybackState.STATE_PAUSED -> "Paused"
                PlaybackState.STATE_BUFFERING -> "Buffering"
                PlaybackState.STATE_STOPPED -> "Stopped"
                else -> "Unknown"
            }

            prefs.edit()
                .putBoolean("youtube_detected", true)
                .putString(
                    "youtube_title",
                    metadata?.getString(
                        android.media.MediaMetadata.METADATA_KEY_TITLE
                    ) ?: "Unknown video"
                )
                .putLong("playback_position", position)
                .putString("playback_status", playbackStatus)
                .putLong("last_updated", System.currentTimeMillis())
                .apply()

        } catch (e: SecurityException) {
            // Notification access may not be enabled.
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
