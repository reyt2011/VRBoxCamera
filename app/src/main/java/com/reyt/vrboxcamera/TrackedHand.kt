package com.reyt.vrboxcamera

/** One detected hand plus MediaPipe's gesture-classifier result. */
data class TrackedHand(
    val landmarks: List<Pair<Float, Float>>,
    val gesture: String,
    val gestureScore: Float
)
