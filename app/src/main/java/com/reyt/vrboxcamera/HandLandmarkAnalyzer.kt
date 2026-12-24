package com.reyt.vrboxcamera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.Image
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.components.processors.ClassifierOptions
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

enum class TrackerDelegateMode { AUTO, GPU, CPU }

/** Shared MediaPipe hand analyzer for CameraX and direct Camera2 image streams. */
class HandLandmarkAnalyzer(
    private val context: Context,
    private val onHands: (List<TrackedHand>) -> Unit,
    private val onError: (String) -> Unit,
    private val delegateMode: TrackerDelegateMode = TrackerDelegateMode.AUTO
) : ImageAnalysis.Analyzer, AutoCloseable {
    private val busy = AtomicBoolean(false)
    @Volatile private var lastTimestampMs = 0L
    @Volatile private var closed = false
    @Volatile private var recognizer: GestureRecognizer? = null
    private val smoothedHands = mutableListOf<List<Pair<Float, Float>>>()
    @Volatile private var rotationAdjustmentDegrees = 0

    // Create the task lazily on the same worker thread that processes video frames.
    private fun getRecognizer(): GestureRecognizer {
        recognizer?.let { return it }
        fun options(useGpu: Boolean): GestureRecognizer.GestureRecognizerOptions {
            val base = BaseOptions.builder().setModelAssetPath("gesture_recognizer.task")
            if (useGpu) base.setDelegate(Delegate.GPU)
            return GestureRecognizer.GestureRecognizerOptions.builder()
                .setBaseOptions(base.build())
                .setRunningMode(RunningMode.VIDEO)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.50f)
                .setMinHandPresenceConfidence(0.50f)
                .setMinTrackingConfidence(0.50f)
                .setCannedGesturesClassifierOptions(ClassifierOptions.builder().setScoreThreshold(0.45f).build())
                .build()
        }
        val created = when (delegateMode) {
            TrackerDelegateMode.CPU -> GestureRecognizer.createFromOptions(context, options(false))
            TrackerDelegateMode.GPU -> GestureRecognizer.createFromOptions(context, options(true))
            TrackerDelegateMode.AUTO -> try { GestureRecognizer.createFromOptions(context, options(true)) }
                catch (_: Exception) { GestureRecognizer.createFromOptions(context, options(false)) }
        }
        recognizer = created
        return created
    }
    fun setRotationAdjustmentDegrees(degrees: Int) {
        rotationAdjustmentDegrees = ((degrees % 360) + 360) % 360
    }

    override fun analyze(image: ImageProxy) {
        if (closed || !busy.compareAndSet(false, true)) {
            image.close()
            return
        }
        try {
            process(
                image.width, image.height,
                image.planes[0].buffer, image.planes[0].rowStride, image.planes[0].pixelStride,
                image.planes[1].buffer, image.planes[1].rowStride, image.planes[1].pixelStride,
                image.planes[2].buffer, image.planes[2].rowStride, image.planes[2].pixelStride,
                (image.imageInfo.rotationDegrees + rotationAdjustmentDegrees) % 360, image.imageInfo.timestamp
            )
        } catch (e: Exception) {
            onError(e.localizedMessage ?: e.javaClass.simpleName)
        } finally {
            image.close()
            busy.set(false)
        }
    }

    /** Called with an ImageReader frame from the direct Camera2 preview session. Takes ownership of image. */
    fun analyzeCamera2(image: Image, rotationDegrees: Int) {
        if (closed || !busy.compareAndSet(false, true)) {
            image.close()
            return
        }
        try {
            val p = image.planes
            process(
                image.width, image.height,
                p[0].buffer, p[0].rowStride, p[0].pixelStride,
                p[1].buffer, p[1].rowStride, p[1].pixelStride,
                p[2].buffer, p[2].rowStride, p[2].pixelStride,
                (rotationDegrees + rotationAdjustmentDegrees) % 360, image.timestamp
            )
        } catch (e: Exception) {
            onError(e.localizedMessage ?: e.javaClass.simpleName)
        } finally {
            image.close()
            busy.set(false)
        }
    }

    private fun process(
        width: Int, height: Int,
        yBuffer: ByteBuffer, yRowStride: Int, yPixelStride: Int,
        uBuffer: ByteBuffer, uRowStride: Int, uPixelStride: Int,
        vBuffer: ByteBuffer, vRowStride: Int, vPixelStride: Int,
        rotationDegrees: Int, timestampNs: Long
    ) {
        val bitmap = toBitmap(
            width, height, yBuffer, yRowStride, yPixelStride,
            uBuffer, uRowStride, uPixelStride, vBuffer, vRowStride, vPixelStride,
            rotationDegrees
        )
        try {
            val mpImage = BitmapImageBuilder(bitmap).build()
            val timestampMs = (timestampNs / 1_000_000L).coerceAtLeast(lastTimestampMs + 1L)
            lastTimestampMs = timestampMs
            val result = getRecognizer().recognizeForVideo(mpImage, timestampMs)
            val tracked = result.landmarks().mapIndexed { index, landmarks ->
                val category = result.gestures().getOrNull(index)?.firstOrNull()
                val points = landmarks.map { point -> Pair(point.x(), point.y()) }
                val previous = smoothedHands.getOrNull(index)
                val smooth = if (previous != null && previous.size == points.size) points.mapIndexed { i, point ->
                    Pair(previous[i].first * .18f + point.first * .82f, previous[i].second * .18f + point.second * .82f)
                } else points
                if (smoothedHands.size <= index) smoothedHands.add(smooth) else smoothedHands[index] = smooth
                TrackedHand(smooth, category?.categoryName() ?: "None", category?.score() ?: 0f)
            }
            while (smoothedHands.size > tracked.size) smoothedHands.removeAt(smoothedHands.lastIndex)
            onHands(tracked)
        } finally {
            bitmap.recycle()
        }
    }

    private fun toBitmap(
        width: Int, height: Int,
        yBuffer: ByteBuffer, yRowStride: Int, yPixelStride: Int,
        uBuffer: ByteBuffer, uRowStride: Int, uPixelStride: Int,
        vBuffer: ByteBuffer, vRowStride: Int, vPixelStride: Int,
        rotationDegrees: Int
    ): Bitmap {
        // Keep analysis near 320x180: 640x360 camera streams must not collapse to 160x90.
        // Larger inputs are downscaled, smaller inputs are kept at their native size.
        val scale = minOf(1f, 320f / maxOf(width, height).toFloat())
        val outW = (width * scale).toInt().coerceAtLeast(1)
        val outH = (height * scale).toInt().coerceAtLeast(1)
        val yBase = yBuffer.position()
        val uBase = uBuffer.position()
        val vBase = vBuffer.position()
        val out = IntArray(outW * outH)
        for (row in 0 until outH) {
            val sy = (row * height / outH).coerceAtMost(height - 1)
            for (col in 0 until outW) {
                val sx = (col * width / outW).coerceAtMost(width - 1)
                val yy = (yBuffer.get(yBase + sy * yRowStride + sx * yPixelStride).toInt() and 0xff) - 16
                val u = (uBuffer.get(uBase + (sy shr 1) * uRowStride + (sx shr 1) * uPixelStride).toInt() and 0xff) - 128
                val v = (vBuffer.get(vBase + (sy shr 1) * vRowStride + (sx shr 1) * vPixelStride).toInt() and 0xff) - 128
                val y = (if (yy < 0) 0 else yy) * 1192
                val r = (y + 1634 * v).coerceIn(0, 262143)
                val g = (y - 833 * v - 400 * u).coerceIn(0, 262143)
                val b = (y + 2066 * u).coerceIn(0, 262143)
                out[row * outW + col] = (0xff shl 24) or ((r shr 10) shl 16) or ((g shr 10) shl 8) or (b shr 10)
            }
        }
        val bitmap = Bitmap.createBitmap(out, outW, outH, Bitmap.Config.ARGB_8888)
        if (rotationDegrees % 360 == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        bitmap.recycle()
        return rotated
    }

    override fun close() {
        closed = true
        try { recognizer?.close() } catch (_: Exception) {}
        recognizer = null
        smoothedHands.clear()
    }
}
