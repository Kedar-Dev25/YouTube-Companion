package com.kedarnath.youtubecompanion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class ScreenCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val processingFrame = AtomicBoolean(false)
    private var phraseWasVisible = false
    private var lastDetectionAt = 0L
    private var lastFrameStartedAt = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopCapture()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
            return START_NOT_STICKY
        }

        if (projection != null) return START_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val resultData = getResultData(intent)
        if (resultCode == 0 || resultData == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, resultData)
            startScreenCapture()
        } catch (error: Exception) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_CAPTURE_STATUS, "Unable to start screen capture: ${error.message}")
                .apply()
            stopCapture()
            stopSelf()
        }

        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun getResultData(intent: Intent?): Intent? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
    }

    private fun startScreenCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)

        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        workerThread = HandlerThread("CompanionOcrWorker").also { it.start() }
        workerHandler = Handler(workerThread!!.looper)
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader -> processLatestFrame(reader) }, workerHandler)

        val activeProjection = projection ?: return
        activeProjection.registerCallback(projectionCallback, workerHandler)
        virtualDisplay = activeProjection.createVirtualDisplay(
            "YouTubeCompanionCapture",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            workerHandler
        )

        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_CAPTURE_STATUS, "Screen text detection is running")
            .apply()
    }

    private fun processLatestFrame(reader: ImageReader) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastFrameStartedAt < 500L) {
            try { reader.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }
        lastFrameStartedAt = now

        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return

        if (!processingFrame.compareAndSet(false, true)) {
            image.close()
            return
        }

        val bitmap = try {
            imageToBitmap(image)
        } catch (_: Exception) {
            null
        } finally {
            image.close()
        }

        if (bitmap == null) {
            processingFrame.set(false)
            return
        }

        val input = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(input)
            .addOnSuccessListener { result ->
                val normalized = result.text.lowercase(Locale.ROOT)
                    .replace("’", "'")
                    .replace(Regex("[^a-z0-9']+"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()

                val phraseFound = normalized.contains("we'll be right back") ||
                    normalized.contains("we ll be right back") ||
                    normalized.contains("well be right back")

                if (phraseFound && !phraseWasVisible) {
                    recordDetection()
                }
                phraseWasVisible = phraseFound
            }
            .addOnFailureListener {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(KEY_CAPTURE_STATUS, "OCR error: ${it.localizedMessage}")
                    .apply()
            }
            .addOnCompleteListener {
                bitmap.recycle()
                processingFrame.set(false)
            }
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        val buffer = plane.buffer
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return cropped
    }

    private fun recordDetection() {
        val now = System.currentTimeMillis()
        if (now - lastDetectionAt < 2500L) return
        lastDetectionAt = now

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val videoPositionMs = prefs.getLong("playback_position", 0L).coerceAtLeast(0L)
        val title = prefs.getString("youtube_title", "Unknown video") ?: "Unknown video"
        val videoUrl = prefs.getString("video_url", "") ?: ""
        val detections = try {
            JSONArray(prefs.getString(KEY_DETECTIONS, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }

        val entry = JSONObject().apply {
            put("text", TARGET_PHRASE)
            put("positionMs", videoPositionMs)
            put("videoTitle", title)
            put("videoUrl", videoUrl)
            put("detectedAt", now)
        }
        detections.put(entry)
        while (detections.length() > 100) detections.remove(0)

        prefs.edit()
            .putString(KEY_DETECTIONS, detections.toString())
            .putString(KEY_LAST_DETECTION, formatVideoTime(videoPositionMs))
            .putString(KEY_CAPTURE_STATUS, "Detected target text")
            .apply()
    }

    private fun formatVideoTime(milliseconds: Long): String {
    val totalSeconds = milliseconds / 1000L

    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60

    return if (hours > 0) {
        String.format(
            Locale.getDefault(),
            "%d:%02d:%02d",
            hours,
            minutes,
            seconds
        )
    } else {
        String.format(
            Locale.getDefault(),
            "%d:%02d",
            minutes,
            seconds
        )
    }
}

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("YouTube Companion is monitoring")
            .setContentText("Screen text recognition is active. Tap Stop in the app to end it.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Screen text detection",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun stopCapture() {
        try { virtualDisplay?.release() } catch (_: Exception) { }
        virtualDisplay = null
        try { imageReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) { }
        try { imageReader?.close() } catch (_: Exception) { }
        imageReader = null
        try { projection?.unregisterCallback(projectionCallback) } catch (_: Exception) { }
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        try { recognizer.close() } catch (_: Exception) { }
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_CAPTURE_STATUS, "Screen text detection stopped")
            .apply()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.kedarnath.youtubecompanion.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val PREFS = "youtube_companion"
        const val KEY_DETECTIONS = "ocr_detections"
        const val KEY_CAPTURE_STATUS = "capture_status"
        const val KEY_LAST_DETECTION = "last_detection"
        const val NOTIFICATION_ID = 42
        const val CHANNEL_ID = "companion_screen_capture"
        const val TARGET_PHRASE = "We'll be right back"

        fun stopIntent(context: Context): Intent =
            Intent(context, ScreenCaptureService::class.java).setAction(ACTION_STOP)
    }
}
