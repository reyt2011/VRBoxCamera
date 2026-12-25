package com.reyt.vrboxcamera

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View

/** Display modes for the same live landmark stream. Rendering never controls tracking. */
enum class HandVisualMode { COLORED, SKELETON, HIDDEN }

/**
 * Stereo hand visualization driven by 21 joint landmarks.
 * Tracking and gesture processing continue regardless of the selected visual mode.
 */
class HandTrackingOverlay(context: Context) : View(context) {
    init {
        elevation = 12f * resources.displayMetrics.density
    }

    @Volatile private var hands: List<TrackedHand> = emptyList()

    var visualMode: HandVisualMode = HandVisualMode.COLORED
        set(value) { field = value; invalidate() }

    private val fingerColors = intArrayOf(
        0xFFFFB74D.toInt(), // thumb - orange
        0xFF42A5F5.toInt(), // index - blue
        0xFF66BB6A.toInt(), // middle - green
        0xFFAB7CFA.toInt(), // ring - violet
        0xFFEF668C.toInt()  // little - pink
    )
    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val palmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val palmOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xCCDAF3FF.toInt()
    }
    private val menuPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassRect = RectF()
    private val glassMatrix = Matrix()
    private var fpsWindowStart = 0L
    private var fpsFrames = 0
    private var overlayFps = 0
    private val buttonColors = intArrayOf(
        0xFFFF526A.toInt(), 0xFFFFC247.toInt(), 0xFF42D9A2.toInt(),
        0xFF55A8FF.toInt(), 0xFFB084FF.toInt(), 0xFFFF78B6.toInt()
    )
    private val buttonIcons = arrayOf("■", "✦", "▤", "◎", "◇", "×")
    private fun drawGlassButton(canvas: Canvas, p1: Pair<Float, Float>, p2: Pair<Float, Float>,
                                p4: Pair<Float, Float>, button: Int, label: String) {
        val w = 100f
        val h = 70f
        val src = floatArrayOf(0f, 0f, w, 0f, 0f, h)
        val dst = floatArrayOf(p1.first, p1.second, p2.first, p2.second, p4.first, p4.second)
        if (!glassMatrix.setPolyToPoly(src, 0, dst, 0, 3)) return
        canvas.save()
        canvas.concat(glassMatrix)
        val color = buttonColors[button]
        val pressed = pressedPalmButton == button
        if (pressed) canvas.scale(.94f, .94f, w / 2f, h / 2f)
        glassRect.set(1f, 1f, w - 1f, h - 1f)
        glassPaint.style = Paint.Style.FILL
        glassPaint.color = 0xB0182033.toInt()
        canvas.drawRoundRect(glassRect, 16f, 16f, glassPaint)
        glassPaint.shader = LinearGradient(0f, 0f, w, h,
            (color and 0x00FFFFFF) or (if (pressed) 0xD0000000.toInt() else 0x85000000.toInt()),
            (color and 0x00FFFFFF) or 0x25000000, Shader.TileMode.CLAMP)
        glassPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawRoundRect(glassRect, 16f, 16f, glassPaint)
        glassPaint.shader = null
        glassPaint.style = Paint.Style.STROKE
        glassPaint.strokeWidth = 2.5f
        glassPaint.color = (color and 0x00FFFFFF) or 0xDD000000.toInt()
        canvas.drawRoundRect(glassRect, 16f, 16f, glassPaint)
        glassPaint.style = Paint.Style.FILL
        glassPaint.shader = LinearGradient(0f, 2f, 0f, 30f, 0x65FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        glassRect.set(4f, 4f, w - 4f, 32f)
        canvas.drawRoundRect(glassRect, 13f, 13f, glassPaint)
        glassPaint.shader = null
        glassPaint.textAlign = Paint.Align.CENTER
        glassPaint.isFakeBoldText = true
        glassPaint.color = 0xFFFFFFFF.toInt()
        glassPaint.textSize = 25f
        canvas.drawText(buttonIcons[button], w / 2f, 31f, glassPaint)
        glassPaint.textSize = 13f
        canvas.drawText(label, w / 2f, 53f, glassPaint)
        canvas.restore()
    }
    private fun drawFps(canvas: Canvas, eyeWidth: Float) {
        val now = System.nanoTime()
        if (fpsWindowStart == 0L) fpsWindowStart = now
        fpsFrames++
        val elapsed = now - fpsWindowStart
        if (elapsed >= 500_000_000L) {
            overlayFps = (fpsFrames * 1_000_000_000.0 / elapsed).toInt()
            fpsFrames = 0
            fpsWindowStart = now
        }
        val size = minOf(13f * resources.displayMetrics.density, eyeWidth * .045f)
        val pad = size * .65f
        val text = "UI FPS: $overlayFps"
        glassPaint.style = Paint.Style.FILL
        glassPaint.shader = null
        glassPaint.textSize = size
        glassPaint.isFakeBoldText = true
        glassPaint.textAlign = Paint.Align.LEFT
        val bw = glassPaint.measureText(text) + pad * 2
        for (eye in 0..1) {
            val x = eye * eyeWidth + pad
            val y = pad
            glassPaint.color = 0xB0182033.toInt()
            glassRect.set(x, y, x + bw, y + size + pad * 1.5f)
            canvas.drawRoundRect(glassRect, pad, pad, glassPaint)
            glassPaint.color = 0xFF72E9C0.toInt()
            canvas.drawText(text, x + pad, y + pad * .75f - glassPaint.ascent(), glassPaint)
        }
        postInvalidateOnAnimation()
    }

    var menuVisible = false
        set(value) { field = value; invalidate() }
    var torchEnabled = false
        set(value) { field = value; invalidate() }
    var cursor: Pair<Float, Float>? = null
        set(value) { field = value; invalidate() }
    var pinching = false
        set(value) { field = value; invalidate() }

    @Volatile private var palmMenuHand: TrackedHand? = null
    @Volatile private var pressedPalmButton: Int = -1

    fun updatePalmMenu(leftHand: TrackedHand?, pressedButton: Int) {
        palmMenuHand = leftHand?.takeIf { it.isFullyReliable && it.handedness == "LEFT" }
        pressedPalmButton = if (palmMenuHand == null) -1 else pressedButton
        postInvalidateOnAnimation()
    }

    fun toEyePoint(point: Pair<Float, Float>): Pair<Float, Float> {
        val eyeWidth = (width / 2f).coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val targetAspect = eyeWidth / h
        val sourceAspect = 16f / 9f
        val fitX = if (targetAspect > sourceAspect) sourceAspect / targetAspect else 1f
        val fitY = if (targetAspect > sourceAspect) 1f else targetAspect / sourceAspect
        return Pair(0.5f + (point.first - 0.5f) * fitX, 0.5f + (point.second - 0.5f) * fitY)
    }

    fun updateHands(value: List<TrackedHand>) {
        hands = value
        postInvalidateOnAnimation()
    }

    private fun drawFinger(canvas: Canvas, points: List<Pair<Float, Float>>, indices: IntArray,
                           color: Int, eyeOffset: Float, eyeWidth: Float, contentW: Float,
                           contentH: Float, baseThickness: Float) {
        fun sx(i: Int) = eyeOffset + contentW / 2f + (points[i].first - 0.5f) * contentW
        fun sy(i: Int) = height / 2f + (points[i].second - 0.5f) * contentH

        for (segment in 0 until indices.size - 1) {
            val a = indices[segment]
            val b = indices[segment + 1]
            val ax = sx(a); val ay = sy(a); val bx = sx(b); val by = sy(b)
            val widthFactor = when (segment) { 0 -> 1.0f; 1 -> .78f; else -> .62f }
            val stroke = baseThickness * widthFactor
            bonePaint.strokeWidth = stroke
            bonePaint.shader = LinearGradient(ax, ay, bx, by,
                lighten(color, 1.20f), color, Shader.TileMode.CLAMP)
            canvas.drawLine(ax, ay, bx, by, bonePaint)
            bonePaint.shader = null

            // Narrow highlight along the upper edge creates a rounded, 3D tube effect.
            highlightPaint.strokeWidth = maxOf(1.5f, stroke * .20f)
            highlightPaint.color = 0x99FFFFFF.toInt()
            canvas.drawLine(ax - stroke * .10f, ay - stroke * .10f,
                bx - stroke * .10f, by - stroke * .10f, highlightPaint)

            val jointRadius = stroke * if (segment == 0) .43f else .34f
            jointPaint.shader = LinearGradient(ax - jointRadius, ay - jointRadius,
                ax + jointRadius, ay + jointRadius,
                lighten(color, 1.35f), darken(color, .72f), Shader.TileMode.CLAMP)
            canvas.drawCircle(ax, ay, jointRadius, jointPaint)
            jointPaint.shader = null
        }
        val tip = indices.last()
        val tx = sx(tip); val ty = sy(tip)
        val radius = baseThickness * .28f
        jointPaint.shader = LinearGradient(tx-radius, ty-radius, tx+radius, ty+radius,
            lighten(color, 1.3f), darken(color, .7f), Shader.TileMode.CLAMP)
        canvas.drawCircle(tx, ty, radius, jointPaint)
        jointPaint.shader = null
    }


    private fun drawSkeleton(canvas: Canvas, hand: List<Pair<Float, Float>>,
                             eyeOffset: Float, contentW: Float, contentH: Float) {
        if (hand.size < 21) return
        fun x(i: Int) = eyeOffset + contentW / 2f + (hand[i].first - .5f) * contentW
        fun y(i: Int) = height / 2f + (hand[i].second - .5f) * contentH

        val links = arrayOf(
            intArrayOf(0, 1, 2, 3, 4),
            intArrayOf(0, 5, 6, 7, 8),
            intArrayOf(0, 9, 10, 11, 12),
            intArrayOf(0, 13, 14, 15, 16),
            intArrayOf(0, 17, 18, 19, 20),
            intArrayOf(5, 9, 13, 17, 5)
        )
        bonePaint.shader = null
        bonePaint.color = 0xFF75D9FF.toInt()
        bonePaint.strokeWidth = maxOf(2.5f, height * .0045f)
        for (chain in links) {
            for (i in 0 until chain.size - 1) {
                val a = chain[i]; val b = chain[i + 1]
                canvas.drawLine(x(a), y(a), x(b), y(b), bonePaint)
            }
        }
        jointPaint.shader = null
        for (i in 0 until 21) {
            val radius = if (i == 0 || i == 5 || i == 9 || i == 13 || i == 17) {
                maxOf(4f, height * .007f)
            } else maxOf(3f, height * .005f)
            jointPaint.color = if (i == 0) 0xFFFFC857.toInt() else 0xFFF2FAFF.toInt()
            canvas.drawCircle(x(i), y(i), radius, jointPaint)
        }
    }

    private fun lighten(color: Int, factor: Float): Int {
        val r = (((color shr 16) and 255) * factor).toInt().coerceAtMost(255)
        val g = (((color shr 8) and 255) * factor).toInt().coerceAtMost(255)
        val b = ((color and 255) * factor).toInt().coerceAtMost(255)
        return (color and -0x1000000) or (r shl 16) or (g shl 8) or b
    }

    private fun darken(color: Int, factor: Float): Int {
        val r = (((color shr 16) and 255) * factor).toInt()
        val g = (((color shr 8) and 255) * factor).toInt()
        val b = ((color and 255) * factor).toInt()
        return (color and -0x1000000) or (r shl 16) or (g shl 8) or b
    }

    private fun drawHandModel(canvas: Canvas, hand: List<Pair<Float, Float>>,
                              eyeOffset: Float, eyeWidth: Float, contentW: Float, contentH: Float) {
        if (hand.size < 21) return
        fun x(i: Int) = eyeOffset + contentW / 2f + (hand[i].first - .5f) * contentW
        fun y(i: Int) = height / 2f + (hand[i].second - .5f) * contentH

        val palm = Path().apply {
            moveTo(x(0), y(0))
            lineTo(x(1), y(1)); lineTo(x(2), y(2)); lineTo(x(5), y(5))
            lineTo(x(9), y(9)); lineTo(x(13), y(13)); lineTo(x(17), y(17))
            close()
        }
        palmPaint.shader = LinearGradient(x(5), y(5), x(17), y(17),
            0xDDA8D7E8.toInt(), 0xDD47677D.toInt(), Shader.TileMode.CLAMP)
        canvas.drawPath(palm, palmPaint)
        palmPaint.shader = null
        palmOutline.strokeWidth = maxOf(2f, height * .003f)
        canvas.drawPath(palm, palmOutline)

        val thickness = maxOf(8f, height * .018f)
        drawFinger(canvas, hand, intArrayOf(0, 1, 2, 3, 4), fingerColors[0], eyeOffset, eyeWidth, contentW, contentH, thickness * .78f)
        drawFinger(canvas, hand, intArrayOf(0, 5, 6, 7, 8), fingerColors[1], eyeOffset, eyeWidth, contentW, contentH, thickness)
        drawFinger(canvas, hand, intArrayOf(0, 9, 10, 11, 12), fingerColors[2], eyeOffset, eyeWidth, contentW, contentH, thickness * 1.08f)
        drawFinger(canvas, hand, intArrayOf(0, 13, 14, 15, 16), fingerColors[3], eyeOffset, eyeWidth, contentW, contentH, thickness * .94f)
        drawFinger(canvas, hand, intArrayOf(0, 17, 18, 19, 20), fingerColors[4], eyeOffset, eyeWidth, contentW, contentH, thickness * .78f)

        // Raised knuckle caps finish the palm-to-finger joints.
        for (i in intArrayOf(5, 9, 13, 17)) {
            val radius = thickness * .43f
            jointPaint.shader = LinearGradient(x(i)-radius, y(i)-radius, x(i)+radius, y(i)+radius,
                0xFFF0FAFF.toInt(), 0xFF57758B.toInt(), Shader.TileMode.CLAMP)
            canvas.drawCircle(x(i), y(i), radius, jointPaint)
            jointPaint.shader = null
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val eyeWidth = width / 2f
        if (eyeWidth <= 0f || height <= 0) return
        val sourceAspect = 16f / 9f
        val targetAspect = eyeWidth / height.toFloat()
        val fitX = if (targetAspect > sourceAspect) sourceAspect / targetAspect else 1f
        val fitY = if (targetAspect > sourceAspect) 1f else targetAspect / sourceAspect
        val contentW = eyeWidth * fitX
        val contentH = height * fitY

        for (tracked in hands) {
            if (!tracked.isFullyReliable) continue
            if (visualMode == HandVisualMode.HIDDEN) continue
            for (eye in 0..1) {
                when (visualMode) {
                    HandVisualMode.COLORED -> drawHandModel(canvas, tracked.landmarks, eye * eyeWidth, eyeWidth, contentW, contentH)
                    HandVisualMode.SKELETON -> drawSkeleton(canvas, tracked.landmarks, eye * eyeWidth, contentW, contentH)
                    HandVisualMode.HIDDEN -> Unit
                }
            }
        }

        if (!menuVisible && cursor != null) {
            val c = cursor!!
            for (eye in 0..1) {
                val cx = eye * eyeWidth + c.first * eyeWidth
                val cy = c.second * height
                menuPaint.style = Paint.Style.STROKE
                menuPaint.strokeWidth = 3f
                menuPaint.color = if (pinching) 0xFFFFD84D.toInt() else 0xFFFFFFFF.toInt()
                canvas.drawCircle(cx, cy, height * .018f, menuPaint)
                menuPaint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, height * .005f, menuPaint)
            }
        }


        drawFps(canvas, eyeWidth)

        if (menuVisible) {
            val hand = palmMenuHand
            if (hand != null) {
                val labels = listOf("■ СТОП", "ФОНАРЬ", "ЗАМЕТКА", "БРАУЗЕР", "КУБ", "ЗАКРЫТЬ")
                fun canvasPoint(u: Float, v: Float, eye: Int): Pair<Float, Float>? {
                    val p = PalmMenuGeometry.palmPoint(hand, u, v) ?: return null
                    return Pair(
                        eye * eyeWidth + eyeWidth / 2f + (p.first - .5f) * contentW,
                        height / 2f + (p.second - .5f) * contentH
                    )
                }
                for (eye in 0..1) {
                    for (button in 0..5) {
                        val col = button % 2
                        val row = button / 2
                        val u0 = if (col == 0) .055f else .525f
                        val u1 = if (col == 0) .475f else .945f
                        val v0 = when (row) { 0 -> .055f; 1 -> .385f; else -> .715f }
                        val v1 = when (row) { 0 -> .335f; 1 -> .665f; else -> .945f }
                        val p1 = canvasPoint(u0, v0, eye) ?: continue
                        val p2 = canvasPoint(u1, v0, eye) ?: continue
                        val p3 = canvasPoint(u1, v1, eye) ?: continue
                        val p4 = canvasPoint(u0, v1, eye) ?: continue
                        drawGlassButton(canvas, p1, p2, p4, button, labels[button])
                    }
                }
            }
        }

    }
}
