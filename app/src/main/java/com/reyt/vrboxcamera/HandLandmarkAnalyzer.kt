package com.reyt.vrboxcamera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker.HandLandmarkerOptions
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/** Lightweight CameraX analyzer used only while the hand-test mode is enabled. */
class HandLandmarkAnalyzer(
    context: Context,
    private val onHands: (List<List<Pair<Float, Float>>>) -> Unit,
    private val onError: (String) -> Unit
) : ImageAnalysis.Analyzer, AutoCloseable {
    private val busy = AtomicBoolean(false)
    @Volatile private var lastTimestampMs = 0L
    private val landmarker: HandLandmarker

    init {
        val base = BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build()
        val options = HandLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.45f)
            .setMinHandPresenceConfidence(0.45f)
            .setMinTrackingConfidence(0.45f)
            .build()
        landmarker = HandLandmarker.createFromOptions(context, options)
    }

    override fun analyze(image: ImageProxy) {
        if (!busy.compareAndSet(false, true)) {
            image.close()
            return
        }
        try {
            val bitmap = image.toHandBitmap()
            val mpImage = BitmapImageBuilder(bitmap).build()
            val timestampMs = (image.imageInfo.timestamp / 1_000_000L).coerceAtLeast(lastTimestampMs + 1L)
            lastTimestampMs = timestampMs
            val result = landmarker.detectForVideo(mpImage, timestampMs)
            val hands = result.landmarks().map { landmarks ->
                landmarks.map { point -> Pair(point.x(), point.y()) }
            }
            onHands(hands)
            bitmap.recycle()
        } catch (e: Exception) {
            onError(e.localizedMessage ?: e.javaClass.simpleName)
        } finally {
            image.close()
            busy.set(false)
        }
    }

    override fun close() {
        landmarker.close()
    }

    private fun ImageProxy.toHandBitmap(): Bitmap {
        // Downsample before inference: hand tracking does not need the full preview resolution.
        val w = (width / 2).coerceAtLeast(1)
        val h = (height / 2).coerceAtLeast(1)
        val sourceW = width
        val sourceH = height
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yBase = yBuf.position()
        val uBase = uBuf.position()
        val vBase = vBuf.position()
        val out = IntArray(w * h)
        for (row in 0 until h) {
            val sourceY = (row * sourceH / h).coerceAtMost(sourceH - 1)
            val yRow = yBase + sourceY * yPlane.rowStride
            val uvRow = uBase + (sourceY shr 1) * uPlane.rowStride
            val vvRow = vBase + (sourceY shr 1) * vPlane.rowStride
            for (col in 0 until w) {
                val sourceX = (col * sourceW / w).coerceAtMost(sourceW - 1)
                val yy = (yBuf.get(yRow + sourceX).toInt() and 0xff) - 16
                val uvIndex = (sourceX shr 1) * uPlane.pixelStride
                val u = (uBuf.get(uvRow + uvIndex).toInt() and 0xff) - 128
                val v = (vBuf.get(vvRow + uvIndex).toInt() and 0xff) - 128
                val y = (if (yy < 0) 0 else yy) * 1192
                val r = (y + 1634 * v).coerceIn(0, 262143)
                val g = (y - 833 * v - 400 * u).coerceIn(0, 262143)
                val b = (y + 2066 * u).coerceIn(0, 262143)
                out[row * w + col] = (0xff shl 24) or
                    ((r shr 10) shl 16) or ((g shr 10) shl 8) or (b shr 10)
            }
        }
        val bitmap = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        val rotation = imageInfo.rotationDegrees
        if (rotation == 0) return bitmap
        val matrix = android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        bitmap.recycle()
        return rotated
    }
}
