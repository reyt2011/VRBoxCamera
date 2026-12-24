package com.reyt.vrboxcamera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.abs
import kotlin.math.sqrt

/** Stereo note window with a virtual keyboard. Both hands are required for all gestures. */
class NoteOverlay(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("vr_note", Context.MODE_PRIVATE)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4F7FF.toInt(); textSize = 25f }
    private val muted = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9EACC2.toInt(); textSize = 17f }
    private val keys = listOf("1 2 3 4 5 6 7 8 9 0", "Й Ц У К Е Н Г Ш Щ З Х", "Ф Ы В А П Р О Л Д Ж Э", "Я Ч С М И Т Ь Б Ю", "⌫   ПРОБЕЛ   ↵")
    private var noteText = prefs.getString("text", "") ?: ""
    var visible = false
        set(v) { field = v; invalidate() }
    private var x = 0.20f
    private var y = 0.12f
    private var dragMid: Pair<Float, Float>? = null
    private var keyLatched = false
    private var lastKeyAt = 0L
    private var lastHands: List<List<Pair<Float, Float>>> = emptyList()

    fun updateHands(hands: List<List<Pair<Float, Float>>>) {
        lastHands = hands.filter { it.size >= 21 }
        if (visible && lastHands.size >= 2) processHands(lastHands)
        postInvalidateOnAnimation()
    }

    private fun pinch(h: List<Pair<Float, Float>>): Boolean {
        fun d(a:Int,b:Int):Float { val dx=h[a].first-h[b].first; val dy=h[a].second-h[b].second; return sqrt(dx*dx+dy*dy) }
        return d(4,8) / d(0,9).coerceAtLeast(.025f) < .30f
    }

    private fun processHands(hands: List<List<Pair<Float, Float>>>) {
        // Either hand can drag the note, close it, or press a key on its own.
        val now = android.os.SystemClock.elapsedRealtime()
        val activeHand = hands.sortedBy { it[9].first }.firstOrNull { pinch(it) }
        if (activeHand == null) {
            dragMid = null
            keyLatched = false
            return
        }
        val target = activeHand[8]
        // Large close target in the note header's upper-right corner.
        val closeLeft = x + .59f
        val closeRight = x + .72f
        val closeTop = y
        val closeBottom = y + .12f
        if (target.first in closeLeft..closeRight && target.second in closeTop..closeBottom) {
            if (!keyLatched && now - lastKeyAt > 250L) {
                visible = false
                keyLatched = true
                lastKeyAt = now
            }
            dragMid = null
            return
        }
        // Pinching in the header moves the note with just that hand.
        if (target.first in x..(x + .72f) && target.second in y..(y + .14f)) {
            val old = dragMid
            if (old != null) {
                x = (x + target.first - old.first).coerceIn(.02f, .72f)
                y = (y + target.second - old.second).coerceIn(.02f, .55f)
            }
            dragMid = target
            keyLatched = false
            return
        }
        dragMid = null
        if (!keyLatched && now - lastKeyAt > 320L) {
            val key = keyAt(target.first, target.second)
            if (key != null) {
                when (key) {
                    "⌫" -> if (noteText.isNotEmpty()) noteText = noteText.dropLast(1)
                    "ПРОБЕЛ" -> noteText += " "
                    "↵" -> noteText += "\n"
                    else -> noteText += key
                }
                prefs.edit().putString("text", noteText).apply()
                lastKeyAt = now
                keyLatched = true
            }
        }
    }

    private fun keyAt(px: Float, py: Float): String? {
        val left=x+.035f; val top=y+.40f
        val w=.64f; val h=.27f
        if (px !in left..(left+w) || py !in top..(top+h)) return null
        val row=((py-top)/ (h/keys.size)).toInt().coerceIn(0,keys.lastIndex)
        val rowKeys=keys[row].split(" ").filter { it.isNotBlank() }
        val col=((px-left)/w*rowKeys.size).toInt().coerceIn(0,rowKeys.lastIndex)
        return rowKeys[col]
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!visible || width<=0 || height<=0) return
        val eyeW=width/2f
        for (eye in 0..1) {
            val ox=eye*eyeW
            val l=ox+x*eyeW; val t=y*height
            bg.color=0xF0182232.toInt()
            canvas.drawRoundRect(l,t,l+eyeW*.72f,t+height*.72f,22f,22f,bg)
            bg.color=0xFF26364C.toInt()
            canvas.drawRoundRect(l,t,l+eyeW*.72f,t+height*.09f,18f,18f,bg)
            text.textSize=height*.035f
            canvas.drawText("📝 ЗАМЕТКА                 ✕",l+18f,t+height*.06f,text)
            text.textSize=height*.027f
            val lines=noteText.split("\n").take(7)
            lines.forEachIndexed { i,line -> canvas.drawText(line.take(42),l+18f,t+height*(.15f+i*.045f),text) }
            val keyTop=t+height*.40f
            val keyW=eyeW*.64f
            keys.forEachIndexed { ri,row ->
                val rowKeys=row.split(" ").filter { it.isNotBlank() }
                val kw=keyW/rowKeys.size
                rowKeys.forEachIndexed { ci,k ->
                    val kl=l+eyeW*.035f+ci*kw; val kt=keyTop+ri*height*.054f
                    bg.color=0xFF35465E.toInt()
                    canvas.drawRoundRect(kl,kt,kl+kw-4f,kt+height*.045f,7f,7f,bg)
                    muted.textSize=height*.018f
                    canvas.drawText(k,kl+kw/2f-muted.measureText(k)/2f,kt+height*.030f,muted)
                }
            }
            muted.textSize=height*.018f
            canvas.drawText("ЛЮБАЯ РУКА: НАВЕСТИ И СЖАТЬ ПАЛЬЦЫ",l+18f,t+height*.69f,muted)
        }
    }
}
