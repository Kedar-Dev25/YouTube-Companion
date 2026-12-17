package com.kedarnath.youtubecompanion

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.graphics.Color
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var urlInput: EditText
    private lateinit var savedVideoText: TextView
    private lateinit var monitoringText: TextView
    private lateinit var playbackText: TextView
    private lateinit var captureStatusText: TextView
    private lateinit var detectionsText: TextView

    private val prefs by lazy {
        getSharedPreferences("youtube_companion", MODE_PRIVATE)
    }

    private val refreshHandler = Handler(Looper.getMainLooper())
    private val refreshTask = object : Runnable {
        override fun run() {
            refreshUi()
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

        layout.addView(makeText("YouTube Companion", 27f, Color.WHITE))
        layout.addView(makeText("Save a video and detect on-screen text", 14f, Color.LTGRAY), marginParams(0, 8, 0, 24))

        urlInput = makeInput("Paste YouTube video URL")
        val saveButton = makeButton("Save Video")
        val watchButton = makeButton("▶ Watch Saved Video")
        savedVideoText = makeText("No video saved yet.", 13f, Color.LTGRAY)

        layout.addView(urlInput, marginParams(0, 0, 0, 12))
        layout.addView(saveButton, marginParams(0, 0, 0, 10))
        layout.addView(watchButton, marginParams(0, 0, 0, 10))
        layout.addView(makeText("Saved video", 18f, Color.WHITE), marginParams(0, 22, 0, 8))
        layout.addView(savedVideoText)

        layout.addView(makeText("Playback position", 18f, Color.WHITE), marginParams(0, 24, 0, 8))
        monitoringText = makeText("Playback monitoring permission not checked", 14f, Color.LTGRAY)
        playbackText = makeText("Waiting for YouTube playback information...", 14f, Color.LTGRAY)
        val notificationPermissionButton = makeButton("Enable Playback Monitoring")
        layout.addView(monitoringText)
        layout.addView(playbackText, marginParams(0, 8, 0, 10))
        layout.addView(notificationPermissionButton)

        layout.addView(makeText("Screen text detection", 18f, Color.WHITE), marginParams(0, 26, 0, 8))
        captureStatusText = makeText("Screen capture is stopped", 14f, Color.LTGRAY)
        val startCaptureButton = makeButton("Start Screen Text Detection")
        val stopCaptureButton = makeButton("Stop Detection")
        layout.addView(captureStatusText)
        layout.addView(startCaptureButton, marginParams(0, 10, 0, 8))
        layout.addView(stopCaptureButton, marginParams(0, 0, 0, 8))

        layout.addView(makeText("Detected messages", 18f, Color.WHITE), marginParams(0, 24, 0, 8))
        detectionsText = makeText("No detections yet.", 14f, Color.LTGRAY)
        layout.addView(detectionsText)

        setContentView(ScrollView(this).apply { addView(layout) })
        loadSavedVideo()

        saveButton.setOnClickListener { saveVideo() }
        watchButton.setOnClickListener { watchVideo() }
        notificationPermissionButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        startCaptureButton.setOnClickListener { requestScreenCapture() }
        stopCaptureButton.setOnClickListener {
            startService(ScreenCaptureService.stopIntent(this))
            toast("Detection stopped")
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

    private fun requestScreenCapture() {
        val savedUrl = prefs.getString("video_url", null)
        if (savedUrl.isNullOrBlank()) {
            toast("Save a YouTube video URL first")
            return
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_SCREEN_CAPTURE)
    }

    @Deprecated("Android activity result callback retained for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SCREEN_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
                toast("Screen text detection started")
            } else {
                toast("Screen capture permission was not granted")
            }
        }
    }

    private fun makeText(value: String, size: Float, color: Int): TextView =
        TextView(this).apply { text = value; textSize = size; setTextColor(color) }

    private fun makeInput(hintText: String): EditText = EditText(this).apply {
        hint = hintText
        setHintTextColor(Color.GRAY)
        setTextColor(Color.WHITE)
        textSize = 15f
        setSingleLine(true)
        setPadding(16, 12, 16, 12)
        setBackgroundColor(Color.rgb(40, 40, 40))
    }

    private fun makeButton(value: String): Button = Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 15f
    }

    private fun marginParams(left: Int, top: Int, right: Int, bottom: Int) =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(left, top, right, bottom) }

    private fun getVideoId(url: String): String? {
        return try {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            when {
                host == "youtu.be" || host == "www.youtu.be" -> uri.lastPathSegment
                host == "youtube.com" || host == "www.youtube.com" || host == "m.youtube.com" ->
                    uri.getQueryParameter("v") ?: uri.pathSegments.let { segments ->
                        val index = segments.indexOfFirst { it == "shorts" || it == "embed" }
                        if (index >= 0) segments.getOrNull(index + 1) else null
                    }
                else -> null
            }
        } catch (_: Exception) { null }
    }

    private fun saveVideo() {
        val url = urlInput.text.toString().trim()
        if (getVideoId(url).isNullOrBlank()) {
            toast("Please enter a valid YouTube URL")
            return
        }
        prefs.edit().putString("video_url", url).apply()
        loadSavedVideo()
        toast("Video saved")
    }

    private fun loadSavedVideo() {
        val url = prefs.getString("video_url", null)
        savedVideoText.text = url ?: "No video saved yet."
        if (!url.isNullOrBlank()) urlInput.setText(url)
    }

    private fun watchVideo() {
        val url = prefs.getString("video_url", null) ?: run {
            toast("Save a video first")
            return
        }
        val id = getVideoId(url) ?: run {
            toast("Invalid saved URL")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$id")))
        } catch (_: Exception) {
            toast("Unable to open YouTube")
        }
    }

    private fun refreshUi() {
        val listenerEnabled = try {
            val listeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            listeners?.contains(packageName) == true
        } catch (_: Exception) { false }

        monitoringText.text = if (listenerEnabled) {
            "Playback monitoring: Permission enabled"
        } else {
            "Playback monitoring: Permission not enabled"
        }

        val detected = prefs.getBoolean("youtube_detected", false)
        if (detected) {
            val title = prefs.getString("youtube_title", "Unknown video")
            val position = prefs.getLong("playback_position", 0L)
            val status = prefs.getString("playback_status", "Unknown")
            playbackText.text = "Video: $title\nStatus: $status\nPosition: ${formatVideoTime(position)}"
        } else {
            playbackText.text = "Waiting for YouTube playback information..."
        }

        captureStatusText.text = prefs.getString("capture_status", "Screen capture is stopped")
        detectionsText.text = formatDetections(prefs.getString(ScreenCaptureService.KEY_DETECTIONS, "[]"))
    }

    private fun formatDetections(raw: String?): String {
        val array = try { JSONArray(raw ?: "[]") } catch (_: Exception) { JSONArray() }
        if (array.length() == 0) return "No detections yet."
        val lines = mutableListOf<String>()
        for (index in array.length() - 1 downTo 0) {
            val item = array.optJSONObject(index) ?: continue
            val position = item.optLong("positionMs", 0L)
            val title = item.optString("videoTitle", "Unknown video")
            lines += "${formatVideoTime(position)}  •  ${item.optString("text")}\n$title"
        }
        return lines.joinToString("\n\n")
    }

    private fun formatVideoTime(milliseconds: Long): String {
        val seconds = milliseconds.coerceAtLeast(0L) / 1000L
        return String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQUEST_SCREEN_CAPTURE = 701
    }
}
