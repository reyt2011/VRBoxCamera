package com.reyt.vrboxcamera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Draws the detected 21-point hand skeleton over both duplicated VR eye images. */
class HandTrackingOverlay(context: Context) : View(context) {
    init {
        // Draw the live hand skeleton and gesture cursor above the note/browser surfaces.
        elevation = 12f * resources.displayMetrics.density
    }
    @Volatile private var hands: List<TrackedHand> = emptyList()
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

    // The preview is letterboxed to 16:9 inside each eye. Keep the menu inside
    // that actual image area rather than positioning it in the black bars.
    private fun menuBounds(): FloatArray {
        val eyeWidth = (width / 2f).coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val targetAspect = eyeWidth / h
        val sourceAspect = 16f / 9f
        val fitY = if (targetAspect > sourceAspect) 1f else targetAspect / sourceAspect
        val top = 0.5f + fitY * 0.14f
        val bottom = 0.5f + fitY * 0.46f
        return floatArrayOf(0.035f, 0.18f, 0.195f, 0.34f, 0.355f, 0.50f, 0.515f, 0.66f, 0.675f, 0.82f, 0.835f, 0.98f, top, bottom)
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

    fun menuHit(point: Pair<Float, Float>): Int {
        val b = menuBounds()
        if (point.second !in b[12]..b[13]) return -1
        for (button in 0..5) {
            if (point.first in b[button * 2]..b[button * 2 + 1]) return button
        }
        return -1
    }

    private val bones = arrayOf(
        intArrayOf(0,1,2,3,4), intArrayOf(0,5,6,7,8),
        intArrayOf(5,9,10,11,12), intArrayOf(9,13,14,15,16),
        intArrayOf(13,17,18,19,20), intArrayOf(0,17)
    )

    fun updateHands(value: List<TrackedHand>) {
        hands = value
        postInvalidateOnAnimation()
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
            val hand = tracked.landmarks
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

        if (!menuVisible && cursor != null) {
            val p = menuPaint
            val c = cursor!!
            for (eye in 0..1) {
                val cx = eye * eyeWidth + c.first * eyeWidth
                val cy = c.second * height
                p.style = Paint.Style.STROKE
                p.strokeWidth = 3f
                p.color = if (pinching) 0xFFFFD84D.toInt() else 0xFFFFFFFF.toInt()
                canvas.drawCircle(cx, cy, height * 0.018f, p)
                p.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, height * 0.005f, p)
            }
        }

        if (menuVisible) {
            val p = menuPaint
            val c = cursor
            val b = menuBounds()
            val hit = c?.let { menuHit(it) } ?: -1
            val labels = listOf("■ СТОП", if (torchEnabled) "🔦 ВКЛ" else "🔦 ВЫКЛ", "📝 ЗАМЕТКА", "🌐 БРАУЗЕР", "🧊 КУБ", "✕")
            for (eye in 0..1) {
                val offset = eye * eyeWidth
                for (button in 0..5) {
                    val left = offset + eyeWidth * b[button * 2]
                    val right = offset + eyeWidth * b[button * 2 + 1]
                    val top = height * b[12]
                    val bottom = height * b[13]
                    p.style = Paint.Style.FILL
                    p.color = if (hit == button) 0xFF247C67.toInt() else 0xE6223042.toInt()
                    canvas.drawRoundRect(left, top, right, bottom, height * 0.018f, height * 0.018f, p)
                    p.color = 0xFFFFFFFF.toInt()
                    p.textAlign = Paint.Align.CENTER
                    p.textSize = minOf(eyeWidth * 0.020f, height * 0.024f)
                    p.isFakeBoldText = true
                    canvas.drawText(labels[button], (left + right) / 2f, (top + bottom) / 2f - (p.ascent() + p.descent()) / 2f, p)
                }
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
