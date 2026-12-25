package com.reyt.vrboxcamera

import android.Manifest
import android.content.ContentValues
import android.provider.MediaStore
import android.media.MediaScannerConnection
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.graphics.ImageFormat
import android.media.ImageReader
import android.media.MediaRecorder
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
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
import android.widget.EditText
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.Camera
import androidx.camera.core.Preview
import androidx.camera.core.ImageAnalysis
import android.util.Size
import java.util.concurrent.Executors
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
    private lateinit var recordingMenu: LinearLayout
    private lateinit var torchButton: Button
    private var torchOn = false
    private val menuPinchArmedHands = mutableSetOf<Int>()
    private val menuPinchFrames = mutableMapOf<Int, Int>()
    private var openPalmStableFrames = 0
    private var browserPinchStableFrames = 0
    private var browserFistStableFrames = 0
    private var browserTwoFistStableFrames = 0
    private var cubeDragPoint: Pair<Float, Float>? = null
    private var cubeResizeStartCenter: Pair<Float, Float>? = null
    private var cubeResizeStartAngle = 0f
    private var palmHoldStartedMs = 0L
    private var palmReleaseStartedMs = 0L
    private var palmGestureLatched = false
    private var directRequest: CaptureRequest.Builder? = null
    private lateinit var cameraButton: Button
    private lateinit var cameraRotationButton: Button
    private lateinit var trackerRotationButton: Button
    private lateinit var zoomButton: Button
    private lateinit var zoomSeekBar: SeekBar
    private lateinit var qualityButton: Button
    private lateinit var countdownLabel: TextView
    private lateinit var countdownSeek: SeekBar
    private lateinit var controlsPanel: LinearLayout
    private lateinit var controlsScroll: ScrollView
    private lateinit var rotationControls: LinearLayout
    private lateinit var recordDot: View
    private lateinit var handTrackingButton: Button
    private lateinit var trackerModeButton: Button
    private lateinit var handVisualButton: Button
    private var trackerDelegateMode = TrackerDelegateMode.AUTO
    private var handVisualMode = HandVisualMode.COLORED
    private lateinit var handOverlay: HandTrackingOverlay
    private lateinit var noteOverlay: NoteOverlay
    private lateinit var handTrackingStatus: TextView
    private var lastHandStatusCount = -1
    private val handFoundBackground by lazy { rounded(0xCC176B4B.toInt(), 10) }
    private val handMissingBackground by lazy { rounded(0xCC7A2630.toInt(), 10) }
    private lateinit var browserLayer: FrameLayout
    private lateinit var browserAddress: TextView
    private val browserAddressViews = mutableListOf<TextView>()
    private val browserPages = mutableListOf<WebView>()
    private val browserKeyboards = mutableListOf<LinearLayout>()
    private lateinit var browserStereoWindow: LinearLayout
    private lateinit var spatialCubeOverlay: SpatialCubeOverlay
    private var cubeResizeStartDistance = 0f
    private var cubeResizeStartScale = 1f
    private var browserVisible = false
    private var browserPinchLatched = false
    private var browserKeyboardRussian = true
    private var browserDragPoint: Pair<Float, Float>? = null
    private var browserResizeStartDistance = 0f
    private var browserResizeStartScale = 1f
    private var browserResizeStartCenter: Pair<Float, Float>? = null
    private var browserDragStartTranslation = Pair(0f, 0f)

    private var cameraProvider: ProcessCameraProvider? = null
    private var handAnalysis: ImageAnalysis? = null
    private var handAnalyzer: HandLandmarkAnalyzer? = null
    private val handExecutor = Executors.newSingleThreadExecutor()
    private val camera2AnalysisThread = HandlerThread("Camera2HandAnalysis").apply { start() }
    private val camera2AnalysisHandler = Handler(camera2AnalysisThread.looper)
    private var handTrackingEnabled = false
    private var boundCamera: Camera? = null
    private var wideMode = false
    private data class WideCameraTarget(val logicalCameraId: String, val physicalCameraId: String?, val focalLength: Float)
    private var activeWideTarget: WideCameraTarget? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var countdownTimer: CountDownTimer? = null
    private var frontCamera = false
    private var cameraRotationAdjustmentDegrees = 0
    private var trackerRotationAdjustmentDegrees = 0
    private var selectedCameraId: String? = null
    private var selectedPhysicalCameraId: String? = null
    private var discoveredHiddenCameraIds: List<String> = emptyList()
    private var camera2PreviewDevice: CameraDevice? = null
    private var camera2PreviewSession: CameraCaptureSession? = null
    private var camera2PreviewSurface: android.view.Surface? = null
    private var camera2HandReader: ImageReader? = null
    private var camera2SensorOrientation: Int = 0

    private var camera2MediaRecorder: MediaRecorder? = null
    private var camera2OutputUri: Uri? = null
    private var camera2OutputDescriptor: ParcelFileDescriptor? = null
    private var camera2RecordingActive = false
    private var usingDirectCamera2 = false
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
        trackerDelegateMode = try {
            TrackerDelegateMode.valueOf(getSharedPreferences("vrbox_settings", MODE_PRIVATE)
                .getString("tracker_delegate", "AUTO") ?: "AUTO")
        } catch (_: Exception) { TrackerDelegateMode.AUTO }
        handVisualMode = try {
            HandVisualMode.valueOf(getSharedPreferences("vrbox_settings", MODE_PRIVATE)
                .getString("hand_visual_mode", "COLORED") ?: "COLORED")
        } catch (_: Exception) { HandVisualMode.COLORED }
        // Keep the manually selected lens (especially the marked ultra-wide) across launches.
        val cameraPrefs = getSharedPreferences("vrbox_camera_settings", MODE_PRIVATE)
        selectedCameraId = cameraPrefs.getString("selected_camera_id", null)
        selectedPhysicalCameraId = cameraPrefs.getString("selected_physical_camera_id", null)
        buildUi()
        if (hasPermissions()) startCamera() else permissionLauncher.launch(
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        )
    }

    private fun buildUi() {
        // The preview always occupies the complete screen. The menu is an overlay,
        // so hiding it never changes the preview's measured size or eye center.
        val root = FrameLayout(this).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundColor(0xFF080B12.toInt())
            clipChildren = false
        }

        val previewArea = FrameLayout(this).apply {
            background = rounded(0xFF000000.toInt(), 18)
            clipToOutline = true
        }
        stereoPreview = StereoPreviewView(this)
        previewArea.addView(stereoPreview, FrameLayout.LayoutParams(-1, -1))
        browserLayer = FrameLayout(this).apply {
            visibility = View.GONE
            isClickable = true
            clipChildren = false
        }
        browserStereoWindow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rounded(0xEE080B12.toInt(), 12)
            elevation = dp(8).toFloat()
        }
        repeat(2) { eye ->
            val eyeRoot = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(3), dp(3), dp(3), dp(3))
                background = rounded(0xEE080B12.toInt(), 10)
            }
            val toolbar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(3), dp(3), dp(3), dp(3))
                background = rounded(0xDD172235.toInt(), 8)
            }
            val addressView = TextView(this).apply {
                text = "https://www.google.com"
                hint = "Адрес / поиск"
                textSize = 10f
                setTextColor(0xFFFFFFFF.toInt())
                setPadding(dp(6), 0, dp(4), 0)
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                background = rounded(0x663B4D66, 6)
                setOnClickListener { browserKeyboards.forEach { it.visibility = View.VISIBLE } }
            }
            browserAddressViews.add(addressView)
            if (eye == 0) browserAddress = addressView
            toolbar.addView(addressView, LinearLayout.LayoutParams(0, dp(30), 1f))
            val go = Button(this).apply {
                text = "GO"; textSize = 9f
                setOnClickListener { loadBrowserAddress() }
            }
            styleButton(go, 0xFF245A85.toInt(), 0xFFFFFFFF.toInt(), 6)
            toolbar.addView(go, LinearLayout.LayoutParams(dp(38), dp(30)).apply { leftMargin = dp(2) })
            val close = Button(this).apply {
                text = "✕"; textSize = 12f
                setOnClickListener { toggleBrowser(false) }
            }
            styleButton(close, 0xFF71333D.toInt(), 0xFFFFFFFF.toInt(), 6)
            toolbar.addView(close, LinearLayout.LayoutParams(dp(30), dp(30)).apply { leftMargin = dp(2) })
            eyeRoot.addView(toolbar, LinearLayout.LayoutParams(-1, dp(34)))

            val page = WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                settings.domStorageEnabled = true
                settings.offscreenPreRaster = false
                settings.loadsImagesAutomatically = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        if (eye == 0) browserAddressViews.forEach { it.text = url }
                    }
                }
                webChromeClient = WebChromeClient()
                setBackgroundColor(0xFF101722.toInt())
            }
            browserPages.add(page)
            eyeRoot.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
            val keyboard = buildBrowserKeyboard()
            keyboard.visibility = View.GONE
            browserKeyboards.add(keyboard)
            eyeRoot.addView(keyboard, LinearLayout.LayoutParams(-1, dp(70)))
            browserStereoWindow.addView(eyeRoot, LinearLayout.LayoutParams(0, -1, 1f).apply {
                setMargins(dp(2), dp(2), dp(2), dp(2))
            })
        }
        browserLayer.addView(browserStereoWindow, FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * .84f).toInt(), (resources.displayMetrics.heightPixels * .92f).toInt(), Gravity.CENTER))
        previewArea.addView(browserLayer, FrameLayout.LayoutParams(-1, -1))
        handOverlay = HandTrackingOverlay(this).apply {
            isClickable = false
            visualMode = handVisualMode
        }
        previewArea.addView(handOverlay, FrameLayout.LayoutParams(-1, -1))
        noteOverlay = NoteOverlay(this).apply { isClickable = false }
        previewArea.addView(noteOverlay, FrameLayout.LayoutParams(-1, -1))
        spatialCubeOverlay = SpatialCubeOverlay(this).apply { isClickable = false }
        previewArea.addView(spatialCubeOverlay, FrameLayout.LayoutParams(-1, -1))
        handTrackingStatus = TextView(this).apply {
            text = "РУКА НЕ НАЙДЕНА"
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = rounded(0xCC7A2630.toInt(), 10)
            visibility = View.GONE
        }
        previewArea.addView(handTrackingStatus, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = dp(12); leftMargin = dp(12) })
        val indicatorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; isClickable = false }
        recordDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFF303B.toInt()) }
            visibility = View.GONE
        }
        indicatorRow.addView(recordDot, LinearLayout.LayoutParams(dp(11), dp(11)))
        previewArea.addView(indicatorRow, FrameLayout.LayoutParams(dp(34), dp(18), Gravity.TOP or Gravity.END).apply { topMargin = dp(14); rightMargin = dp(14) })
        stopButton = Button(this).apply {
            text = "■  СТОП"
            textSize = 14f
            setOnClickListener { stopRecording() }
        }
        styleButton(stopButton, 0xFF3A202A.toInt(), 0xFFFFAAB2.toInt(), 16)
        torchButton = Button(this).apply {
            text = "ФОНАРИК • ВЫКЛ"
            textSize = 14f
            setOnClickListener { toggleTorch() }
        }
        styleButton(torchButton, 0xFF35445B.toInt(), 0xFFEAF1FC.toInt(), 16)
        recordingMenu = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        recordingMenu.addView(stopButton, LinearLayout.LayoutParams(dp(132), dp(54)).apply { rightMargin = dp(6) })
        recordingMenu.addView(torchButton, LinearLayout.LayoutParams(dp(150), dp(54)))
        previewArea.addView(recordingMenu, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(18)
        })
        root.addView(previewArea, FrameLayout.LayoutParams(-1, -1))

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

        handTrackingButton = Button(this).apply {
            text = "✋  ПРОВЕРКА РУК"
            textSize = 11f
            setOnClickListener { toggleHandTracking() }
        }
        styleButton(handTrackingButton, 0xFF214A43.toInt(), 0xFFB8FFE6.toInt(), 12)
        controlsPanel.addView(handTrackingButton, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })

        trackerModeButton = Button(this).apply {
            textSize = 11f
            setOnClickListener { cycleTrackerDelegateMode() }
        }
        styleButton(trackerModeButton, 0xFF253B55.toInt(), 0xFFB8DCFF.toInt(), 12)
        controlsPanel.addView(trackerModeButton, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(5) })
        updateTrackerModeButton()

        handVisualButton = Button(this).apply {
            textSize = 10f
            setOnClickListener { cycleHandVisualMode() }
        }
        styleButton(handVisualButton, 0xFF34304F.toInt(), 0xFFE0D7FF.toInt(), 12)
        controlsPanel.addView(handVisualButton, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(5) })
        updateHandVisualModeButton()

        cameraButton = Button(this).apply {
            text = "↻  СМЕНИТЬ КАМЕРУ"
            textSize = 11f
            setOnClickListener { showCameraPicker() }
        }
        styleButton(cameraButton, 0xFF252F41.toInt(), 0xFFEAF1FC.toInt(), 12)
        controlsPanel.addView(cameraButton, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })

        // Rotation controls are overlaid on the live preview so they remain visible
        // without scrolling the side settings panel.
        rotationControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = rounded(0xDD111927.toInt(), 14)
        }
        cameraRotationButton = Button(this).apply {
            text = "КАМЕРА ↻ 0°"
            textSize = 11f
            setOnClickListener {
                cameraRotationAdjustmentDegrees = (cameraRotationAdjustmentDegrees + 90) % 360
                text = "КАМЕРА ↻ ${cameraRotationAdjustmentDegrees}°"
                stereoPreview.setRotationAdjustmentDegrees(cameraRotationAdjustmentDegrees)
            }
        }
        styleButton(cameraRotationButton, 0xFF35445B.toInt(), 0xFFEAF1FC.toInt(), 10)
        rotationControls.addView(cameraRotationButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(4) })

        trackerRotationButton = Button(this).apply {
            text = "ТРЕКЕР ↻ 0°"
            textSize = 11f
            setOnClickListener {
                trackerRotationAdjustmentDegrees = (trackerRotationAdjustmentDegrees + 90) % 360
                text = "ТРЕКЕР ↻ ${trackerRotationAdjustmentDegrees}°"
                handAnalyzer?.setRotationAdjustmentDegrees(trackerRotationAdjustmentDegrees)
            }
        }
        styleButton(trackerRotationButton, 0xFF214A43.toInt(), 0xFFB8FFE6.toInt(), 10)
        rotationControls.addView(trackerRotationButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { leftMargin = dp(4) })
        previewArea.addView(rotationControls, FrameLayout.LayoutParams(-1, dp(54), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(46)
            leftMargin = dp(10)
            rightMargin = dp(10)
        })

        zoomButton = Button(this).apply { text = "1.0x"; visibility = View.GONE }
        controlsPanel.addView(zoomButton, LinearLayout.LayoutParams(-1, dp(1)))
        val zoomCaption = TextView(this).apply {
            text = "ПРИБЛИЖЕНИЕ КАМЕРЫ • 1.0x"
            textSize = 10f
            setTextColor(0xFF9EB4D0.toInt())
            gravity = Gravity.CENTER
        }
        controlsPanel.addView(zoomCaption, LinearLayout.LayoutParams(-1, dp(24)))
        zoomSeekBar = SeekBar(this).apply {
            max = 100
            progress = 0
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val maxZoom = boundCamera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 4f
                    val ratio = 1f + (maxZoom - 1f) * progress / 100f
                    zoomCaption.text = "ПРИБЛИЖЕНИЕ КАМЕРЫ • " + "%.1fx".format(Locale.US, ratio)
                    if (fromUser) boundCamera?.cameraControl?.setZoomRatio(ratio)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        controlsPanel.addView(zoomSeekBar, LinearLayout.LayoutParams(-1, dp(38)))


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
            text = "⌕  ДИАГНОСТИКА КАМЕРЫ"
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            background = rounded(0xFF1769AA.toInt(), 10)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            isClickable = true
            isFocusable = true
        }
        status.setOnClickListener { showCameraDiagnostics() }
        controlsPanel.addView(status, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })

        recordButton = Button(this).apply {
            text = "●  ЗАПИСЬ"
            textSize = 13f
            setOnClickListener { beginCountdown() }
        }
        styleButton(recordButton, 0xFFE54858.toInt(), 0xFFFFFFFF.toInt(), 14)
        controlsPanel.addView(recordButton, LinearLayout.LayoutParams(-1, dp(52)))
        val hidePanelButton = Button(this).apply {
            text = "СВЕРНУТЬ ПАНЕЛЬ"
            textSize = 11f
            setOnClickListener { setMenuVisible(false) }
        }
        styleButton(hidePanelButton, 0xFF252F41.toInt(), 0xFFEAF1FC.toInt(), 12)
        controlsPanel.addView(hidePanelButton, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        // Keep the preview fixed; only the controls column scrolls on short screens.
        controlsScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setBackgroundColor(0x00000000)
            addView(controlsPanel, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        root.addView(controlsScroll, FrameLayout.LayoutParams(panelWidth, -1, Gravity.END))
        setContentView(root)
    }


    /** The rotation buttons belong to the settings menu and must never cover the live view alone. */
    private fun toggleTorch() {
        val enabled = !torchOn
        if (usingDirectCamera2) {
            val device = camera2PreviewDevice
            val session = camera2PreviewSession
            val request = directRequest
            if (device == null || session == null || request == null) return
            try {
                val manager = getSystemService(CAMERA_SERVICE) as CameraManager
                if (manager.getCameraCharacteristics(device.id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) != true) {
                    Toast.makeText(this, "У этой камеры нет фонарика", Toast.LENGTH_SHORT).show()
                    return
                }
                request.set(CaptureRequest.FLASH_MODE, if (enabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
                session.setRepeatingRequest(request.build(), null, Handler(Looper.getMainLooper()))
                updateTorchLabel(enabled)
            } catch (e: Exception) {
                Toast.makeText(this, "Фонарик недоступен", Toast.LENGTH_SHORT).show()
            }
        } else {
            val camera = boundCamera ?: return
            if (!camera.cameraInfo.hasFlashUnit()) {
                Toast.makeText(this, "У этой камеры нет фонарика", Toast.LENGTH_SHORT).show()
                return
            }
            val future = camera.cameraControl.enableTorch(enabled)
            future.addListener({
                try { future.get(); updateTorchLabel(enabled) }
                catch (_: Exception) { Toast.makeText(this, "Фонарик недоступен", Toast.LENGTH_SHORT).show() }
            }, ContextCompat.getMainExecutor(this))
        }
    }

    // Any detected hand can open the menu and operate it independently.
    // Hold one open palm briefly; use that same hand to point and pinch.
    private var palmContactCandidate = -1
    private var palmContactFrames = 0
    private var palmContactLatched = false
    private var palmPressedButton = -1

    private fun updatePalmMenuGesture(hands: List<TrackedHand>) {
        val valid = hands.filter {
            it.isFullyReliable && it.handednessScore >= .60f &&
                it.handedness == "LEFT" || it.isFullyReliable && it.handednessScore >= .60f && it.handedness == "RIGHT"
        }
        val leftHand = valid.firstOrNull { it.handedness == "LEFT" }
        val rightHand = valid.firstOrNull { it.handedness == "RIGHT" }
        val fists = valid.filter { it.gesture == "Closed_Fist" && it.gestureScore >= .60f }
        val now = android.os.SystemClock.elapsedRealtime()

        // Only a confidently tracked LEFT open palm can summon the palm-mounted menu.
        val leftOpen = leftHand?.let { hand ->
            hand.hasReliable(0, 5, 9, 13, 17, 8, 12, 16, 20) &&
                listOf(8 to 6, 12 to 10, 16 to 14, 20 to 18).count { (tip, pip) ->
                    hand.distance(tip, 0) > hand.distance(pip, 0) * 1.10f
                } >= 4
        } == true

        if (leftOpen) {
            palmReleaseStartedMs = 0L
            openPalmStableFrames++
            if (openPalmStableFrames >= 2 && !palmGestureLatched) {
                if (palmHoldStartedMs == 0L) palmHoldStartedMs = now
                if (now - palmHoldStartedMs >= 650L) {
                    handOverlay.menuVisible = true
                    palmGestureLatched = true
                    palmHoldStartedMs = 0L
                    openPalmStableFrames = 0
                }
            }
        } else {
            openPalmStableFrames = 0
            palmHoldStartedMs = 0L
            if (palmReleaseStartedMs == 0L) palmReleaseStartedMs = now
            if (now - palmReleaseStartedMs >= 350L) palmGestureLatched = false
        }

        // If the anchor palm disappears, hide the menu and cancel contact immediately.
        if (handOverlay.menuVisible) {
            if (leftHand == null || !leftHand.hasReliable(0, 5, 9, 17)) {
                handOverlay.menuVisible = false
                handOverlay.updatePalmMenu(null, -1)
                palmContactCandidate = -1
                palmContactFrames = 0
                palmContactLatched = false
                palmPressedButton = -1
                return
            }

            // Right index fingertip must enter a button region on the left-palm projection.
            // A stable two-frame contact is required; airborne pinch gestures are not used here.
            val candidate = if (rightHand != null && rightHand.hasReliable(5, 6, 7, 8)) {
                PalmMenuGeometry.buttonAt(leftHand, rightHand.landmarks[8])
            } else -1

            if (candidate < 0) {
                palmContactCandidate = -1
                palmContactFrames = 0
                palmContactLatched = false
                palmPressedButton = -1
            } else {
                if (candidate != palmContactCandidate) {
                    palmContactCandidate = candidate
                    palmContactFrames = 1
                    palmContactLatched = false
                } else {
                    palmContactFrames++
                }
                if (palmContactFrames >= 2 && !palmContactLatched) {
                    palmContactLatched = true
                    palmPressedButton = candidate
                    when (candidate) {
                        0 -> {
                            if (recordingActive) stopRecording()
                            handOverlay.menuVisible = false
                        }
                        1 -> toggleTorch()
                        2 -> { noteOverlay.visible = true; handOverlay.menuVisible = false }
                        3 -> { toggleBrowser(true); handOverlay.menuVisible = false }
                        4 -> { spatialCubeOverlay.visibleCube = !spatialCubeOverlay.visibleCube; handOverlay.menuVisible = false }
                        5 -> handOverlay.menuVisible = false
                    }
                }
            }
            if (handOverlay.menuVisible) {
                handOverlay.updatePalmMenu(leftHand, palmPressedButton)
                handOverlay.cursor = null
                handOverlay.pinching = false
            } else {
                handOverlay.updatePalmMenu(null, -1)
                palmContactCandidate = -1
                palmContactFrames = 0
                palmContactLatched = false
                palmPressedButton = -1
            }
            return
        } else {
            handOverlay.updatePalmMenu(null, -1)
        }

        fun pinchRatio(hand: TrackedHand): Float =
            hand.distance(4, 8) / hand.distance(0, 9).coerceAtLeast(.03f)

        // Browser remains one stereo window; scale transforms the whole panel without relaying out its pages.
        if (browserVisible) {
            if (fists.size >= 2) {
                browserTwoFistStableFrames++; browserFistStableFrames = 0; browserDragPoint = null
                if (browserTwoFistStableFrames >= 2) {
                    val p1 = handOverlay.toEyePoint(fists[0].landmarks[8]); val p2 = handOverlay.toEyePoint(fists[1].landmarks[8])
                    val dx = p2.first - p1.first; val dy = p2.second - p1.second
                    val dist = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(.04f)
                    val center = Pair((p1.first + p2.first) / 2f, (p1.second + p2.second) / 2f)
                    if (browserResizeStartDistance <= 0f) {
                        browserResizeStartDistance = dist; browserResizeStartScale = browserStereoWindow.scaleX
                        browserResizeStartCenter = center; browserDragStartTranslation = Pair(browserStereoWindow.translationX, browserStereoWindow.translationY)
                    } else {
                        val scale = (browserResizeStartScale * dist / browserResizeStartDistance).coerceIn(.42f, 1.65f)
                        browserStereoWindow.scaleX = scale; browserStereoWindow.scaleY = scale
                        val start = browserResizeStartCenter ?: center
                        browserStereoWindow.translationX = browserDragStartTranslation.first + (center.first - start.first) * browserLayer.width
                        browserStereoWindow.translationY = browserDragStartTranslation.second + (center.second - start.second) * browserLayer.height
                    }
                }
                handOverlay.cursor = handOverlay.toEyePoint(fists[0].landmarks[8]); handOverlay.pinching = false
                browserPinchLatched = false; browserPinchStableFrames = 0; return
            } else { browserTwoFistStableFrames = 0; browserResizeStartDistance = 0f; browserResizeStartCenter = null }
            if (fists.size == 1) {
                browserFistStableFrames++
                if (browserFistStableFrames >= 2) {
                    val point = handOverlay.toEyePoint(fists[0].landmarks[8]); val old = browserDragPoint
                    if (old != null) {
                        browserStereoWindow.translationX += (point.first - old.first) * browserLayer.width
                        browserStereoWindow.translationY += (point.second - old.second) * browserLayer.height
                    }
                    browserDragPoint = point
                }
                handOverlay.cursor = handOverlay.toEyePoint(fists[0].landmarks[8]); handOverlay.pinching = false
                browserPinchLatched = false; browserPinchStableFrames = 0; return
            } else { browserFistStableFrames = 0; browserDragPoint = null }
            val pinching = valid.firstOrNull { pinchRatio(it) < .22f }
            if (pinching == null) { browserPinchLatched = false; browserPinchStableFrames = 0 }
            else {
                browserPinchStableFrames++
                if (browserPinchStableFrames >= 3 && !browserPinchLatched) {
                    browserPinchLatched = true
                    val point = handOverlay.toEyePoint(pinching.landmarks[8])
                    val scale = browserStereoWindow.scaleX.coerceAtLeast(.01f)
                    val originX = browserStereoWindow.left + browserStereoWindow.translationX + browserStereoWindow.pivotX * (1f - browserStereoWindow.scaleX)
                    val originY = browserStereoWindow.top + browserStereoWindow.translationY + browserStereoWindow.pivotY * (1f - browserStereoWindow.scaleY)
                    val localX = (point.first * browserLayer.width - originX) / scale
                    val localY = (point.second * browserLayer.height - originY) / browserStereoWindow.scaleY.coerceAtLeast(.01f)
                    val half = browserStereoWindow.width / 2f
                    if (localX in 0f..browserStereoWindow.width.toFloat() && localY in 0f..browserStereoWindow.height.toFloat()) {
                        val t = android.os.SystemClock.uptimeMillis()
                        if (localY <= dp(40) || localY >= browserStereoWindow.height - dp(76)) {
                            val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, localX, localY, 0)
                            val up = MotionEvent.obtain(t, t + 70, MotionEvent.ACTION_UP, localX, localY, 0)
                            browserStereoWindow.dispatchTouchEvent(down); browserStereoWindow.dispatchTouchEvent(up); down.recycle(); up.recycle()
                        } else {
                            val eyeX = (localX % half).coerceIn(0f, half)
                            val yInPage = (localY - dp(40)).coerceAtLeast(0f)
                            browserPages.forEach { page ->
                                val px = (eyeX / half * page.width).coerceIn(1f, (page.width - 1).coerceAtLeast(1).toFloat())
                                val py = (yInPage / (browserStereoWindow.height - dp(110)).coerceAtLeast(1) * page.height).coerceIn(1f, (page.height - 1).coerceAtLeast(1).toFloat())
                                val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, px, py, 0)
                                val up = MotionEvent.obtain(t, t + 70, MotionEvent.ACTION_UP, px, py, 0)
                                page.dispatchTouchEvent(down); page.dispatchTouchEvent(up); down.recycle(); up.recycle()
                            }
                        }
                    }
                }
            }
            handOverlay.cursor = pinching?.let { handOverlay.toEyePoint(it.landmarks[8]) }; handOverlay.pinching = pinching != null
            return
        }
        browserPinchLatched = false; browserDragPoint = null; browserPinchStableFrames = 0; browserFistStableFrames = 0; browserTwoFistStableFrames = 0

        // First spatial object: move with one classified fist; scale/rotate with two.
        if (spatialCubeOverlay.visibleCube && fists.size >= 2) {
            val p1 = handOverlay.toEyePoint(fists[0].landmarks[8]); val p2 = handOverlay.toEyePoint(fists[1].landmarks[8])
            val dx = p2.first - p1.first; val dy = p2.second - p1.second
            val dist = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(.04f)
            val center = Pair((p1.first + p2.first) / 2f, (p1.second + p2.second) / 2f)
            val angle = kotlin.math.atan2(dy, dx)
            if (cubeResizeStartDistance <= 0f) { cubeResizeStartDistance = dist; cubeResizeStartScale = spatialCubeOverlay.cubeScale; cubeResizeStartCenter = center; cubeResizeStartAngle = angle }
            else {
                spatialCubeOverlay.cubeScale = (cubeResizeStartScale * dist / cubeResizeStartDistance).coerceIn(.45f, 2.2f)
                val start = cubeResizeStartCenter ?: center
                spatialCubeOverlay.centerXNorm = (spatialCubeOverlay.centerXNorm + center.first - start.first).coerceIn(.08f, .92f)
                spatialCubeOverlay.centerYNorm = (spatialCubeOverlay.centerYNorm + center.second - start.second).coerceIn(.12f, .88f)
                spatialCubeOverlay.angle = angle - cubeResizeStartAngle
            }
            cubeDragPoint = null; handOverlay.cursor = center; handOverlay.pinching = false; return
        } else { cubeResizeStartDistance = 0f; cubeResizeStartCenter = null }
        if (spatialCubeOverlay.visibleCube && fists.size == 1) {
            val point = handOverlay.toEyePoint(fists[0].landmarks[8]); val old = cubeDragPoint
            if (old != null) { spatialCubeOverlay.centerXNorm = (spatialCubeOverlay.centerXNorm + point.first - old.first).coerceIn(.08f, .92f); spatialCubeOverlay.centerYNorm = (spatialCubeOverlay.centerYNorm + point.second - old.second).coerceIn(.12f, .88f) }
            cubeDragPoint = point; handOverlay.cursor = point; handOverlay.pinching = false; return
        } else cubeDragPoint = null

        handOverlay.cursor = null
        handOverlay.pinching = false
    }

    private fun buildBrowserKeyboard(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(1), dp(2), dp(1))
            background = rounded(0xEE1A2638.toInt(), 7)
        }
        val rows = if (browserKeyboardRussian) listOf(
            listOf("1","2","3","4","5","6","7","8","9","0"),
            listOf("Й","Ц","У","К","Е","Н","Г","Ш","Щ","З","Х"),
            listOf("Ф","Ы","В","А","П","Р","О","Л","Д","Ж","Э"),
            listOf("Я","Ч","С","М","И","Т","Ь","Б","Ю","⌫"),
            listOf("EN","ПРОБЕЛ",".","ГОТОВО")
        ) else listOf(
            listOf("1","2","3","4","5","6","7","8","9","0"),
            listOf("Q","W","E","R","T","Y","U","I","O","P"),
            listOf("A","S","D","F","G","H","J","K","L"),
            listOf("Z","X","C","V","B","N","M","⌫"),
            listOf("РУС","ПРОБЕЛ",".","ГОТОВО")
        )
        rows.forEach { keys ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            keys.forEach { key ->
                val button = Button(this).apply {
                    text = key; textSize = if (key.length > 3) 7f else 9f; isAllCaps = false
                    setPadding(0, 0, 0, 0)
                    setOnClickListener {
                        when (key) {
                            "⌫" -> {
                                val current = browserAddress.text.toString()
                                browserAddressViews.forEach { it.text = current.dropLast(1) }
                            }
                            "ПРОБЕЛ" -> insertBrowserText(" ")
                            "ГОТОВО" -> { browserKeyboards.forEach { it.visibility = View.GONE }; loadBrowserAddress() }
                            "EN" -> { browserKeyboardRussian = false; rebuildBrowserKeyboard() }
                            "РУС" -> { browserKeyboardRussian = true; rebuildBrowserKeyboard() }
                            else -> insertBrowserText(key)
                        }
                    }
                }
                styleButton(button, 0xFF34465E.toInt(), 0xFFF0F5FF.toInt(), 4)
                row.addView(button, LinearLayout.LayoutParams(0, dp(12), 1f).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) })
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, dp(13)))
        }
        return panel
    }

    private fun insertBrowserText(value: String) {
        val next = browserAddress.text.toString() + value
        browserAddressViews.forEach { it.text = next }
    }

    private fun rebuildBrowserKeyboard() {
        for (i in browserKeyboards.indices.reversed()) {
            val old = browserKeyboards[i]
            val parent = old.parent as? android.view.ViewGroup ?: continue
            val index = parent.indexOfChild(old)
            parent.removeView(old)
            val fresh = buildBrowserKeyboard()
            browserKeyboards[i] = fresh
            parent.addView(fresh, index, LinearLayout.LayoutParams(-1, dp(70)))
            fresh.visibility = View.VISIBLE
        }
    }

    private fun loadBrowserAddress() {
        var address = browserAddress.text.toString().trim()
        if (address.isBlank()) return
        if (!address.contains("://")) {
            address = if (address.contains(".") && !address.contains(" ")) "https://" + address
                else "https://www.google.com/search?q=" + android.net.Uri.encode(address)
        }
        browserAddressViews.forEach { it.text = address }
        browserPages.forEach { it.loadUrl(address) }
        browserKeyboards.forEach { it.visibility = View.GONE }
    }

    private fun toggleBrowser(show: Boolean) {
        if (browserVisible == show) return
        browserVisible = show
        browserLayer.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            browserStereoWindow.scaleX = 1f
            browserStereoWindow.scaleY = 1f
            browserStereoWindow.translationX = 0f
            browserStereoWindow.translationY = 0f
            browserPages.forEach { it.onResume() }
            noteOverlay.visible = false
            handOverlay.menuVisible = false
            browserKeyboards.forEach { it.visibility = View.GONE }
            if (browserPages.all { it.url == null }) {
                browserAddressViews.forEach { it.text = "https://www.google.com" }
                browserPages.forEach { it.loadUrl("https://www.google.com") }
            }
        } else {
            browserPinchLatched = false
            browserDragPoint = null
            browserResizeStartDistance = 0f
            browserKeyboards.forEach { it.visibility = View.GONE }
            browserPages.forEach { it.onPause() }
        }
    }

    private fun updateTorchLabel(enabled: Boolean) {
        torchOn = enabled
        handOverlay.torchEnabled = enabled
        torchButton.text = if (enabled) "ФОНАРИК • ВКЛ" else "ФОНАРИК • ВЫКЛ"
    }

    private fun setMenuVisible(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        controlsScroll.visibility = visibility
        rotationControls.visibility = visibility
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
                val chosenId = selectedCameraId
                val markedUltraWide = isMarkedUltraWideCamera(chosenId, selectedPhysicalCameraId)
                stereoPreview.setSourceRotationOffsetDegrees(if (markedUltraWide) 180 else 0)
                val availableIds = provider.availableCameraInfos.mapNotNull {
                    try { Camera2CameraInfo.from(it).cameraId } catch (_: Exception) { null }
                }.toSet()
                if (chosenId != null && chosenId !in availableIds) {
                    startDirectCamera2Preview(chosenId)
                    return@addListener
                }
                usingDirectCamera2 = false
                val selector = if (chosenId != null) {
                    CameraSelector.Builder().addCameraFilter { infos ->
                        infos.filter { info ->
                            try { Camera2CameraInfo.from(info).cameraId == chosenId }
                            catch (_: Exception) { false }
                        }
                    }.build()
                } else if (frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                activeWideTarget = null
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(qualities[qualityIndex]))
                    .build()

                val previewBuilder = Preview.Builder()
                    .setResolutionSelector(
                        androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                            .setAspectRatioStrategy(
                                androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                            )
                            .build()
                    )
                val videoBuilder = VideoCapture.Builder(recorder)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && selectedPhysicalCameraId != null) {
                    Camera2Interop.Extender(previewBuilder).setPhysicalCameraId(selectedPhysicalCameraId!!)
                    Camera2Interop.Extender(videoBuilder).setPhysicalCameraId(selectedPhysicalCameraId!!)
                }
                val capture = videoBuilder.build()
                // One CameraX preview feed is drawn by OpenGL for both VR eyes.
                val single = previewBuilder.build().also {
                    it.setSurfaceProvider(stereoPreview.surfaceProvider)
                }
                val analysisBuilder = ImageAnalysis.Builder()
                    .setTargetResolution(Size(640, 360))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                // Keep hand analysis on the same physical lens as the preview/video.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && selectedPhysicalCameraId != null) {
                    Camera2Interop.Extender(analysisBuilder).setPhysicalCameraId(selectedPhysicalCameraId!!)
                }
                val analysis = analysisBuilder.build()
                handAnalysis?.clearAnalyzer()
                handAnalyzer?.close()
                handAnalysis = analysis
                if (handTrackingEnabled) attachHandAnalyzer(analysis)
                boundCamera = provider.bindToLifecycle(this, selector, single, capture, analysis)
                videoCapture = capture
                syncZoomSlider()
                if (wideMode && !frontCamera) {
                    val zoomState = boundCamera?.cameraInfo?.zoomState?.value
                    if (zoomState != null && zoomState.minZoomRatio <= 0.6f) {
                        boundCamera?.cameraControl?.setZoomRatio(0.6f)
                        zoomButton.text = "0.6x"
                        status.text = "УЛЬТРАШИРИК • 0.6x"
                    } else {
                        wideMode = false
                        zoomButton.text = "1.0x"
                        status.text = "0.6x не доступен через CameraX (min ${zoomState?.minZoomRatio ?: "?"}x)"
                        Toast.makeText(this, "Телефон не передал объектив 0.6x приложению. Открой диагностику камер и пришли скрин.", Toast.LENGTH_LONG).show()
                    }
                } else {
                    boundCamera?.cameraControl?.setZoomRatio(1.0f)
                    zoomButton.text = "1.0x"
                    status.text = "VR СТЕРЕО ГОТОВО • ${qualityNames[qualityIndex]}"
                }
            } catch (e: Exception) {
                status.text = "Ошибка камеры: ${e.localizedMessage ?: "неизвестно"}"
            }
        }, ContextCompat.getMainExecutor(this))
    }





    private fun updateHandVisualModeButton() {
        if (!::handVisualButton.isInitialized) return
        handVisualButton.text = when (handVisualMode) {
            HandVisualMode.COLORED -> "РУКИ • ЦВЕТНАЯ 2.5D"
            HandVisualMode.SKELETON -> "РУКИ • ТОЧКИ + ЛИНИИ"
            HandVisualMode.HIDDEN -> "РУКИ • СКРЫТЫ"
        }
    }

    private fun cycleHandVisualMode() {
        handVisualMode = when (handVisualMode) {
            HandVisualMode.COLORED -> HandVisualMode.SKELETON
            HandVisualMode.SKELETON -> HandVisualMode.HIDDEN
            HandVisualMode.HIDDEN -> HandVisualMode.COLORED
        }
        getSharedPreferences("vrbox_settings", MODE_PRIVATE).edit()
            .putString("hand_visual_mode", handVisualMode.name).apply()
        if (::handOverlay.isInitialized) handOverlay.visualMode = handVisualMode
        updateHandVisualModeButton()
    }

    private fun updateTrackerModeButton() {
        if (!::trackerModeButton.isInitialized) return
        val label = when (trackerDelegateMode) {
            TrackerDelegateMode.AUTO -> "ТРЕКЕР • АВТО"
            TrackerDelegateMode.GPU -> "ТРЕКЕР • GPU"
            TrackerDelegateMode.CPU -> "ТРЕКЕР • CPU"
        }
        trackerModeButton.text = "$label  ↻"
    }

    private fun cycleTrackerDelegateMode() {
        trackerDelegateMode = when (trackerDelegateMode) {
            TrackerDelegateMode.AUTO -> TrackerDelegateMode.GPU
            TrackerDelegateMode.GPU -> TrackerDelegateMode.CPU
            TrackerDelegateMode.CPU -> TrackerDelegateMode.AUTO
        }
        getSharedPreferences("vrbox_settings", MODE_PRIVATE).edit()
            .putString("tracker_delegate", trackerDelegateMode.name).apply()
        updateTrackerModeButton()
        if (handTrackingEnabled) {
            if (usingDirectCamera2) {
                camera2HandReader?.setOnImageAvailableListener(null, null)
                try { camera2HandReader?.close() } catch (_: Exception) {}
                camera2HandReader = null
                attachCamera2HandAnalyzer(camera2PreviewDevice ?: return, selectedCameraId ?: return)
            } else {
                handAnalysis?.let { attachHandAnalyzer(it) }
            }
        }
        val modeName = when (trackerDelegateMode) {
            TrackerDelegateMode.AUTO -> "АВТО (GPU с переходом на CPU)"
            TrackerDelegateMode.GPU -> "GPU"
            TrackerDelegateMode.CPU -> "CPU"
        }
        Toast.makeText(this, "Режим трекера: $modeName", Toast.LENGTH_SHORT).show()
    }

    private fun toggleHandTracking() {
        handTrackingEnabled = !handTrackingEnabled
        if (handTrackingEnabled) {
            if (usingDirectCamera2) {
                val device = camera2PreviewDevice
                val id = selectedCameraId
                if (device == null || id == null) {
                    handTrackingEnabled = false
                    Toast.makeText(this, "Camera2 ещё запускается", Toast.LENGTH_SHORT).show()
                    return
                }
                attachCamera2HandAnalyzer(device, id)
            } else {
                val analysis = handAnalysis
                if (analysis == null) {
                    handTrackingEnabled = false
                    Toast.makeText(this, "Поток анализа камеры ещё не готов", Toast.LENGTH_SHORT).show()
                    return
                }
                attachHandAnalyzer(analysis)
            }
            handTrackingButton.text = "✕  ВЫКЛЮЧИТЬ ПРОВЕРКУ"
            handTrackingStatus.visibility = View.VISIBLE
            handTrackingStatus.text = "ИЩУ РУКУ…"
            handTrackingStatus.background = rounded(0xCC8A641D.toInt(), 10)
            status.text = "ПРОВЕРКА РУК ВКЛЮЧЕНА • CAMERA2"
        } else {
            handAnalysis?.clearAnalyzer()
            handAnalyzer?.close()
            handAnalyzer = null
            camera2HandReader?.setOnImageAvailableListener(null, null)
            try { camera2HandReader?.close() } catch (_: Exception) {}
            camera2HandReader = null
            handOverlay.updateHands(emptyList())
            handOverlay.menuVisible = false
            handOverlay.updatePalmMenu(null, -1)
            noteOverlay.updateHands(emptyList())
            handTrackingStatus.visibility = View.GONE
            handTrackingButton.text = "✋  ПРОВЕРКА РУК"
            if (usingDirectCamera2 && camera2PreviewDevice != null && camera2PreviewSurface != null) {
                configureCamera2PreviewSession(camera2PreviewDevice!!, camera2PreviewSurface!!, selectedCameraId ?: "camera")
            }
            status.text = "ПРОВЕРКА РУК ВЫКЛЮЧЕНА"
        }
    }

    private fun attachHandAnalyzer(analysis: ImageAnalysis) {
        try {
            handAnalyzer?.close()
            val analyzer = HandLandmarkAnalyzer(
                this,
                onHands = { hands ->
                    runOnUiThread {
                        if (!handTrackingEnabled) return@runOnUiThread
                        handOverlay.updateHands(hands)
                        noteOverlay.updateHands(hands)
                        updatePalmMenuGesture(hands)
                        val count = hands.size
                        if (count != lastHandStatusCount) {
                            lastHandStatusCount = count
                            handTrackingStatus.text = if (count > 0) "РУКА ОБНАРУЖЕНА • $count" else "РУКА НЕ НАЙДЕНА"
                            handTrackingStatus.background = if (count > 0) handFoundBackground else handMissingBackground
                        }
                    }
                },
                onError = { message ->
                    runOnUiThread {
                        if (handTrackingEnabled) {
                            handTrackingStatus.text = "ОШИБКА: ${message.take(48)}"
                            lastHandStatusCount = -1
                            handTrackingStatus.background = handMissingBackground
                        }
                    }
                },
                delegateMode = trackerDelegateMode
            )
            handAnalyzer = analyzer
            val lensOffset = if (isMarkedUltraWideCamera(selectedCameraId, selectedPhysicalCameraId)) 180 else 0
            analyzer.setRotationAdjustmentDegrees((trackerRotationAdjustmentDegrees + lensOffset) % 360)
            analysis.setAnalyzer(handExecutor, analyzer)
        } catch (e: Exception) {
            handTrackingEnabled = false
            handTrackingButton.text = "✋  ПРОВЕРКА РУК"
            handTrackingStatus.text = "ОШИБКА ЗАПУСКА МОДЕЛИ"
            status.text = "Ошибка распознавания: ${e.localizedMessage ?: "неизвестно"}"
        }
    }

    private fun syncZoomSlider() {
        val state = boundCamera?.cameraInfo?.zoomState?.value ?: return
        val ratio = state.zoomRatio.coerceIn(1f, state.maxZoomRatio)
        if (::zoomSeekBar.isInitialized) {
            zoomSeekBar.progress = if (state.maxZoomRatio <= 1f) 0 else
                (((ratio - 1f) / (state.maxZoomRatio - 1f)) * 100f).toInt().coerceIn(0, 100)
        }
    }

    private fun toggleWideMode() { showCameraPicker() }

    private fun closeDirectCamera2Preview() {
        val wasDirect = usingDirectCamera2
        try { camera2HandReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { camera2HandReader?.close() } catch (_: Exception) {}
        camera2HandReader = null
        try { camera2PreviewSession?.close() } catch (_: Exception) {}
        try { camera2PreviewDevice?.close() } catch (_: Exception) {}
        camera2PreviewSession = null
        directRequest = null
        camera2PreviewDevice = null
        camera2PreviewSurface = null
        usingDirectCamera2 = false
        if (wasDirect && ::stereoPreview.isInitialized) stereoPreview.releaseCamera2Surface()
    }

    private fun startDirectCamera2Preview(id: String) {
        closeDirectCamera2Preview()
        cameraProvider?.unbindAll()
        boundCamera = null
        videoCapture = null
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        val lensOffset = if (isMarkedUltraWideCamera(id, null)) 180 else 0
        stereoPreview.setSourceRotationOffsetDegrees(lensOffset)
        status.text = "ЗАПУСК СКРЫТОЙ КАМЕРЫ $id…"
        try {
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    camera2PreviewDevice = device
                    try {
                        camera2SensorOrientation = manager.getCameraCharacteristics(id)
                            .get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
                    } catch (_: Exception) { camera2SensorOrientation = 0 }
                    usingDirectCamera2 = true
                    val displayRotation = if (id == "0") 180 else 90
                    stereoPreview.camera2Surface(displayRotation - 90) { surface ->
                        if (camera2PreviewDevice !== device) return@camera2Surface
                        camera2PreviewSurface = surface
                        configureCamera2PreviewSession(device, surface, id)
                    }
                }
                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    if (camera2PreviewDevice === device) closeDirectCamera2Preview()
                    status.text = "Камера $id отключена"
                }
                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    if (camera2PreviewDevice === device) closeDirectCamera2Preview()
                    status.text = "Ошибка Camera2 ID $id: $error"
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            status.text = "Не удалось открыть ID $id: ${e.localizedMessage}"
        }
    }

    private fun attachCamera2HandAnalyzer(device: CameraDevice, id: String) {
        try {
            handAnalyzer?.close()
            val analyzer = HandLandmarkAnalyzer(
                this,
                onHands = { hands ->
                    runOnUiThread {
                        if (!handTrackingEnabled) return@runOnUiThread
                        handOverlay.updateHands(hands)
                        noteOverlay.updateHands(hands)
                        updatePalmMenuGesture(hands)
                        val count = hands.size
                        if (count != lastHandStatusCount) {
                            lastHandStatusCount = count
                            handTrackingStatus.text = if (count > 0) "РУКА ОБНАРУЖЕНА • $count" else "РУКА НЕ НАЙДЕНА"
                            handTrackingStatus.background = if (count > 0) handFoundBackground else handMissingBackground
                        }
                    }
                },
                onError = { message ->
                    runOnUiThread {
                        if (handTrackingEnabled) {
                            handTrackingStatus.text = "ОШИБКА: ${message.take(48)}"
                            lastHandStatusCount = -1
                            handTrackingStatus.background = handMissingBackground
                        }
                    }
                },
                delegateMode = trackerDelegateMode
            )
            handAnalyzer = analyzer
            analyzer.setRotationAdjustmentDegrees(trackerRotationAdjustmentDegrees)
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            val map = manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: throw IllegalStateException("Camera2 не сообщила форматы кадров")
            val sizes = map.getOutputSizes(ImageFormat.YUV_420_888)
                ?: throw IllegalStateException("Широкая камера не отдаёт YUV-кадры")
            // Prefer a 16:9 analysis frame so normalized landmarks map onto the preview letterbox.
            val size = sizes.minByOrNull {
                kotlin.math.abs(it.width.toFloat() / it.height.toFloat() - (16f / 9f)) * 1000f +
                    kotlin.math.abs(it.width - 640) + kotlin.math.abs(it.height - 360)
            }
                ?: throw IllegalStateException("Нет подходящего размера кадра")
            val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3)
            camera2HandReader = reader
            val baseRotation = if (id == "0") 180 else 90
            val lensOffset = if (isMarkedUltraWideCamera(id, null)) 180 else 0
            val analysisRotation = (baseRotation + lensOffset) % 360
            reader.setOnImageAvailableListener({ source ->
                val frame = try { source.acquireLatestImage() } catch (_: Exception) { null }
                if (frame != null) {
                    val current = handAnalyzer
                    if (handTrackingEnabled && current === analyzer) {
                        // Match the exact transform used by the preview shader.
                        current.analyzeCamera2(frame, analysisRotation)
                    } else {
                        frame.close()
                    }
                }
            }, camera2AnalysisHandler)
            val previewSurface = camera2PreviewSurface
                ?: throw IllegalStateException("Поверхность предпросмотра ещё не готова")
            try { camera2PreviewSession?.close() } catch (_: Exception) {}
            configureCamera2PreviewSession(device, previewSurface, id)
            status.text = "ТРЕКЕР ПОДКЛЮЧЁН К CAMERA2 • $id"
        } catch (e: Exception) {
            handAnalyzer?.close()
            handAnalyzer = null
            camera2HandReader?.close()
            camera2HandReader = null
            handTrackingEnabled = false
            handTrackingButton.text = "✋  ПРОВЕРКА РУК"
            handTrackingStatus.visibility = View.GONE
            status.text = "Camera2-трекер: ${e.localizedMessage ?: "ошибка"}"
            Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
        }
    }

    private fun configureCamera2PreviewSession(device: CameraDevice, surface: android.view.Surface, id: String) {
        try {
            val outputs = mutableListOf(surface)
            camera2HandReader?.surface?.let { outputs.add(it) }
            device.createCaptureSession(outputs, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (camera2PreviewDevice !== device) { session.close(); return }
                    camera2PreviewSession = session
                    try {
                        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(surface)
                            camera2HandReader?.surface?.let { addTarget(it) }
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                            set(CaptureRequest.FLASH_MODE, if (torchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
                        }.also { directRequest = it }.build()
                        session.setRepeatingRequest(request, null, Handler(Looper.getMainLooper()))
                        status.text = "КАМЕРА $id • ШИРИК PREVIEW ГОТОВ • МОЖНО ЗАПИСЫВАТЬ"
                        recordButton.isEnabled = true
                    } catch (e: Exception) {
                        status.text = "Ошибка потока ID $id: ${e.localizedMessage}"
                    }
                }
                override fun onConfigureFailed(session: CameraCaptureSession) {
                    status.text = "Прошивка отклонила preview ID $id"
                    session.close()
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            status.text = "Ошибка запуска ID $id: ${e.localizedMessage}"
        }
    }

    @Suppress("DEPRECATION")
    private fun createMediaRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()

    private fun startCamera2Recording() {
        val device = camera2PreviewDevice
        val previewSurface = camera2PreviewSurface
        if (device == null || previewSurface == null || camera2RecordingActive) {
            status.text = "Ширик ещё запускается — подожди пару секунд"
            recordButton.isEnabled = true
            return
        }
        val fileName = "VRBox_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"
        var recorder: MediaRecorder? = null
        try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/VRBoxCamera")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Не удалось создать файл видео")
            camera2OutputUri = uri
            val descriptor = contentResolver.openFileDescriptor(uri, "w")
                ?: throw IllegalStateException("Не удалось открыть файл видео")
            camera2OutputDescriptor = descriptor

            val audioAllowed = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            recorder = createMediaRecorder()
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            if (audioAllowed) recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setOutputFile(descriptor.fileDescriptor)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (audioAllowed) recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setVideoSize(1280, 720)
            recorder.setVideoFrameRate(30)
            recorder.setVideoEncodingBitRate(5_000_000)
            recorder.setOrientationHint(0)
            recorder.prepare()
            camera2MediaRecorder = recorder

            val recordSurface = recorder.surface
            val recordOutputs = mutableListOf(previewSurface, recordSurface)
            camera2HandReader?.surface?.let { recordOutputs.add(it) }
            device.createCaptureSession(recordOutputs, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (camera2PreviewDevice !== device) { session.close(); return }
                    camera2PreviewSession = session
                    try {
                        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                            addTarget(previewSurface)
                            addTarget(recordSurface)
                            camera2HandReader?.surface?.let { addTarget(it) }
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                            set(CaptureRequest.FLASH_MODE, if (torchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
                        }.also { directRequest = it }.build()
                        session.setRepeatingRequest(request, null, Handler(Looper.getMainLooper()))
                        recorder.start()
                        camera2RecordingActive = true
                        recordingActive = true
                        recordDot.visibility = View.VISIBLE
                        setMenuVisible(false)
                        handOverlay.menuVisible = false
                        recordButton.isEnabled = true
                        recordButton.text = "● ИДЁТ ЗАПИСЬ"
                        status.text = "ЗАПИСЬ ШИРИКА • ДВОЙНОЕ КАСАНИЕ — ПОКАЗАТЬ СТОП"
                    } catch (e: Exception) {
                        status.text = "Не удалось начать запись ширика: ${e.localizedMessage}"
                        cleanupCamera2Recorder(false)
                        configureCamera2PreviewSession(device, previewSurface, selectedCameraId ?: "2")
                        recordButton.isEnabled = true
                    }
                }
                override fun onConfigureFailed(session: CameraCaptureSession) {
                    session.close()
                    status.text = "Прошивка не разрешила запись с этого объектива"
                    cleanupCamera2Recorder(false)
                    configureCamera2PreviewSession(device, previewSurface, selectedCameraId ?: "2")
                    recordButton.isEnabled = true
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            status.text = "Ошибка подготовки записи: ${e.localizedMessage}"
            cleanupCamera2Recorder(false)
            recordButton.isEnabled = true
        }
    }

    private fun cleanupCamera2Recorder(save: Boolean) {
        try { camera2MediaRecorder?.reset() } catch (_: Exception) {}
        try { camera2MediaRecorder?.release() } catch (_: Exception) {}
        camera2MediaRecorder = null
        try { camera2OutputDescriptor?.close() } catch (_: Exception) {}
        camera2OutputDescriptor = null
        val uri = camera2OutputUri
        camera2OutputUri = null
        if (uri != null) {
            if (save) {
                val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                try { contentResolver.update(uri, values, null, null) } catch (_: Exception) {}
            } else {
                try { contentResolver.delete(uri, null, null) } catch (_: Exception) {}
            }
        }
        camera2RecordingActive = false
        recordingActive = false
        if (::recordDot.isInitialized) recordDot.visibility = View.GONE
        handOverlay.menuVisible = false
        setMenuVisible(true)
        recordButton.isEnabled = true
        recordButton.text = "●  НАЧАТЬ ЗАПИСЬ"
    }

    private fun stopCamera2Recording() {
        val recorder = camera2MediaRecorder
        var saved = false
        try {
            recorder?.stop()
            saved = true
        } catch (e: Exception) {
            status.text = "Видео слишком короткое или не удалось завершить файл"
        }
        val device = camera2PreviewDevice
        val surface = camera2PreviewSurface
        try { camera2PreviewSession?.close() } catch (_: Exception) {}
        camera2PreviewSession = null
        cleanupCamera2Recorder(saved)
        if (device != null && surface != null) configureCamera2PreviewSession(device, surface, selectedCameraId ?: "2")
        if (saved) {
            status.text = "Ширик сохранён в Movies/VRBoxCamera"
            Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
        }
    }

    private data class CameraOption(
        val logicalId: String,
        val physicalId: String?,
        val label: String
    )

    private fun showCameraPicker() {
        val provider = cameraProvider ?: return
        try {
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            val options = mutableListOf<CameraOption>()
            val availableLogicalIds = provider.availableCameraInfos.mapNotNull {
                try { Camera2CameraInfo.from(it).cameraId } catch (_: Exception) { null }
            }.toSet()

            for (id in manager.cameraIdList) {
                val c = manager.getCameraCharacteristics(id)
                if (id !in availableLogicalIds) continue
                val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "Задняя"
                    CameraCharacteristics.LENS_FACING_FRONT -> "Передняя"
                    else -> "Другая"
                }
                val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    ?.joinToString { "%.2f мм".format(Locale.US, it) } ?: "фокус неизвестен"
                options += CameraOption(id, null, "$facing • камера $id • $focal")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    for (pid in c.physicalCameraIds) {
                        val pc = manager.getCameraCharacteristics(pid)
                        val pf = pc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                            ?.joinToString { "%.2f мм".format(Locale.US, it) } ?: "фокус неизвестен"
                        options += CameraOption(id, pid, "↳ Физический объектив $pid • $pf")
                    }
                }
            }

            // Add Xiaomi/vendor camera IDs that are queryable but omitted from cameraIdList.
            val listedIds = manager.cameraIdList.toSet()
            val hidden = mutableListOf<String>()
            for (n in 0..31) {
                val id = n.toString()
                if (id in listedIds) continue
                try {
                    manager.getCameraCharacteristics(id)
                    hidden += id
                } catch (_: Exception) {}
            }
            discoveredHiddenCameraIds = hidden
            for (id in hidden) {
                try {
                    val c = manager.getCameraCharacteristics(id)
                    val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        ?.joinToString { "%.2f мм".format(Locale.US, it) } ?: "фокус неизвестен"
                    val focalValue = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: 99f
                    val hint = when {
                        focalValue < 1.8f -> " • КАНДИДАТ: УЛЬТРАШИРИК"
                        focalValue < 3.8f -> " • широкий/доп. объектив — сравни угол"
                        else -> " • вероятно основная камера"
                    }
                    options += CameraOption(id, null, "Camera2 ID $id • $focal$hint")
                } catch (_: Exception) {}
            }

            val labels = listOf("Авто • основная задняя камера") + options.map { it.label }
            val selectedIndex = options.indexOfFirst {
                it.logicalId == selectedCameraId && it.physicalId == selectedPhysicalCameraId
            }.let { if (it >= 0) it + 1 else 0 }

            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Доступные камеры и объективы")
                .setSingleChoiceItems(labels.toTypedArray(), selectedIndex) { dialog, which ->
                    if (which == 0) {
                        selectedCameraId = null
                        selectedPhysicalCameraId = null
                        frontCamera = false
                        getSharedPreferences("vrbox_camera_settings", MODE_PRIVATE).edit()
                            .remove("selected_camera_id")
                            .remove("selected_physical_camera_id")
                            .apply()
                        zoomButton.text = "ОБЪЕКТИВЫ"
                    } else {
                        val choice = options[which - 1]
                        selectedCameraId = choice.logicalId
                        selectedPhysicalCameraId = choice.physicalId
                        frontCamera = false
                        getSharedPreferences("vrbox_camera_settings", MODE_PRIVATE).edit()
                            .putString("selected_camera_id", choice.logicalId)
                            .putString("selected_physical_camera_id", choice.physicalId)
                            .apply()
                        zoomButton.text = if (choice.physicalId == null) "КАМЕРА ${choice.logicalId}"
                            else "ОБЪЕКТИВ ${choice.physicalId}"
                    }
                    dialog.dismiss()
                    closeDirectCamera2Preview()
                    startCamera()
                }
                .setNegativeButton("Закрыть", null)
                .show()
            status.text = "Найдено вариантов объективов: ${options.size}"
        } catch (e: Exception) {
            status.text = "Ошибка списка камер: ${e.localizedMessage}"
        }
    }

    // The camera picker uses this same <1.8 mm rule for its "КАНДИДАТ: УЛЬТРАШИРИК" mark.
    // Apply the 180-degree correction only to that marked lens, never to the main/front camera.
    private fun isMarkedUltraWideCamera(logicalId: String?, physicalId: String?): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || logicalId == null) return false
        return try {
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            val characteristics = manager.getCameraCharacteristics(physicalId ?: logicalId)
            val focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.minOrNull() ?: return false
            focal < 1.8f
        } catch (_: Exception) {
            false
        }
    }

    private fun findUltraWideCameraTarget(provider: ProcessCameraProvider): WideCameraTarget? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            val rearIds = manager.cameraIdList.filter { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
            val candidates = mutableListOf<WideCameraTarget>()
            val allFocals = mutableListOf<Float>()
            for (id in rearIds) {
                val characteristics = manager.getCameraCharacteristics(id)
                characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.let { allFocals.addAll(it.toList()) }
                for (physicalId in characteristics.physicalCameraIds) {
                    val physical = manager.getCameraCharacteristics(physicalId)
                    physical.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()?.let {
                        candidates.add(WideCameraTarget(id, physicalId, it))
                        allFocals.add(it)
                    }
                }
            }
            val mainFocal = allFocals.maxOrNull() ?: return null
            // Also support phones that expose the ultra-wide lens as a separate Camera2 camera ID.
            for (id in rearIds) {
                val characteristics = manager.getCameraCharacteristics(id)
                if (characteristics.physicalCameraIds.isNotEmpty()) continue
                val focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: continue
                if (focal < mainFocal * 0.8f) candidates.add(WideCameraTarget(id, null, focal))
            }
            val availableIds = provider.availableCameraInfos.mapNotNull {
                try { Camera2CameraInfo.from(it).cameraId } catch (_: Exception) { null }
            }.toSet()
            candidates.filter { it.logicalCameraId in availableIds && it.focalLength < mainFocal * 0.8f }
                .minByOrNull { it.focalLength }
        } catch (_: Exception) { null }
    }

    private fun showCameraDiagnostics() {
        val lines = mutableListOf<String>()
        try {
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            val cameraXIds = cameraProvider?.availableCameraInfos?.mapNotNull {
                try { Camera2CameraInfo.from(it).cameraId } catch (_: Exception) { null }
            }?.toSet() ?: emptySet()

            lines += "УСТРОЙСТВО: ${Build.MANUFACTURER} ${Build.MODEL}"
            lines += "Android API: ${Build.VERSION.SDK_INT}"
            lines += "CameraX доступные ID: ${if (cameraXIds.isEmpty()) "нет данных" else cameraXIds.joinToString()}"
            lines += "Camera2 всего ID: ${manager.cameraIdList.size}"
            lines += ""

            // Some Xiaomi firmware hides auxiliary camera IDs from cameraIdList.
            // Probe numeric IDs exposed by the vendor camera service.
            val listedIds = manager.cameraIdList.toSet()
            val hiddenIds = mutableListOf<String>()
            for (candidate in 0..511) {
                val candidateId = candidate.toString()
                if (candidateId in listedIds) continue
                try {
                    manager.getCameraCharacteristics(candidateId)
                    hiddenIds += candidateId
                } catch (_: Exception) {
                    // Not exposed by this firmware.
                }
            }
            discoveredHiddenCameraIds = hiddenIds.toList()
            lines += "СКРЫТЫЕ CAMERA2 ID (проверка 0..511): ${if (hiddenIds.isEmpty()) "НЕ НАЙДЕНЫ" else hiddenIds.joinToString()}"
            for (hiddenId in hiddenIds) {
                try {
                    val hc = manager.getCameraCharacteristics(hiddenId)
                    val hfName = when (hc.get(CameraCharacteristics.LENS_FACING)) {
                        CameraCharacteristics.LENS_FACING_BACK -> "ЗАДНЯЯ"
                        CameraCharacteristics.LENS_FACING_FRONT -> "ПЕРЕДНЯЯ"
                        CameraCharacteristics.LENS_FACING_EXTERNAL -> "ВНЕШНЯЯ"
                        else -> "НЕИЗВЕСТНАЯ"
                    }
                    val hFocal = hc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    val hAperture = hc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
                    lines += "  HIDDEN ID $hiddenId: $hfName • фокус=${hFocal?.joinToString { "%.3f мм".format(Locale.US, it) } ?: "нет данных"} • диафрагма=${hAperture?.joinToString() ?: "нет данных"}"
                } catch (e: Exception) {
                    lines += "  HIDDEN ID $hiddenId: ошибка чтения ${e.localizedMessage}"
                }
            }
            lines += ""

            for (id in manager.cameraIdList) {
                val c = manager.getCameraCharacteristics(id)
                val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "ЗАДНЯЯ"
                    CameraCharacteristics.LENS_FACING_FRONT -> "ПЕРЕДНЯЯ"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "ВНЕШНЯЯ"
                    else -> "НЕИЗВЕСТНАЯ"
                }
                val focals = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val apertures = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
                val capNames = caps.map { cap ->
                    when (cap) {
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE -> "BACKWARD_COMPATIBLE"
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR -> "MANUAL_SENSOR"
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW -> "RAW"
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> "LOGICAL_MULTI_CAMERA"
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT -> "DEPTH"
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO -> "HIGH_SPEED_VIDEO"
                        else -> "CAP_$cap"
                    }
                }
                val hardware = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                    else -> "UNKNOWN"
                }
                val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) c.physicalCameraIds else emptySet()
                lines += "========== CAMERA ID $id =========="
                lines += "Направление: $facing"
                lines += "CameraX доступна: ${if (id in cameraXIds) "ДА" else "НЕТ"}"
                lines += "Уровень Camera2: $hardware"
                lines += "Фокусное расстояние: ${focals?.joinToString { "%.3f мм".format(Locale.US, it) } ?: "не сообщается"}"
                lines += "Диафрагма: ${apertures?.joinToString() ?: "нет данных"}"
                lines += "Возможности: ${if (capNames.isEmpty()) "нет данных" else capNames.joinToString()}"
                lines += "Физические ID: ${if (physicalIds.isEmpty()) "НЕ ПЕРЕДАНЫ" else physicalIds.joinToString()}"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    for (pid in physicalIds) {
                        try {
                            val pc = manager.getCameraCharacteristics(pid)
                            val pf = pc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                            val pa = pc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
                            lines += "  -- PHYSICAL $pid --"
                            lines += "  Фокус: ${pf?.joinToString { "%.3f мм".format(Locale.US, it) } ?: "нет данных"}"
                            lines += "  Диафрагма: ${pa?.joinToString() ?: "нет данных"}"
                            lines += "  CameraX parent: $id"
                        } catch (e: Exception) {
                            lines += "  Ошибка чтения physical $pid: ${e.message}"
                        }
                    }
                }
                lines += ""
            }
        } catch (e: Exception) {
            lines += "ОШИБКА CAMERA2: ${e.localizedMessage}"
        }

        val zoom = boundCamera?.cameraInfo?.zoomState?.value
        lines += "CameraX zoom: " + (zoom?.let { "min=${it.minZoomRatio}x, max=${it.maxZoomRatio}x, текущий=${it.zoomRatio}x" } ?: "нет данных")
        lines += "Выбранный logical ID: ${selectedCameraId ?: "авто"}"
        lines += "Выбранный physical ID: ${selectedPhysicalCameraId ?: "нет"}"
        lines += ""
        lines += "Скопируй этот отчёт и отправь его сюда."

        val report = lines.joinToString("\n")
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Диагностика Camera2")
            .setMessage(report)
            .setPositiveButton("Копировать отчёт") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("VRBoxCamera diagnostics", report))
                Toast.makeText(this, "Отчёт скопирован. Вставь его в чат.", Toast.LENGTH_LONG).show()
            }
            .setNeutralButton("Проверить запуск ID") { _, _ -> probeHiddenCameraStreams() }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    // Open each hidden Camera2 ID, configure a preview session and wait for a real frame.
    private fun probeHiddenCameraStreams() {
        val ids = discoveredHiddenCameraIds
        if (ids.isEmpty()) {
            Toast.makeText(this, "Сначала запусти диагностику, скрытые ID не найдены", Toast.LENGTH_LONG).show()
            return
        }
        val manager = getSystemService(CAMERA_SERVICE) as CameraManager
        val handler = Handler(Looper.getMainLooper())
        val results = mutableListOf<String>()
        // Release CameraX preview/recording first: many phones cannot open another
        // camera device while the app's normal rear camera is still bound.
        cameraProvider?.unbindAll()
        boundCamera = null
        videoCapture = null
        Toast.makeText(this, "Освобождаю основную камеру и проверяю ${ids.size} скрытых ID…", Toast.LENGTH_LONG).show()
        var index = 0

        fun nextCamera() {
            if (index >= ids.size) {
                // Restore the normal VR preview after the diagnostic pass.
                startCamera()
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Результат проверки скрытых камер")
                    .setMessage(results.joinToString("\\n\\n") + "\\n\\n«КАДР ПОЛУЧЕН» означает, что камера реально выдала изображение.")
                    .setPositiveButton("Готово", null)
                    .show()
                return
            }
            val id = ids[index++]
            val reader = try {
                ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2)
            } catch (e: Exception) {
                results += "ID $id: ImageReader error — ${e.message}"
                nextCamera()
                return
            }
            var device: CameraDevice? = null
            var session: CameraCaptureSession? = null
            var finished = false

            fun finishOne(message: String) {
                if (finished) return
                finished = true
                handler.removeCallbacksAndMessages("probe_$id")
                results += "ID $id: $message"
                try { session?.close() } catch (_: Exception) {}
                try { device?.close() } catch (_: Exception) {}
                try { reader.close() } catch (_: Exception) {}
                handler.postDelayed({ nextCamera() }, 250)
            }

            reader.setOnImageAvailableListener({ source ->
                val frame = try { source.acquireLatestImage() } catch (_: Exception) { null }
                if (frame != null) {
                    frame.close()
                    finishOne("КАДР ПОЛУЧЕН — камера открылась и выдала изображение")
                }
            }, handler)

            val timeout = Runnable {
                finishOne(
                    if (device == null) "ТАЙМАУТ — не удалось открыть за 5 секунд"
                    else if (session == null) "ОТКРЫТА, НО СЕССИЯ НЕ СОЗДАНА (таймаут)"
                    else "ПОТОК НЕ ПРИШЁЛ (таймаут)"
                )
            }
            handler.postAtTime(timeout, "probe_$id", android.os.SystemClock.uptimeMillis() + 5000L)

            try {
                manager.openCamera(id, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (finished) { camera.close(); return }
                        device = camera
                        try {
                            camera.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(configured: CameraCaptureSession) {
                                    if (finished) { configured.close(); return }
                                    session = configured
                                    try {
                                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                            addTarget(reader.surface)
                                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                        }.build()
                                        configured.setRepeatingRequest(request, null, handler)
                                    } catch (e: Exception) {
                                        finishOne("ОТКРЫТА, ОШИБКА ЗАПУСКА ПОТОКА: ${e.message}")
                                    }
                                }
                                override fun onConfigureFailed(failed: CameraCaptureSession) {
                                    finishOne("ОТКРЫТА, НО ПРОШИВКА ОТКЛОНИЛА PREVIEW-СЕССИЮ")
                                }
                            }, handler)
                        } catch (e: Exception) {
                            finishOne("ОТКРЫТА, ОШИБКА СОЗДАНИЯ СЕССИИ: ${e.message}")
                        }
                    }
                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        finishOne("ОТКЛЮЧЕНА СИСТЕМОЙ")
                    }
                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        finishOne("ОШИБКА ОТКРЫТИЯ: код $error")
                    }
                }, handler)
            } catch (e: Exception) {
                finishOne("ОШИБКА ОТКРЫТИЯ: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        nextCamera()
    }

    private fun beginCountdown() {
        if (recording != null || countdownTimer != null) return
        if (videoCapture == null && !usingDirectCamera2) {
            Toast.makeText(this, "Камера ещё запускается", Toast.LENGTH_SHORT).show()
            return
        }
        if (usingDirectCamera2 && camera2PreviewSession == null) {
            Toast.makeText(this, "Ширик ещё запускается — подожди пару секунд", Toast.LENGTH_SHORT).show()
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
        if (usingDirectCamera2) {
            startCamera2Recording()
            return
        }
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
                    recordDot.visibility = View.VISIBLE
                    setMenuVisible(false)
                    handOverlay.menuVisible = false
                    recordButton.isEnabled = true
                    recordButton.text = "● ИДЁТ ЗАПИСЬ"
                    status.text = "ЗАПИСЬ ИДЁТ • ДВОЙНОЕ КАСАНИЕ — ПОКАЗАТЬ СТОП"
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recordingActive = false
                    recordDot.visibility = View.GONE
                    handOverlay.menuVisible = false
                    setMenuVisible(true)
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
        if (!recordingActive && !camera2RecordingActive && recording == null) return
        if (camera2RecordingActive) {
            stopCamera2Recording()
            return
        }
        recording?.stop()
        handOverlay.menuVisible = false
        status.text = "Завершаю сохранение видео…"
    }

    override fun onResume() {
        super.onResume()
        if (::stereoPreview.isInitialized) stereoPreview.onResume()
    }

    override fun onPause() {
        closeDirectCamera2Preview()
        if (::stereoPreview.isInitialized) stereoPreview.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        browserPages.forEach { it.stopLoading(); it.destroy() }
        browserPages.clear()
        countdownTimer?.cancel()
        recording?.stop()
        closeDirectCamera2Preview()
        handAnalysis?.clearAnalyzer()
        handAnalyzer?.close()
        handExecutor.shutdown()
        cameraProvider?.unbindAll()
        super.onDestroy()
    }
}
