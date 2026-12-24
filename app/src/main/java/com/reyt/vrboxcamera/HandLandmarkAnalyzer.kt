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
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

enum class TrackerDelegateMode { AUTO, GPU, CPU }

/**
 * Landmark-only tracker. Unlike GestureRecognizer this does not run the canned
 * gesture classifier on every frame; gestures are derived from the 21 landmarks.
 * The task is created and used on the same analysis thread (required by GPU delegate).
 */
class HandLandmarkAnalyzer(
    private val context: Context,
    private val onHands: (List<TrackedHand>) -> Unit,
    private val onError: (String) -> Unit,
    private val delegateMode: TrackerDelegateMode = TrackerDelegateMode.AUTO
) : ImageAnalysis.Analyzer, AutoCloseable {
    private val busy = AtomicBoolean(false)
    @Volatile private var lastTimestampMs = 0L
    @Volatile private var closed = false
    @Volatile private var landmarker: HandLandmarker? = null
    private val smoothedHands = mutableListOf<List<Pair<Float, Float>>>()
    @Volatile private var rotationAdjustmentDegrees = 0

    private fun getLandmarker(): HandLandmarker {
        landmarker?.let { return it }
        fun options(useGpu: Boolean): HandLandmarker.HandLandmarkerOptions {
            val base = BaseOptions.builder().setModelAssetPath("hand_landmarker.task")
            if (useGpu) base.setDelegate(Delegate.GPU)
            return HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(base.build())
                .setRunningMode(RunningMode.VIDEO)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.55f)
                .setMinHandPresenceConfidence(0.50f)
                .setMinTrackingConfidence(0.50f)
                .build()
        }
        val created = when (delegateMode) {
            TrackerDelegateMode.CPU -> HandLandmarker.createFromOptions(context, options(false))
            TrackerDelegateMode.GPU -> HandLandmarker.createFromOptions(context, options(true))
            TrackerDelegateMode.AUTO -> try {
                HandLandmarker.createFromOptions(context, options(true))
            } catch (_: Exception) {
                HandLandmarker.createFromOptions(context, options(false))
            }
        }
        landmarker = created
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

    /** Called with an ImageReader frame from the direct Camera2 preview session. Takes ownership. */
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
            val result = getLandmarker().detectForVideo(mpImage, timestampMs)
            val tracked = result.landmarks().mapIndexed { index, landmarks ->
                val points = landmarks.map { Pair(it.x(), it.y()) }
                val previous = smoothedHands.getOrNull(index)
                // Light smoothing: retain a little stability without the visible delay
                // caused by the old 62% previous-frame filter.
                val smooth = if (previous != null && previous.size == points.size) {
                    points.mapIndexed { i, point ->
                        Pair(previous[i].first * .12f + point.first * .88f,
                             previous[i].second * .12f + point.second * .88f)
                    }
                } else points
                if (smoothedHands.size <= index) smoothedHands.add(smooth)
                else smoothedHands[index] = smooth

                // Four non-thumb fingers extended = open palm; at most one = fist.
                val wrist = smooth[0]
                fun wristDistance(point: Pair<Float, Float>): Float {
                    val dx = point.first - wrist.first
                    val dy = point.second - wrist.second
                    return kotlin.math.sqrt(dx * dx + dy * dy)
                }
                val extended = listOf(8 to 6, 12 to 10, 16 to 14, 20 to 18)
                    .count { (tip, pip) ->
                        wristDistance(smooth[tip]) > wristDistance(smooth[pip]) * 1.10f
                    }
                val gesture = when {
                    extended >= 4 -> "Open_Palm"
                    extended <= 1 -> "Closed_Fist"
                    else -> "None"
                }
                TrackedHand(smooth, gesture, 1f)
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
        // Keep enough detail for palm landmarks while avoiding full-resolution CPU conversion.
        val scale = minOf(1f, 384f / maxOf(width, height).toFloat())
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
        try { landmarker?.close() } catch (_: Exception) {}
        landmarker = null
        smoothedHands.clear()
    }
}
