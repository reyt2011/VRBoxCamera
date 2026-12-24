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
    }
}
