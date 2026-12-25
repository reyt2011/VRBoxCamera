package com.reyt.vrboxcamera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.sqrt

/** Stereo note window controlled by one- and two-hand gestures. */
class NoteOverlay(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("vr_note", Context.MODE_PRIVATE)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4F7FF.toInt() }
    private val muted = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9EACC2.toInt() }
    private val keys = listOf("1 2 3 4 5 6 7 8 9 0", "Й Ц У К Е Н Г Ш Щ З Х", "Ф Ы В А П Р О Л Д Ж Э", "Я Ч С М И Т Ь Б Ю", "⌫ ПРОБЕЛ ↵").map { it.split(" ") }
    private var noteText = prefs.getString("text", "") ?: ""
    private var displayLines = noteText.split("\n").take(7).map { it.take(42) }
    private var keyboardVisible = true
    var visible = false
        set(v) { field = v; invalidate() }

    private var x = 0.20f
    private var y = 0.12f
    private var scale = 1f
    private var dragPoint: Pair<Float, Float>? = null
    private var pinchLatched = false
    private var lastKeyAt = 0L
    private var pinchStableFrames = 0
    private var fistStableFrames = 0
    private var twoFistStableFrames = 0
    private var resizeStartDistance = 0f
    private var resizeStartScale = 1f
    private var resizeStartCenter: Pair<Float, Float>? = null

    private fun distance(a: Pair<Float, Float>, b: Pair<Float, Float>): Float {
        val dx = a.first - b.first
        val dy = a.second - b.second
        return sqrt(dx * dx + dy * dy)
    }

    private fun isFist(hand: TrackedHand): Boolean = hand.gesture == "Closed_Fist" && hand.gestureScore >= 0.72f

    private fun isPinch(hand: List<Pair<Float, Float>>): Boolean {
        return distance(hand[4], hand[8]) / distance(hand[0], hand[9]).coerceAtLeast(.03f) < .22f
    }

    fun updateHands(hands: List<TrackedHand>) {
        if (!visible) return
        val valid = hands.filter { it.landmarks.size >= 21 }
        processHands(valid)
    }

    private fun noteWidth() = .72f * scale
    private fun noteHeight() = .72f * scale

    private fun clampPosition() {
        x = x.coerceIn(.01f, (1f - noteWidth() - .09f).coerceAtLeast(.01f))
        y = y.coerceIn(.01f, (1f - noteHeight()).coerceAtLeast(.01f))
    }

    private fun processHands(hands: List<TrackedHand>) {
        val now = android.os.SystemClock.elapsedRealtime()
        val fists = hands.filter { isFist(it) }

        // Require the classifier to agree for consecutive frames before grabbing/resizing.
        if (fists.size >= 2) {
            twoFistStableFrames++
            fistStableFrames = 0
            if (twoFistStableFrames < 2) return
            val left = fists.minBy { it.landmarks[8].first }.landmarks[8]
            val right = fists.maxBy { it.landmarks[8].first }.landmarks[8]
            val currentDistance = distance(left, right).coerceAtLeast(.04f)
            val center = Pair((left.first + right.first) / 2f, (left.second + right.second) / 2f)
            if (resizeStartDistance <= 0f) {
                resizeStartDistance = currentDistance
                resizeStartScale = scale
                resizeStartCenter = center
            } else {
                val oldCenter = resizeStartCenter ?: center
                val nextScale = (resizeStartScale * currentDistance / resizeStartDistance).coerceIn(.55f, 1.65f)
                val centerDeltaX = center.first - oldCenter.first
                val centerDeltaY = center.second - oldCenter.second
                val oldW = noteWidth()
                val oldH = noteHeight()
                scale = nextScale
                x += centerDeltaX - (noteWidth() - oldW) / 2f
                y += centerDeltaY - (noteHeight() - oldH) / 2f
                clampPosition()
                invalidate()
            }
            dragPoint = null
            pinchLatched = false
            pinchStableFrames = 0
            return
        } else {
            twoFistStableFrames = 0
            resizeStartDistance = 0f
            resizeStartCenter = null
        }

        // One fist grabs the note anywhere, including outside its visible bounds.
        val fist = fists.firstOrNull()
        if (fist != null) {
            fistStableFrames++
            if (fistStableFrames < 2) return
            val point = fist.landmarks[8]
            val old = dragPoint
            if (old != null) {
                x += point.first - old.first
                y += point.second - old.second
                clampPosition()
                invalidate()
            }
            dragPoint = point
            pinchLatched = false
            pinchStableFrames = 0
            return
        }
        fistStableFrames = 0
        dragPoint = null

        // Pinch is reserved for the keyboard and the separate floating close button.
        val hand = hands.firstOrNull { isPinch(it.landmarks) }
        if (hand == null) {
            pinchLatched = false
            pinchStableFrames = 0
            return
        }
        pinchStableFrames++
        if (pinchStableFrames < 3) return
        val point = hand.landmarks[8]
        val closeLeft = x + noteWidth() + .012f
        val closeRight = closeLeft + .075f
        val closeTop = y
        val closeBottom = y + .075f
        if (point.first in closeLeft..closeRight && point.second in closeTop..closeBottom) {
            if (!pinchLatched && now - lastKeyAt > 250L) {
                visible = false
                pinchLatched = true
                lastKeyAt = now
            }
            return
        }
        if (pinchLatched || now - lastKeyAt < 280L) return
        val toggleLeft = x + noteWidth() * .78f
        val toggleRight = x + noteWidth() * .96f
        val toggleTop = y + .012f * scale
        val toggleBottom = y + .085f * scale
        if (point.first in toggleLeft..toggleRight && point.second in toggleTop..toggleBottom) {
            keyboardVisible = !keyboardVisible
            lastKeyAt = now
            pinchLatched = true
            invalidate()
            return
        }
        if (!keyboardVisible) return
        val key = keyAt(point.first, point.second)
        if (key != null) {
            when (key) {
                "⌫" -> if (noteText.isNotEmpty()) noteText = noteText.dropLast(1)
                "ПРОБЕЛ" -> noteText += " "
                "↵" -> noteText += "\n"
                else -> noteText += key
            }
            displayLines = noteText.split("\n").take(7).map { it.take(42) }
            invalidate()
            prefs.edit().putString("text", noteText).apply()
            lastKeyAt = now
            pinchLatched = true
        }
    }

    private fun keyAt(px: Float, py: Float): String? {
        val left = x + .035f * scale
        val top = y + .40f * scale
        val w = .64f * scale
        val h = .27f * scale
        if (px !in left..(left + w) || py !in top..(top + h)) return null
        val row = ((py - top) / (h / keys.size)).toInt().coerceIn(0, keys.lastIndex)
        val rowKeys = keys[row]
        val col = ((px - left) / w * rowKeys.size).toInt().coerceIn(0, rowKeys.lastIndex)
        return rowKeys[col]
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!visible || width <= 0 || height <= 0) return
        val eyeW = width / 2f
        val nw = noteWidth()
        val nh = noteHeight()
        for (eye in 0..1) {
            val l = eye * eyeW + x * eyeW
            val t = y * height
            val panelW = eyeW * nw
            val panelH = height * nh
            bg.color = 0xA0182232.toInt()
            canvas.drawRoundRect(l, t, l + panelW, t + panelH, 22f, 22f, bg)
            bg.color = 0xB326364C.toInt()
            canvas.drawRoundRect(l, t, l + panelW, t + height * .09f * scale, 18f, 18f, bg)

            // Separate floating close button, outside the note panel.
            val closeCx = l + panelW + eyeW * .049f
            val closeCy = t + height * .0375f * scale
            bg.color = 0xFFE04B59.toInt()
            canvas.drawCircle(closeCx, closeCy, height * .035f * scale, bg)
            text.color = 0xFFFFFFFF.toInt()
            text.textSize = height * .045f * scale
            canvas.drawText("×", closeCx - text.measureText("×") / 2f, closeCy + height * .016f * scale, text)

            text.color = 0xFFF4F7FF.toInt()
            text.textSize = height * .035f * scale
            canvas.drawText("📝 ЗАМЕТКА", l + 18f * scale, t + height * .06f * scale, text)
            bg.color = 0xB33B5876.toInt()
            val kbLeft = l + panelW * .78f
            val kbTop = t + height * .012f * scale
            val kbRight = l + panelW * .96f
            val kbBottom = t + height * .085f * scale
            canvas.drawRoundRect(kbLeft, kbTop, kbRight, kbBottom, 10f, 10f, bg)
            text.textSize = height * .026f * scale
            val kbLabel = if (keyboardVisible) "⌨ ВЫКЛ" else "⌨ ВКЛ"
            canvas.drawText(kbLabel, (kbLeft + kbRight) / 2f - text.measureText(kbLabel) / 2f,
                kbTop + (kbBottom - kbTop) * .68f, text)
            text.textSize = height * .027f * scale
            displayLines.forEachIndexed { i, line ->
                canvas.drawText(line.take(42), l + 18f * scale, t + height * (.15f + i * .045f) * scale, text)
            }

            val keyTop = t + height * .40f * scale
            val keyW = eyeW * .64f * scale
            if (keyboardVisible) keys.forEachIndexed { ri, row ->
                val rowKeys = row
                val kw = keyW / rowKeys.size
                rowKeys.forEachIndexed { ci, key ->
                    val kl = l + eyeW * .035f * scale + ci * kw
                    val kt = keyTop + ri * height * .054f * scale
                    bg.color = 0xB335465E.toInt()
                    canvas.drawRoundRect(kl, kt, kl + kw - 4f * scale, kt + height * .045f * scale, 7f, 7f, bg)
                    muted.textSize = height * .018f * scale
                    canvas.drawText(key, kl + kw / 2f - muted.measureText(key) / 2f, kt + height * .030f * scale, muted)
                }
            }
            muted.textSize = height * .018f * scale
            canvas.drawText(if (keyboardVisible) "КУЛАК — ПЕРЕМЕЩЕНИЕ • 2 КУЛАКА — РАЗМЕР" else "КЛАВИАТУРА СКРЫТА • НАЖМИ ⌨ ДЛЯ ВВОДА", l + 18f * scale, t + panelH - 12f * scale, muted)
        }
    }
}
