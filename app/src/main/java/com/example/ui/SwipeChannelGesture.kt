package com.example.ui

/**
 * Phone/tablet player gestures. The screen is split into three vertical zones:
 * left edge = volume, right edge = brightness, wide middle = channel zapping
 * (finger up -> next channel, finger down -> previous channel), like TikTok/Reels.
 */
object SwipeChannelGesture {

    enum class Zone { VOLUME, CHANNEL, BRIGHTNESS }

    /** Width share of each edge zone; everything between is the channel zone. */
    const val EDGE_FRACTION = 0.25f

    fun zoneFor(x: Float, width: Float): Zone {
        if (width <= 0f) return Zone.CHANNEL
        val f = x / width
        return when {
            f < EDGE_FRACTION -> Zone.VOLUME
            f > 1f - EDGE_FRACTION -> Zone.BRIGHTNESS
            else -> Zone.CHANNEL
        }
    }

    /**
     * Decides the zap direction once the finger is lifted.
     * @param totalDy accumulated vertical drag in px (negative = finger moved up)
     * @param height player height in px
     * @param minPx minimum travel in px regardless of screen size (about 56dp)
     * @return +1 next channel, -1 previous channel, 0 nothing
     */
    fun decide(totalDy: Float, height: Float, minPx: Float): Int {
        val threshold = maxOf(minPx, height * 0.12f)
        return when {
            totalDy <= -threshold -> 1
            totalDy >= threshold -> -1
            else -> 0
        }
    }
}
