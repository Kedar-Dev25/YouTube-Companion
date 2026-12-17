package com.kedarnath.youtubecompanion

import android.content.ComponentName
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

class PlaybackNotificationListener : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())
    private val monitor = object : Runnable {
        override fun run() {
            monitorYouTube()
            handler.postDelayed(this, 500)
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
            val component = ComponentName(this, PlaybackNotificationListener::class.java)
            val controllers = getSystemService(MediaSessionManager::class.java)
                .getActiveSessions(component)
            val youtube = controllers.firstOrNull { it.packageName == "com.google.android.youtube" }
            val prefs = getSharedPreferences("youtube_companion", MODE_PRIVATE)

            if (youtube == null) {
                prefs.edit().putBoolean("youtube_detected", false).apply()
                return
            }

            val metadata = youtube.metadata
            val state = youtube.playbackState
            val basePosition = state?.position ?: 0L
            val position = if (state?.state == PlaybackState.STATE_PLAYING) {
                val elapsedSinceUpdate = (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0L)
                basePosition + (elapsedSinceUpdate * state.playbackSpeed).toLong()
            } else {
                basePosition
            }.coerceAtLeast(0L)
            val playbackStatus = when (state?.state) {
                PlaybackState.STATE_PLAYING -> "Playing"
                PlaybackState.STATE_PAUSED -> "Paused"
                PlaybackState.STATE_BUFFERING -> "Buffering"
                PlaybackState.STATE_STOPPED -> "Stopped"
                else -> "Unknown"
            }

            prefs.edit()
                .putBoolean("youtube_detected", true)
                .putString("youtube_title", metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: "Unknown video")
                .putLong("playback_position", position)
                .putString("playback_status", playbackStatus)
                .putLong("last_updated", System.currentTimeMillis())
                .apply()
        } catch (_: SecurityException) {
            // Notification-listener access has not been granted.
        } catch (error: Exception) {
            error.printStackTrace()
        }
    }
}
