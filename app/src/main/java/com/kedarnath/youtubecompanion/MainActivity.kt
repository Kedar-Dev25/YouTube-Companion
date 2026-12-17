
package com.kedarnath.youtubecompanion

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.graphics.Color
import android.view.ViewGroup
import android.widget.*

class MainActivity : Activity() {

    private lateinit var urlInput: EditText
    private lateinit var savedVideoText: TextView
    private lateinit var monitoringText: TextView
    private lateinit var playbackText: TextView

    private val prefs by lazy {
        getSharedPreferences("youtube_companion", MODE_PRIVATE)
    }

    private val refreshHandler =
        android.os.Handler(android.os.Looper.getMainLooper())

    private val refreshTask = object : Runnable {
        override fun run() {
            refreshPlaybackInfo()
            refreshHandler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 35, 24, 25)
            setBackgroundColor(Color.rgb(15, 15, 15))
        }

        val title = makeText("YouTube Companion", 27f, Color.WHITE)
        val subtitle = makeText(
            "Your video playback companion",
            14f,
            Color.LTGRAY
        )

        urlInput = makeInput("Paste YouTube video URL")

        val saveButton = makeButton("Save Video")
        val watchButton = makeButton("▶ Watch Video")
        val permissionButton = makeButton("Enable Playback Monitoring")

        savedVideoText = makeText("", 13f, Color.LTGRAY)
        monitoringText = makeText("", 15f, Color.WHITE)
        playbackText = makeText("", 14f, Color.LTGRAY)

        layout.addView(title)
        layout.addView(subtitle, marginParams(0, 8, 0, 28))
        layout.addView(urlInput, marginParams(0, 0, 0, 12))
        layout.addView(saveButton, marginParams(0, 0, 0, 12))
        layout.addView(watchButton, marginParams(0, 0, 0, 12))

        layout.addView(
            makeText("Saved video", 18f, Color.WHITE),
            marginParams(0, 25, 0, 8)
        )
        layout.addView(savedVideoText)

        layout.addView(
            makeText("Background monitoring", 18f, Color.WHITE),
            marginParams(0, 30, 0, 8)
        )
        layout.addView(monitoringText)
        layout.addView(playbackText, marginParams(0, 8, 0, 15))
        layout.addView(permissionButton)

        setContentView(ScrollView(this).apply {
            addView(layout)
        })

        loadSavedVideo()

        saveButton.setOnClickListener {
            saveVideo()
        }

        watchButton.setOnClickListener {
            watchVideo()
        }

        permissionButton.setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshHandler.removeCallbacks(refreshTask)
        refreshHandler.post(refreshTask)
    }

    override fun onPause() {
        refreshHandler.removeCallbacks(refreshTask)
        super.onPause()
    }

    private fun makeText(
        value: String,
        size: Float,
        color: Int
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
        }
    }

    private fun makeInput(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            setSingleLine(true)
            setPadding(16, 12, 16, 12)
            setBackgroundColor(Color.rgb(40, 40, 40))
        }
    }

    private fun makeButton(value: String): Button {
        return Button(this).apply {
            text = value
            isAllCaps = false
            textSize = 15f
        }
    }

    private fun marginParams(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(left, top, right, bottom)
        }
    }

    private fun getVideoId(url: String): String? {
        return try {
            val uri = Uri.parse(url)
            val host = uri.host ?: return null

            when {
                host == "youtu.be" ||
                    host == "www.youtu.be" ->
                    uri.lastPathSegment

                host == "youtube.com" ||
                    host == "www.youtube.com" ||
                    host == "m.youtube.com" ->
                    uri.getQueryParameter("v")
                        ?: uri.pathSegments.let { segments ->
                            val index = segments.indexOfFirst {
                                it == "shorts" || it == "embed"
                            }
                            if (index >= 0) segments.getOrNull(index + 1)
                            else null
                        }

                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun saveVideo() {
        val url = urlInput.text.toString().trim()

        if (getVideoId(url).isNullOrBlank()) {
            toast("Please enter a valid YouTube URL")
            return
        }

        prefs.edit()
            .putString("video_url", url)
            .apply()

        loadSavedVideo()
        toast("Video saved!")
    }

    private fun loadSavedVideo() {
        val url = prefs.getString("video_url", null)

        savedVideoText.text =
            url ?: "No video saved yet."

        if (!url.isNullOrBlank()) {
            urlInput.setText(url)
        }
    }

    private fun watchVideo() {
        val url = prefs.getString("video_url", null)

        if (url.isNullOrBlank()) {
            toast("Save a video first")
            return
        }

        val id = getVideoId(url)

        if (id.isNullOrBlank()) {
            toast("Invalid saved URL")
            return
        }

        openYouTube("https://www.youtube.com/watch?v=$id")
    }

    private fun openYouTube(url: String) {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            )
        } catch (e: Exception) {
            toast("Unable to open YouTube")
        }
    }

    private fun refreshPlaybackInfo() {
        val enabled = try {
            val listeners = Settings.Secure.getString(
                contentResolver,
                "enabled_notification_listeners"
            )
            listeners?.contains(packageName) == true
        } catch (e: Exception) {
            false
        }

        if (!enabled) {
            monitoringText.text = "Monitoring: Permission not enabled"
            playbackText.text =
                "Enable notification access to begin."
            return
        }

        monitoringText.text = "Monitoring: Permission enabled"

        val detected = prefs.getBoolean("youtube_detected", false)

        if (!detected) {
            playbackText.text =
                "Waiting for YouTube playback information..."
            return
        }

        val title = prefs.getString(
            "youtube_title",
            "Unknown video"
        )

        val position = prefs.getLong("playback_position", 0L) / 1000
        val status = prefs.getString(
            "playback_status",
            "Unknown"
        )

        playbackText.text =
            "Video: $title\nStatus: $status\nPosition: ${position}s"
    }

    private fun toast(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }
}
