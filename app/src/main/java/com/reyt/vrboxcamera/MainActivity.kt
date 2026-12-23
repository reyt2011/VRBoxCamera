package com.reyt.vrboxcamera

import android.Manifest
import android.content.ContentValues
import android.provider.MediaStore
import android.media.MediaScannerConnection
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Environment
import android.view.Gravity
import android.widget.FrameLayout
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.Camera
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var stereoPreview: StereoPreviewView
    private lateinit var status: TextView
    private lateinit var recordButton: Button
    private lateinit var stopButton: Button
    private lateinit var cameraButton: Button
    private lateinit var zoomButton: Button
    private lateinit var qualityButton: Button
    private lateinit var countdownLabel: TextView
    private lateinit var countdownSeek: SeekBar
    private lateinit var controlsPanel: LinearLayout

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var wideMode = false
    private var widePhysicalCameraId: String? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var countdownTimer: CountDownTimer? = null
    private var frontCamera = false
    private var qualityIndex = 1 // Start at 720p to reduce recording load on mid-range phones.
    private var countdownSeconds = 3
    private var lastTapAt = 0L
    private var recordingActive = false
    private val qualities = listOf(Quality.FHD, Quality.HD, Quality.SD)
    private val qualityNames = listOf("1080p", "720p", "480p")

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.CAMERA] == true) startCamera()
        else status.text = "Разреши доступ к камере в настройках Android"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        if (hasPermissions()) startCamera() else permissionLauncher.launch(
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        )
    }

    private fun buildUi() {
        // Landscape camera layout: large dual-eye preview on the left, compact controls on the right.
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundColor(0xFF080B12.toInt())
        }

        val previewArea = FrameLayout(this).apply {
            background = rounded(0xFF000000.toInt(), 18)
            clipToOutline = true
        }
        stereoPreview = StereoPreviewView(this)
        previewArea.addView(stereoPreview, FrameLayout.LayoutParams(-1, -1))
        stopButton = Button(this).apply {
            text = "■  СТОП"
            textSize = 14f
            visibility = View.GONE
            setOnClickListener { stopRecording() }
        }
        styleButton(stopButton, 0xFF3A202A.toInt(), 0xFFFFAAB2.toInt(), 16)
        previewArea.addView(stopButton, FrameLayout.LayoutParams(dp(132), dp(54), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(18)
        })
        var lastPreviewTap = 0L
        previewArea.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP && recordingActive) {
                val now = System.currentTimeMillis()
                if (now - lastPreviewTap in 1..450) {
                    stopButton.visibility = View.VISIBLE
                    lastPreviewTap = 0L
                } else {
                    lastPreviewTap = now
                }
            }
            true
        }
        root.addView(previewArea, LinearLayout.LayoutParams(0, -1, 1f).apply {
            marginEnd = dp(8)
        })

        controlsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(0xFF151B28.toInt(), 18)
        }
        val panelWidth = dp(224)

        val brand = TextView(this).apply {
            text = "VR CAMERA"
            textSize = 17f
            setTextColor(0xFFF3F6FC.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        controlsPanel.addView(brand, LinearLayout.LayoutParams(-1, dp(30)))
        val subtitle = TextView(this).apply {
            text = "STEREO VIDEO"
            textSize = 9f
            setTextColor(0xFF8290A8.toInt())
            gravity = Gravity.CENTER
        }
        controlsPanel.addView(subtitle, LinearLayout.LayoutParams(-1, dp(18)))

        cameraButton = Button(this).apply {
            text = "↻  СМЕНИТЬ КАМЕРУ"
            textSize = 11f
            setOnClickListener {
                frontCamera = !frontCamera
                startCamera()
            }
        }
        styleButton(cameraButton, 0xFF252F41.toInt(), 0xFFEAF1FC.toInt(), 12)
        controlsPanel.addView(cameraButton, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })

        zoomButton = Button(this).apply {
            text = "1.0x"
            textSize = 12f
            setOnClickListener { toggleWideMode() }
        }
        styleButton(zoomButton, 0xFF253B55.toInt(), 0xFF9ED0FF.toInt(), 12)
        controlsPanel.addView(zoomButton, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(6) })

        val qualityCaption = TextView(this).apply {
            text = "КАЧЕСТВО ВИДЕО"
            textSize = 9f
            letterSpacing = 0.1f
            setTextColor(0xFF8290A8.toInt())
            gravity = Gravity.CENTER
        }
        controlsPanel.addView(qualityCaption, LinearLayout.LayoutParams(-1, dp(22)).apply { topMargin = dp(8) })
        qualityButton = Button(this).apply {
            text = qualityNames[qualityIndex]
            textSize = 13f
            setOnClickListener {
                qualityIndex = (qualityIndex + 1) % qualities.size
                text = qualityNames[qualityIndex]
                startCamera()
            }
        }
        styleButton(qualityButton, 0xFF253B55.toInt(), 0xFFB8DCFF.toInt(), 12)
        controlsPanel.addView(qualityButton, LinearLayout.LayoutParams(-1, dp(38)))

        countdownLabel = TextView(this).apply {
            text = "ТАЙМЕР • $countdownSeconds СЕК."
            textSize = 9f
            letterSpacing = 0.06f
            setTextColor(0xFF8290A8.toInt())
            gravity = Gravity.CENTER
        }
        controlsPanel.addView(countdownLabel, LinearLayout.LayoutParams(-1, dp(22)).apply { topMargin = dp(6) })
        countdownSeek = SeekBar(this).apply {
            max = 10
            progress = countdownSeconds
            progressTintList = android.content.res.ColorStateList.valueOf(0xFF63B8FF.toInt())
            thumbTintList = android.content.res.ColorStateList.valueOf(0xFFEAF5FF.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    countdownSeconds = progress
                    countdownLabel.text = "ТАЙМЕР • $countdownSeconds СЕК."
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        controlsPanel.addView(countdownSeek, LinearLayout.LayoutParams(-1, dp(40)))

        status = TextView(this).apply {
            text = "КАМЕРА ГОТОВА"
            textSize = 10f
            setTextColor(0xFFB5C2D6.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        }
        controlsPanel.addView(status, LinearLayout.LayoutParams(-1, 0, 1f))

        recordButton = Button(this).apply {
            text = "●  ЗАПИСЬ"
            textSize = 13f
            setOnClickListener { beginCountdown() }
        }
        styleButton(recordButton, 0xFFE54858.toInt(), 0xFFFFFFFF.toInt(), 14)
        controlsPanel.addView(recordButton, LinearLayout.LayoutParams(-1, dp(52)))
        root.addView(controlsPanel, LinearLayout.LayoutParams(panelWidth, -1))
        setContentView(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun styleButton(button: Button, backgroundColor: Int, textColor: Int, radiusDp: Int) {
        button.background = rounded(backgroundColor, radiusDp)
        button.setTextColor(textColor)
        button.setAllCaps(false)
        button.minHeight = 0
        button.minimumHeight = 0
        button.minWidth = 0
        button.minimumWidth = 0
        button.setPadding(dp(10), 0, dp(10), 0)
        button.stateListAnimator = null
        button.elevation = dp(2).toFloat()
    }

    private fun hasPermissions(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                provider.unbindAll()
                val selector = if (frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(qualities[qualityIndex]))
                    .build()

                // Select the physical ultra-wide lens for BOTH preview and recorded video.
                // CameraX requires all bound use cases to use the same physical camera ID.
                widePhysicalCameraId = if (wideMode) findUltraWidePhysicalCameraId(provider, selector) else null
                val previewBuilder = Preview.Builder()
                val videoBuilder = VideoCapture.Builder(recorder)
                widePhysicalCameraId?.let { physicalId ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        Camera2Interop.Extender(previewBuilder).setPhysicalCameraId(physicalId)
                        Camera2Interop.Extender(videoBuilder).setPhysicalCameraId(physicalId)
                    }
                }
                val capture = videoBuilder.build()
                // One CameraX stream feeds an OpenGL renderer that draws it for both VR eyes.
                val single = previewBuilder.build().also {
                    it.setSurfaceProvider(stereoPreview.surfaceProvider)
                }
                boundCamera = provider.bindToLifecycle(this, selector, single, capture)
                videoCapture = capture
                if (wideMode && widePhysicalCameraId == null) {
                    val minZoom = boundCamera?.cameraInfo?.zoomState?.value?.minZoomRatio ?: 1f
                    if (minZoom <= 0.6f) {
                        boundCamera?.cameraControl?.setZoomRatio(0.6f)
                    } else {
                        wideMode = false
                        Toast.makeText(this, "Телефон не открыл ультраширокую камеру через CameraX", Toast.LENGTH_LONG).show()
                    }
                }
                zoomButton.text = if (wideMode) "0.6x" else "1.0x"
                status.text = if (wideMode) "ШИРОКИЙ УГОЛ • 0.6x" else "VR СТЕРЕО ГОТОВО • ${qualityNames[qualityIndex]}"
            } catch (e: Exception) {
                status.text = "Ошибка камеры: ${e.localizedMessage ?: "неизвестно"}"
            }
        }, ContextCompat.getMainExecutor(this))
    }


    private fun toggleWideMode() {
        if (boundCamera == null) return
        wideMode = !wideMode
        status.text = if (wideMode) "Переключаю на ультраширокую камеру…" else "Возвращаю основную камеру…"
        startCamera()
    }

    private fun findUltraWidePhysicalCameraId(
        provider: ProcessCameraProvider,
        selector: CameraSelector
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            val logicalInfo = provider.availableCameraInfos.firstOrNull { info ->
                try {
                    val facing = Camera2CameraInfo.from(info)
                        .getCameraCharacteristic(CameraCharacteristics.LENS_FACING)
                    facing == CameraCharacteristics.LENS_FACING_BACK
                } catch (_: Exception) { false }
            } ?: return null
            val logicalId = Camera2CameraInfo.from(logicalInfo).cameraId
            val logicalChars = manager.getCameraCharacteristics(logicalId)
            val mainFocal = logicalChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.minOrNull() ?: Float.MAX_VALUE
            logicalChars.physicalCameraIds
                .mapNotNull { id ->
                    val chars = manager.getCameraCharacteristics(id)
                    val facing = chars.get(CameraCharacteristics.LENS_FACING)
                    val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        ?.minOrNull()
                    if (facing == CameraCharacteristics.LENS_FACING_BACK && focal != null && focal < mainFocal * 0.8f) {
                        id to focal
                    } else null
                }
                .minByOrNull { it.second }
                ?.first
        } catch (_: Exception) {
            null
        }
    }

    private fun beginCountdown() {
        if (recording != null || countdownTimer != null) return
        if (videoCapture == null) {
            Toast.makeText(this, "Камера ещё запускается", Toast.LENGTH_SHORT).show()
            return
        }
        recordButton.isEnabled = false
        if (countdownSeconds == 0) {
            startRecordingNow()
            return
        }
        countdownTimer = object : CountDownTimer(countdownSeconds * 1000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val seconds = (millisUntilFinished + 999L) / 1000L
                status.text = "ЗАПИСЬ НАЧНЁТСЯ ЧЕРЕЗ $seconds…"
                recordButton.text = "Старт через $seconds"
            }
            override fun onFinish() {
                countdownTimer = null
                startRecordingNow()
            }
        }.start()
    }

    private fun startRecordingNow() {
        val capture = videoCapture ?: return
        val fileName = "VRBox_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"
        val legacyFile = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
            File(dir, fileName)
        } else null

        // Android 10+: write directly into the public Movies/VRBoxCamera gallery folder.
        // Older Android versions use the app folder and are indexed after recording.
        // Keep the concrete CameraX output type: prepareRecording has overloads
        // for each output type and does not accept the OutputOptions base class.
        var pending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/VRBoxCamera")
            }
            val mediaOptions = MediaStoreOutputOptions.Builder(
                contentResolver,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            ).setContentValues(values).build()
            capture.output.prepareRecording(this, mediaOptions)
        } else {
            val fileOptions = FileOutputOptions.Builder(legacyFile!!).build()
            capture.output.prepareRecording(this, fileOptions)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            pending = pending.withAudioEnabled()
        }
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    recordingActive = true
                    controlsPanel.visibility = View.GONE
                    stopButton.visibility = View.GONE
                    recordButton.isEnabled = true
                    recordButton.text = "● ИДЁТ ЗАПИСЬ"
                    status.text = "ЗАПИСЬ ИДЁТ • ДВОЙНОЕ КАСАНИЕ — ПОКАЗАТЬ СТОП"
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recordingActive = false
                    stopButton.visibility = View.GONE
                    controlsPanel.visibility = View.VISIBLE
                    recordButton.isEnabled = true
                    recordButton.text = "●  НАЧАТЬ ЗАПИСЬ"
                    if (!event.hasError() && legacyFile != null) {
                        MediaScannerConnection.scanFile(
                            this,
                            arrayOf(legacyFile.absolutePath),
                            arrayOf("video/mp4"),
                            null
                        )
                    }
                    status.text = if (event.hasError()) "Ошибка сохранения" else "Сохранено: $fileName"
                    Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun stopRecording() {
        countdownTimer?.cancel()
        countdownTimer = null
        recording?.stop()
        stopButton.visibility = View.GONE
        status.text = "Завершаю сохранение видео…"
    }

    override fun onResume() {
        super.onResume()
        if (::stereoPreview.isInitialized) stereoPreview.onResume()
    }

    override fun onPause() {
        if (::stereoPreview.isInitialized) stereoPreview.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        countdownTimer?.cancel()
        recording?.stop()
        cameraProvider?.unbindAll()
        super.onDestroy()
    }
}
