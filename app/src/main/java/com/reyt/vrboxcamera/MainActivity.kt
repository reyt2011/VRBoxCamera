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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
            setBackgroundColor(0xFF080B12.toInt())
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(10), dp(10))
            background = rounded(0xFF151B28.toInt(), 18)
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val brandTitle = TextView(this).apply {
            text = "VR CAMERA"
            textSize = 17f
            setTextColor(0xFFF3F6FC.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val brandSub = TextView(this).apply {
            text = "STEREO VIDEO"
            textSize = 9f
            setTextColor(0xFF8290A8.toInt())
            letterSpacing = 0.16f
        }
        brand.addView(brandTitle)
        brand.addView(brandSub)
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))

        cameraButton = Button(this).apply {
            text = "↻"
            textSize = 19f
            contentDescription = "Переключить камеру"
            setOnClickListener {
                frontCamera = !frontCamera
                startCamera()
                Toast.makeText(this@MainActivity, if (frontCamera) "Передняя камера" else "Задняя камера", Toast.LENGTH_SHORT).show()
            }
        }
        styleButton(cameraButton, 0xFF252F41.toInt(), 0xFFEAF1FC.toInt(), 42)
        header.addView(cameraButton, LinearLayout.LayoutParams(dp(46), dp(42)).apply {
            marginEnd = dp(8)
        })

        zoomButton = Button(this).apply {
            text = "1.0x"
            textSize = 12f
            setOnClickListener { toggleWideMode() }
        }
        styleButton(zoomButton, 0xFF253B55.toInt(), 0xFF9ED0FF.toInt(), 42)
        header.addView(zoomButton, LinearLayout.LayoutParams(dp(66), dp(42)))
        root.addView(header, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(10)
        })

        val previewFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = rounded(0xFF1B2636.toInt(), 24)
        }
        val previewPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rounded(0xFF000000.toInt(), 21)
            clipToOutline = true
        }
        stereoPreview = StereoPreviewView(this)
        previewPanel.addView(stereoPreview, LinearLayout.LayoutParams(-1, -1))
        previewPanel.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                val now = System.currentTimeMillis()
                if (recordingActive && now - lastTapAt in 1..450) {
                    stopButton.visibility = View.VISIBLE
                    status.text = "КОСНИТЕСЬ «СТОП» ДЛЯ ЗАВЕРШЕНИЯ"
                    lastTapAt = 0L
                } else {
                    lastTapAt = now
                }
            }
            true
        }
        previewFrame.addView(previewPanel, LinearLayout.LayoutParams(-1, 0, 1f))
        val previewHint = TextView(this).apply {
            text = "ЛЕВЫЙ ГЛАЗ                         ПРАВЫЙ ГЛАЗ"
            textSize = 9f
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
            setTextColor(0xFF687991.toInt())
            setPadding(0, dp(7), 0, dp(4))
        }
        previewFrame.addView(previewHint)
        root.addView(previewFrame, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            bottomMargin = dp(10)
        })

        val settings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(0xFF151B28.toInt(), 20)
        }
        val statusRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        val statusDot = TextView(this).apply {
            text = "●"
            textSize = 10f
            setTextColor(0xFF4DD6A0.toInt())
        }
        status = TextView(this).apply {
            text = "КАМЕРА ГОТОВА"
            textSize = 10f
            letterSpacing = 0.08f
            setTextColor(0xFFB5C2D6.toInt())
            setPadding(dp(7), 0, 0, 0)
        }
        statusRow.addView(statusDot)
        statusRow.addView(status)
        settings.addView(statusRow)

        val divider = View(this).apply {
            setBackgroundColor(0xFF283346.toInt())
        }
        settings.addView(divider, LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        })

        val optionsRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        val qualityColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val qualityCaption = TextView(this).apply {
            text = "КАЧЕСТВО"
            textSize = 9f
            letterSpacing = 0.12f
            setTextColor(0xFF8290A8.toInt())
        }
        qualityButton = Button(this).apply {
            text = "720p"
            textSize = 13f
            setOnClickListener {
                qualityIndex = (qualityIndex + 1) % qualities.size
                text = qualityNames[qualityIndex]
                startCamera()
            }
        }
        styleButton(qualityButton, 0xFF253B55.toInt(), 0xFFB8DCFF.toInt(), 42)
        qualityColumn.addView(qualityCaption)
        qualityColumn.addView(qualityButton, LinearLayout.LayoutParams(dp(88), dp(42)).apply {
            topMargin = dp(5)
        })
        optionsRow.addView(qualityColumn, LinearLayout.LayoutParams(0, -2, 1f))

        val countdownColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        countdownLabel = TextView(this).apply {
            text = "ТАЙМЕР  •  3 СЕК."
            textSize = 9f
            letterSpacing = 0.08f
            setTextColor(0xFF8290A8.toInt())
        }
        countdownSeek = SeekBar(this).apply {
            max = 10
            progress = countdownSeconds
            progressTintList = android.content.res.ColorStateList.valueOf(0xFF63B8FF.toInt())
            thumbTintList = android.content.res.ColorStateList.valueOf(0xFFEAF5FF.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    countdownSeconds = progress
                    countdownLabel.text = "ТАЙМЕР  •  $countdownSeconds СЕК."
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        countdownColumn.addView(countdownLabel)
        countdownColumn.addView(countdownSeek, LinearLayout.LayoutParams(-1, dp(42)))
        optionsRow.addView(countdownColumn, LinearLayout.LayoutParams(0, -2, 1.5f))
        settings.addView(optionsRow)

        val actionRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        recordButton = Button(this).apply {
            text = "●  НАЧАТЬ ЗАПИСЬ"
            textSize = 13f
            setOnClickListener { beginCountdown() }
        }
        styleButton(recordButton, 0xFFE54858.toInt(), 0xFFFFFFFF.toInt(), 50)
        actionRow.addView(recordButton, LinearLayout.LayoutParams(0, dp(50), 1f).apply {
            marginEnd = dp(8)
        })
        stopButton = Button(this).apply {
            text = "■  СТОП"
            textSize = 12f
            visibility = View.GONE
            setOnClickListener { stopRecording() }
        }
        styleButton(stopButton, 0xFF3A202A.toInt(), 0xFFFFAAB2.toInt(), 50)
        actionRow.addView(stopButton, LinearLayout.LayoutParams(dp(104), dp(50)))
        settings.addView(actionRow)
        root.addView(settings, LinearLayout.LayoutParams(-1, -2))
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
                    recordButton.isEnabled = true
                    recordButton.text = "● ИДЁТ ЗАПИСЬ"
                    status.text = "ЗАПИСЬ ИДЁТ • ДВОЙНОЕ КАСАНИЕ — ПОКАЗАТЬ СТОП"
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recordingActive = false
                    stopButton.visibility = View.GONE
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
                    status.text = if (event.hasError()) "Ошибка сохранения" else "Сохранено в галерею: $fileName"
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
