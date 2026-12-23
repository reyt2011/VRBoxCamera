package com.reyt.vrboxcamera

import android.Manifest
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
            setPadding(12, 8, 12, 10)
            setBackgroundColor(0xFF080D16.toInt())
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 8, 8, 8)
            setBackgroundColor(0xFF151F30.toInt())
        }
        status = TextView(this).apply {
            text = "VR BOX CAMERA  •  ГОТОВА"
            textSize = 14f
            setTextColor(0xFFEAF2FF.toInt())
        }
        header.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        cameraButton = Button(this).apply {
            text = "Задняя камера"
            setOnClickListener {
                frontCamera = !frontCamera
                text = if (frontCamera) "Передняя камера" else "Задняя камера"
                startCamera()
            }
        }
        header.addView(cameraButton)
        zoomButton = Button(this).apply {
            text = "1.0x"
            setOnClickListener { toggleWideMode() }
        }
        header.addView(zoomButton)
        root.addView(header)

        val previewPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(3, 8, 3, 8)
            setBackgroundColor(0xFF000000.toInt())
        }
        stereoPreview = StereoPreviewView(this)
        previewPanel.addView(stereoPreview, LinearLayout.LayoutParams(-1, -1))
        previewPanel.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                val now = System.currentTimeMillis()
                if (recordingActive && now - lastTapAt in 1..450) {
                    stopButton.visibility = View.VISIBLE
                    status.text = "Кнопка остановки открыта"
                    lastTapAt = 0L
                } else {
                    lastTapAt = now
                }
            }
            true
        }
        root.addView(previewPanel, LinearLayout.LayoutParams(-1, 0, 1f))

        val settings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 8, 12, 4)
            setBackgroundColor(0xFF151F30.toInt())
        }
        val settingsTitle = TextView(this).apply {
            text = "НАСТРОЙКИ ЗАПИСИ"
            textSize = 12f
            setTextColor(0xFF8FB8FF.toInt())
        }
        settings.addView(settingsTitle)
        countdownLabel = TextView(this).apply {
            text = "Обратный отсчёт: 3 сек."
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
        }
        settings.addView(countdownLabel)
        countdownSeek = SeekBar(this).apply {
            max = 10
            progress = countdownSeconds
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    countdownSeconds = progress
                    countdownLabel.text = "Обратный отсчёт: $countdownSeconds сек."
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        settings.addView(countdownSeek)
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        qualityButton = Button(this).apply {
            text = "Качество: 720p"
            setOnClickListener {
                qualityIndex = (qualityIndex + 1) % qualities.size
                text = "Качество: ${qualityNames[qualityIndex]}"
                startCamera()
            }
        }
        recordButton = Button(this).apply {
            text = "●  НАЧАТЬ ЗАПИСЬ"
            setOnClickListener { beginCountdown() }
        }
        stopButton = Button(this).apply {
            text = "■  ОСТАНОВИТЬ"
            visibility = View.GONE
            setOnClickListener { stopRecording() }
        }
        row.addView(qualityButton)
        row.addView(recordButton)
        row.addView(stopButton)
        settings.addView(row)
        root.addView(settings)
        setContentView(root)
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
        val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
        val file = File(dir, "VRBox_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4")
        val options = FileOutputOptions.Builder(file).build()
        var pending = capture.output.prepareRecording(this, options)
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
                    status.text = if (event.hasError()) "Ошибка сохранения" else "Сохранено: ${file.name}"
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
