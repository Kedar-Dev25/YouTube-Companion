
package com.kedarnath.youtubecompanion

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*

class MainActivity : Activity() {

    private lateinit var urlInput: EditText
    private lateinit var timestampInput: EditText
    private lateinit var savedVideoText: TextView

    private val prefs by lazy {
        getSharedPreferences("youtube_companion", MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 40, 28, 28)
            setBackgroundColor(Color.rgb(15, 15, 15))
        }

        val title = TextView(this).apply {
            text = "YouTube Companion"
            textSize = 27f
            setTextColor(Color.WHITE)
        }

        val subtitle = TextView(this).apply {
            text = "Save videos. Resume where you left off."
            textSize = 14f
            setTextColor(Color.LTGRAY)
        }

        urlInput = makeInput("Paste YouTube video URL")
        timestampInput = makeInput("Resume timestamp (seconds)").apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText("0")
        }

        val saveButton = makeButton("Save Video")
        val resumeButton = makeButton("Resume Video")

        savedVideoText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.LTGRAY)
        }

        layout.addView(title)
        layout.addView(subtitle, marginParams(0, 8, 0, 35))
        layout.addView(urlInput, marginParams(0, 0, 0, 16))
        layout.addView(saveButton, marginParams(0, 0, 0, 16))
        layout.addView(
            TextView(this).apply {
                text = "Saved video"
                textSize = 18f
                setTextColor(Color.WHITE)
            },
            marginParams(0, 25, 0, 10)
        )
        layout.addView(savedVideoText)
        layout.addView(timestampInput, marginParams(0, 25, 0, 16))
        layout.addView(resumeButton)

        setContentView(layout)

        loadSavedVideo()

        saveButton.setOnClickListener {
            saveVideo()
        }

        resumeButton.setOnClickListener {
            resumeVideo()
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

    private fun makeButton(buttonText: String): Button {
        return Button(this).apply {
            text = buttonText
            isAllCaps = false
            textSize = 16f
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
                host == "youtu.be" || host == "www.youtu.be" ->
                    uri.lastPathSegment

                host.endsWith("youtube.com") ->
                    uri.getQueryParameter("v")
                        ?: uri.pathSegments
                            .let { segments ->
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
        val videoId = getVideoId(url)

        if (videoId.isNullOrBlank()) {
            Toast.makeText(
                this,
                "Please enter a valid YouTube URL",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        prefs.edit()
            .putString("video_url", url)
            .apply()

        loadSavedVideo()

        Toast.makeText(
            this,
            "Video saved successfully!",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun loadSavedVideo() {
        val url = prefs.getString("video_url", null)

        savedVideoText.text = if (url.isNullOrBlank()) {
            "No video saved yet."
        } else {
            url
        }

        if (!url.isNullOrBlank()) {
            urlInput.setText(url)
        }
    }

    private fun resumeVideo() {
        val url = prefs.getString("video_url", null)

        if (url.isNullOrBlank()) {
            Toast.makeText(
                this,
                "Save a video first",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val videoId = getVideoId(url)

        if (videoId.isNullOrBlank()) {
            Toast.makeText(
                this,
                "Invalid saved video URL",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val seconds = timestampInput.text.toString()
            .toLongOrNull() ?: 0L

        val resumeUrl =
            "https://www.youtube.com/watch?v=$videoId&t=$seconds"

        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(resumeUrl))
            )
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Unable to open YouTube",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
