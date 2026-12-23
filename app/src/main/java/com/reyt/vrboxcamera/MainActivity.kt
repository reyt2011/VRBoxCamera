package com.reyt.vrboxcamera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var leftPreview: PreviewView
    private lateinit var rightPreview: PreviewView
    private lateinit var status: TextView
    private lateinit var recordButton: Button
    private lateinit var cameraButton: Button
    private lateinit var qualityButton: Button
    private lateinit var executor: ExecutorService

    private var cameraProvider: ProcessCameraProvider? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var frontCamera = false
    private var qualityIndex = 0
    private val qualities = listOf(Quality.FHD, Quality.HD, Quality.SD)
    private val qualityNames = listOf("1080p", "720p", "480p")

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val cameraGranted = result[Manifest.permission.CAMERA] == true
        if (cameraGranted) startCamera()
        else status.text = "Нужно разрешить доступ к камере"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        executor = Executors.newSingleThreadExecutor()
        buildUi()
        if (hasPermissions()) startCamera() else permissionLauncher.launch(
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        )
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF080B10.toInt())
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 12, 8)
            setBackgroundColor(0xFF111923.toInt())
        }
        status = TextView(this).apply {
            text = "VR BOX CAMERA"
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
        }
        header.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        cameraButton = Button(this).apply {
            text = "Камера: задняя"
            setOnClickListener {
                frontCamera = !frontCamera
                cameraButton.text = if (frontCamera) "Камера: передняя" else "Камера: задняя"
                startCamera()
            }
        }
        header.addView(cameraButton)
        root.addView(header)

        val previews = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF000000.toInt())
        }
        leftPreview = makePreview()
        rightPreview = makePreview()
        previews.addView(leftPreview, LinearLayout.LayoutParams(0, 0, 1f).apply { height = 0; weight = 1f })
        previews.addView(rightPreview, LinearLayout.LayoutParams(0, 0, 1f).apply { height = 0; weight = 1f })
        root.addView(previews, LinearLayout.LayoutParams(-1, 0, 1f))

        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(8, 4, 8, 8)
            setBackgroundColor(0xFF111923.toInt())
        }
        qualityButton = Button(this).apply {
            text = "Качество: 1080p"
            setOnClickListener {
                qualityIndex = (qualityIndex + 1) % qualities.size
                text = "Качество: ${qualityNames[qualityIndex]}"
                startCamera()
            }
        }
        recordButton = Button(this).apply {
            text = "● Запись"
            setOnClickListener { toggleRecording() }
        }
        controls.addView(qualityButton)
        controls.addView(recordButton)
        root.addView(controls)
        setContentView(root)
    }

    private fun makePreview() = PreviewView(this).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FILL_CENTER
    }

    private fun hasPermissions(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                provider.unbindAll()

                val selector = if (frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA
                    else CameraSelector.DEFAULT_BACK_CAMERA

                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(qualities[qualityIndex]))
                    .build()
                val capture = VideoCapture.withOutput(recorder)

                val left = Preview.Builder().build().also {
                    it.setSurfaceProvider(leftPreview.surfaceProvider)
                }
                val right = Preview.Builder().build().also {
                    it.setSurfaceProvider(rightPreview.surfaceProvider)
                }

                try {
                    provider.bindToLifecycle(this, selector, left, right, capture)
                    status.text = "VR режим • ${qualityNames[qualityIndex]} • SBS"
                } catch (dualError: Exception) {
                    // Some phones do not support two independent preview outputs.
                    // Keep the app usable with a single camera preview rather than crashing.
                    provider.unbindAll()
                    val single = Preview.Builder().build().also {
                        it.setSurfaceProvider(leftPreview.surfaceProvider)
                    }
                    provider.bindToLifecycle(this, selector, single, capture)
                    rightPreview.visibility = View.INVISIBLE
                    status.text = "Один экран: телефон не поддержал два preview"
                }
                videoCapture = capture
            } catch (e: Exception) {
                status.text = "Ошибка камеры: ${e.localizedMessage ?: "неизвестно"}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun toggleRecording() {
        val capture = videoCapture ?: run {
            Toast.makeText(this, "Камера ещё запускается", Toast.LENGTH_SHORT).show()
            return
        }
        if (recording != null) {
            recording?.stop()
            recording = null
            recordButton.text = "● Запись"
            return
        }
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
                    recordButton.text = "■ Стоп"
                    status.text = "Идёт запись…"
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recordButton.text = "● Запись"
                    status.text = if (event.hasError()) "Ошибка сохранения видео" else "Сохранено: ${file.name}"
                    Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onDestroy() {
        recording?.stop()
        cameraProvider?.unbindAll()
        executor.shutdown()
        super.onDestroy()
    }
}
