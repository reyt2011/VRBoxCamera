package com.reyt.vrboxcamera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** Simple stereoscopic wireframe object, duplicated at the same virtual position for both eyes. */
class SpatialCubeOverlay(context: Context) : View(context) {
    var visibleCube = false
        set(value) { field = value; invalidate() }
    var centerXNorm = 0.5f
        set(value) { field = value; invalidate() }
    var centerYNorm = 0.5f
        set(value) { field = value; invalidate() }
    var cubeScale = 1f
        set(value) { field = value; invalidate() }
    var angle = 0f
        set(value) { field = value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF61E8FF.toInt()
        strokeWidth = 4f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!visibleCube || width <= 0 || height <= 0) return
        val eyeW = width / 2f
        val base = (height * 0.12f * cubeScale).coerceIn(18f, height * 0.35f)
        val a = angle
        val ca = cos(a); val sa = sin(a)
        val cb = cos(a * 0.72f); val sb = sin(a * 0.72f)
        val vertices = ArrayList<Pair<Float, Float>>(8)
        for (z in 0..1) for (y in 0..1) for (x in 0..1) {
            val px = (x - .5f) * 2f
            val py = (y - .5f) * 2f
            val pz = (z - .5f) * 2f
            val rx = px * ca - pz * sa
            val rz = px * sa + pz * ca
            val ry = py * cb - rz * sb
            val depth = 3.2f + (py * sb + rz * cb)
            val perspective = 3.2f / depth.coerceAtLeast(1.2f)
            vertices += Pair(rx * base * perspective, ry * base * perspective)
        }
        val edges = arrayOf(
            intArrayOf(0,1), intArrayOf(0,2), intArrayOf(0,4),
            intArrayOf(1,3), intArrayOf(1,5), intArrayOf(2,3),
            intArrayOf(2,6), intArrayOf(3,7), intArrayOf(4,5),
            intArrayOf(4,6), intArrayOf(5,7), intArrayOf(6,7)
        )
        for (eye in 0..1) {
            val cx = eye * eyeW + centerXNorm * eyeW
            val cy = centerYNorm * height
            // A tiny opposite parallax offset gives each eye a distinct stereo view.
            val eyeOffset = if (eye == 0) -width * .0035f else width * .0035f
            edges.forEach { edge ->
                val p1 = vertices[edge[0]]; val p2 = vertices[edge[1]]
                canvas.drawLine(cx + p1.first + eyeOffset, cy + p1.second,
                    cx + p2.first + eyeOffset, cy + p2.second, paint)
            }
        }
    }
}
