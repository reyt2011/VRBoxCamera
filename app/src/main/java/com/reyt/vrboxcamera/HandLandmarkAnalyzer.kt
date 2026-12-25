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
import kotlin.math.sqrt

enum class TrackerDelegateMode { AUTO, GPU, CPU }

/**
 * Camera-frame hand tracker. Only complete, in-frame landmark sets are emitted.
 * Missing detections clear the temporal cache immediately; identities are associated
 * by handedness rather than result-list position.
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
    private var pixelBuffer = IntArray(0)
    private var frameBitmap: Bitmap? = null
    private var sourceX = IntArray(0)
    private var sourceY = IntArray(0)
    private var mapWidth = 0
    private var mapHeight = 0
    private var mapOutWidth = 0
    private var mapOutHeight = 0
    private val fingerPairs = listOf(8 to 6, 12 to 10, 16 to 14, 20 to 18)
    private val smoothedByHand = mutableMapOf<String, List<Pair<Float, Float>>>()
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
                .setMinHandDetectionConfidence(0.60f)
                .setMinHandPresenceConfidence(0.60f)
                .setMinTrackingConfidence(0.60f)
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

    @Synchronized override fun analyze(image: ImageProxy) {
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
            onHands(emptyList())
        } finally {
            image.close()
            busy.set(false)
        }
    }

    /** Called with an ImageReader frame from direct Camera2 preview. Takes ownership. */
    @Synchronized fun analyzeCamera2(image: Image, rotationDegrees: Int) {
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
            onHands(emptyList())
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
            val handedness = result.handedness()
            val current = mutableMapOf<String, List<Pair<Float, Float>>>()
            val tracked = mutableListOf<TrackedHand>()

            result.landmarks().forEachIndexed { index, rawLandmarks ->
                val category = handedness.getOrNull(index)?.maxByOrNull { it.score() }
                val categoryName = category?.categoryName().orEmpty()
                val handName = when (categoryName.lowercase()) {
                    // MediaPipe's handedness labels assume a mirrored selfie image.
                    // The analyzer receives the unmirrored camera buffer, so swap labels.
                    "left" -> "RIGHT"
                    "right" -> "LEFT"
                    else -> "UNKNOWN"
                }
                val handScore = category?.score() ?: 0f
                if (handName == "UNKNOWN" || handScore < .60f || rawLandmarks.size < 21) return@forEachIndexed

                // Mirror tracking horizontally so the hand model and palm menu follow
                // the same left-right direction as the mirrored headset view.
                val points = List(21) { i -> val p = rawLandmarks[i]; Pair(p.x(), p.y()) }
                val depths = List(21) { rawLandmarks[it].z() }
                // Use per-joint visibility/presence when the model supplies them. Some
                // HandLandmarker model exports omit these optional fields; in that case
                // geometry checks below remain, but occlusion cannot be certified.
                val jointQuality = List(21) { i ->
                    val landmark = rawLandmarks[i]
                    minOf(landmark.visibility().orElse(1f), landmark.presence().orElse(1f))
                }
                val inFrame = points.all { it.first.isFinite() && it.second.isFinite() &&
                    it.first in 0f..1f && it.second in 0f..1f } &&
                    depths.all { it.isFinite() && kotlin.math.abs(it) < 1.0f } &&
                    jointQuality.all { it.isFinite() && it >= .55f }
                if (!inFrame) return@forEachIndexed

                val palmWidth = distance(points[5], points[17])
                val palmLength = distance(points[0], points[9])
                if (!palmWidth.isFinite() || !palmLength.isFinite() ||
                    palmWidth < .018f || palmLength < .012f) return@forEachIndexed

                val previous = smoothedByHand[handName]
                // Low previous-frame weight minimizes tracking lag while keeping minor jitter down.
                val smooth = if (previous != null && previous.size == points.size) {
                    points.mapIndexed { i, point ->
                        Pair(previous[i].first * .10f + point.first * .90f,
                             previous[i].second * .10f + point.second * .90f)
                    }
                } else points
                current[handName] = smooth

                fun wristDistance(point: Pair<Float, Float>): Float {
                    val dx = point.first - smooth[0].first
                    val dy = point.second - smooth[0].second
                    return sqrt(dx * dx + dy * dy)
                }
                val extended = fingerPairs
                    .count { (tip, pip) ->
                        wristDistance(smooth[tip]) > wristDistance(smooth[pip]) * 1.10f
                    }
                val gesture = when {
                    extended >= 4 -> "Open_Palm"
                    extended <= 1 -> "Closed_Fist"
                    else -> "None"
                }
                tracked += TrackedHand(
                    landmarks = smooth,
                    gesture = gesture,
                    gestureScore = handScore,
                    handedness = handName,
                    handednessScore = handScore,
                    depths = depths,
                    validLandmarks = jointQuality.map { it.isFinite() && it >= .55f }
                )
            }

            // A missing hand is removed immediately; no stale smoothed coordinates survive.
            smoothedByHand.clear()
            smoothedByHand.putAll(current)
            onHands(tracked)
        } finally {
            if (bitmap !== frameBitmap) bitmap.recycle()
        }
    }

    private fun distance(a: Pair<Float, Float>, b: Pair<Float, Float>): Float {
        val dx = a.first - b.first
        val dy = a.second - b.second
        return sqrt(dx * dx + dy * dy)
    }

    private fun toBitmap(
        width: Int, height: Int,
        yBuffer: ByteBuffer, yRowStride: Int, yPixelStride: Int,
        uBuffer: ByteBuffer, uRowStride: Int, uPixelStride: Int,
        vBuffer: ByteBuffer, vRowStride: Int, vPixelStride: Int,
        rotationDegrees: Int
    ): Bitmap {
        val scale = minOf(1f, 384f / maxOf(width, height).toFloat())
        val outW = (width * scale).toInt().coerceAtLeast(1)
        val outH = (height * scale).toInt().coerceAtLeast(1)
        val yBase = yBuffer.position()
        val uBase = uBuffer.position()
        val vBase = vBuffer.position()
        if (mapWidth != width || mapHeight != height || mapOutWidth != outW || mapOutHeight != outH) {
            mapWidth = width; mapHeight = height; mapOutWidth = outW; mapOutHeight = outH
            sourceX = IntArray(outW) { it * width / outW }
            sourceY = IntArray(outH) { it * height / outH }
        }
        if (pixelBuffer.size != outW * outH) pixelBuffer = IntArray(outW * outH)
        val out = pixelBuffer
        for (row in 0 until outH) {
            val sy = sourceY[row]
            for (col in 0 until outW) {
                val sx = sourceX[col]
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
        var bitmap = frameBitmap
        if (bitmap == null || bitmap.width != outW || bitmap.height != outH) {
            bitmap?.recycle()
            bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            frameBitmap = bitmap
        }
        bitmap.setPixels(out, 0, outW, 0, 0, outW, outH)
        if (rotationDegrees % 360 == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        return rotated
    }

    @Synchronized override fun close() {
        closed = true
        try { landmarker?.close() } catch (_: Exception) {}
        landmarker = null
        frameBitmap?.recycle()
        frameBitmap = null
        pixelBuffer = IntArray(0)
        smoothedByHand.clear()
    }
}
