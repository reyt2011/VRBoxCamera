package com.reyt.vrboxcamera

import kotlin.math.sqrt

/** One MediaPipe hand. Coordinates are normalized to the analyzed camera frame. */
data class TrackedHand(
    val landmarks: List<Pair<Float, Float>>,
    val gesture: String,
    val gestureScore: Float,
    /** Physical handedness after correcting MediaPipe's mirrored-input convention. */
    val handedness: String = "UNKNOWN",
    val handednessScore: Float = 0f,
    /** MediaPipe image-space relative depth; not an absolute cross-hand depth measurement. */
    val depths: List<Float> = emptyList(),
    val validLandmarks: List<Boolean> = landmarks.map { it.first.isFinite() && it.second.isFinite() }
) {
    val isFullyReliable: Boolean
        get() = landmarks.size >= 21 && validLandmarks.size >= 21 &&
            (0 until 21).all { validLandmarks[it] && landmarks[it].first.isFinite() && landmarks[it].second.isFinite() }

    fun hasReliable(vararg indices: Int): Boolean =
        indices.all { it in landmarks.indices && it in validLandmarks.indices && validLandmarks[it] &&
            landmarks[it].first.isFinite() && landmarks[it].second.isFinite() }

    fun distance(a: Int, b: Int): Float {
        if (!hasReliable(a, b)) return Float.NaN
        val dx = landmarks[a].first - landmarks[b].first
        val dy = landmarks[a].second - landmarks[b].second
        return sqrt(dx * dx + dy * dy)
    }
}

/**
 * Palm-local 2D coordinates. The menu is projected onto the visible palm and follows
 * its position and rotation. A monocular RGB camera cannot prove real 3D surface contact;
 * this geometry provides a conservative image-space contact test only.
 */
object PalmMenuGeometry {
    private data class Basis(
        val origin: Pair<Float, Float>,
        val axisX: Pair<Float, Float>,
        val axisY: Pair<Float, Float>,
        val width: Float,
        val height: Float
    )

    private fun basis(hand: TrackedHand): Basis? {
        if (!hand.isFullyReliable || hand.handedness != "LEFT" || !hand.hasReliable(0, 5, 9, 17)) return null
        val p0 = hand.landmarks[0]
        val p5 = hand.landmarks[5]
        val p9 = hand.landmarks[9]
        val p17 = hand.landmarks[17]
        val dx = p5.first - p17.first
        val dy = p5.second - p17.second
        val width = sqrt(dx * dx + dy * dy)
        if (!width.isFinite() || width < .018f) return null
        val ux = dx / width
        val uy = dy / width
        val vx0 = p9.first - p0.first
        val vy0 = p9.second - p0.second
        val projection = vx0 * ux + vy0 * uy
        val vx = vx0 - projection * ux
        val vy = vy0 - projection * uy
        val height = sqrt(vx * vx + vy * vy)
        if (!height.isFinite() || height < .012f) return null
        return Basis(p17, Pair(ux, uy), Pair(vx / height, vy / height), width, height)
    }

    fun palmPoint(hand: TrackedHand, u: Float, v: Float): Pair<Float, Float>? {
        val b = basis(hand) ?: return null
        return Pair(
            b.origin.first + b.axisX.first * b.width * u + b.axisY.first * b.height * v,
            b.origin.second + b.axisX.second * b.width * u + b.axisY.second * b.height * v
        )
    }

    fun localPoint(hand: TrackedHand, point: Pair<Float, Float>): Pair<Float, Float>? {
        val b = basis(hand) ?: return null
        if (!point.first.isFinite() || !point.second.isFinite()) return null
        val dx = point.first - b.origin.first
        val dy = point.second - b.origin.second
        return Pair(
            (dx * b.axisX.first + dy * b.axisX.second) / b.width,
            (dx * b.axisY.first + dy * b.axisY.second) / b.height
        )
    }

    /** Two columns × three rows, kept inside the palm outline. */
    fun buttonAt(hand: TrackedHand, fingertip: Pair<Float, Float>): Int {
        val local = localPoint(hand, fingertip) ?: return -1
        val u = local.first
        val v = local.second
        if (u !in .055f.. .945f || v !in .055f.. .945f) return -1
        val col = when {
            u in .055f.. .475f -> 0
            u in .525f.. .945f -> 1
            else -> return -1
        }
        val row = when {
            v in .055f.. .335f -> 0
            v in .385f.. .665f -> 1
            v in .715f.. .945f -> 2
            else -> return -1
        }
        return row * 2 + col
    }
}
