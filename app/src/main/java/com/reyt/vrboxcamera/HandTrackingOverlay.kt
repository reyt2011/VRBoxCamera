package com.reyt.vrboxcamera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Draws the detected 21-point hand skeleton over both duplicated VR eye images. */
class HandTrackingOverlay(context: Context) : View(context) {
    @Volatile private var hands: List<List<Pair<Float, Float>>> = emptyList()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF35F2A0.toInt()
        strokeWidth = 3.5f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD84D.toInt()
        style = Paint.Style.FILL
    }
    var menuVisible = false
        set(value) { field = value; invalidate() }
    var torchEnabled = false
        set(value) { field = value; invalidate() }
    var cursor: Pair<Float, Float>? = null
        set(value) { field = value; invalidate() }
    var pinching = false
        set(value) { field = value; invalidate() }
    private val menuPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun toEyePoint(point: Pair<Float, Float>): Pair<Float, Float> {
        val eyeWidth = (width / 2f).coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val targetAspect = eyeWidth / h
        val sourceAspect = 16f / 9f
        val fitX = if (targetAspect > sourceAspect) sourceAspect / targetAspect else 1f
        val fitY = if (targetAspect > sourceAspect) 1f else targetAspect / sourceAspect
        return Pair(0.5f + (point.first - 0.5f) * fitX, 0.5f + (point.second - 0.5f) * fitY)
    }
    fun menuHit(point: Pair<Float, Float>): Int {
        val x = point.first
        if (x in 0.72f..0.95f && point.second in 0.08f..0.24f) return 2
        if (point.second !in 0.72f..0.90f) return -1
        return when (x) {
            in 0.10f..0.48f -> 0
            in 0.52f..0.90f -> 1
            else -> -1
        }
    }
    private val bones = arrayOf(
        intArrayOf(0,1,2,3,4), intArrayOf(0,5,6,7,8),
        intArrayOf(5,9,10,11,12), intArrayOf(9,13,14,15,16),
        intArrayOf(13,17,18,19,20), intArrayOf(0,17)
    )

    fun updateHands(value: List<List<Pair<Float, Float>>>) {
        hands = value
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val eyeWidth = width / 2f
        if (eyeWidth <= 0f || height <= 0) return
        // CameraX analysis targets 16:9. Match StereoPreviewView's contain/letterbox layout.
        val sourceAspect = 16f / 9f
        val targetAspect = eyeWidth / height.toFloat()
        val fitX = if (targetAspect > sourceAspect) sourceAspect / targetAspect else 1f
        val fitY = if (targetAspect > sourceAspect) 1f else targetAspect / sourceAspect
        val contentW = eyeWidth * fitX
        val contentH = height * fitY

        for (hand in hands) {
            if (hand.size < 21) continue
            for (bone in bones) {
                for (i in 0 until bone.size - 1) {
                    val a = hand[bone[i]]
                    val b = hand[bone[i + 1]]
                    for (eye in 0..1) {
                        val ax = eye * eyeWidth + contentW / 2f + (a.first - 0.5f) * contentW
                        val ay = height / 2f + (a.second - 0.5f) * contentH
                        val bx = eye * eyeWidth + contentW / 2f + (b.first - 0.5f) * contentW
                        val by = height / 2f + (b.second - 0.5f) * contentH
                        canvas.drawLine(ax, ay, bx, by, linePaint)
                    }
                }
            }
            for (point in hand) {
                for (eye in 0..1) {
                    val x = eye * eyeWidth + contentW / 2f + (point.first - 0.5f) * contentW
                    val y = height / 2f + (point.second - 0.5f) * contentH
                    canvas.drawCircle(x, y, 5f, pointPaint)
                }
            }
        }

        if (menuVisible) {
            val p = menuPaint
            val c = cursor
            val hit = c?.let { menuHit(it) } ?: -1
            for (eye in 0..1) {
                val offset = eye * eyeWidth
                for (button in 0..1) {
                    val left = offset + eyeWidth * (if (button == 0) 0.10f else 0.52f)
                    val right = offset + eyeWidth * (if (button == 0) 0.48f else 0.90f)
                    val top = height * 0.72f
                    val bottom = height * 0.90f
                    p.style = Paint.Style.FILL
                    p.color = if (hit == button) 0xFF247C67.toInt() else 0xE6223042.toInt()
                    canvas.drawRoundRect(left, top, right, bottom, height * 0.025f, height * 0.025f, p)
                    p.color = 0xFFFFFFFF.toInt()
                    p.textAlign = Paint.Align.CENTER
                    p.textSize = minOf(eyeWidth * 0.046f, height * 0.055f)
                    p.isFakeBoldText = true
                    val label = if (button == 0) "СТОП" else if (torchEnabled) "ФОНАРЬ ВКЛ" else "ФОНАРЬ ВЫКЛ"
                    canvas.drawText(label, (left + right) / 2f, (top + bottom) / 2f - (p.ascent() + p.descent()) / 2f, p)
                }
                val closeLeft = offset + eyeWidth * 0.72f
                val closeRight = offset + eyeWidth * 0.95f
                val closeTop = height * 0.08f
                val closeBottom = height * 0.24f
                p.style = Paint.Style.FILL
                p.color = if (hit == 2) 0xFF247C67.toInt() else 0xE6223042.toInt()
                canvas.drawRoundRect(closeLeft, closeTop, closeRight, closeBottom, height * 0.025f, height * 0.025f, p)
                p.color = 0xFFFFFFFF.toInt()
                p.textAlign = Paint.Align.CENTER
                p.textSize = minOf(eyeWidth * 0.035f, height * 0.045f)
                canvas.drawText("ЗАКРЫТЬ", (closeLeft + closeRight) / 2f, (closeTop + closeBottom) / 2f - (p.ascent() + p.descent()) / 2f, p)
                if (c != null) {
                    val x = offset + c.first * eyeWidth
                    val y = c.second * height
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 3f
                    p.color = if (pinching) 0xFFFFD84D.toInt() else 0xFFFFFFFF.toInt()
                    canvas.drawCircle(x, y, height * 0.018f, p)
                    p.style = Paint.Style.FILL
                    canvas.drawCircle(x, y, height * 0.005f, p)
                }
            }
        }
    }
}
