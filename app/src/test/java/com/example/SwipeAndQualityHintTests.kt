package com.example

import com.example.data.StreamQualityScorer
import com.example.data.StreamUrlHints
import com.example.ui.SwipeChannelGesture
import com.example.ui.SwipeChannelGesture.Zone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeAndQualityHintTests {

    @Test
    fun swipeZones() {
        assertEquals(Zone.VOLUME, SwipeChannelGesture.zoneFor(50f, 1000f))
        assertEquals(Zone.CHANNEL, SwipeChannelGesture.zoneFor(500f, 1000f))
        assertEquals(Zone.BRIGHTNESS, SwipeChannelGesture.zoneFor(900f, 1000f))
    }

    @Test
    fun swipeUpIsNextDownIsPreviousSmallMovesIgnored() {
        assertEquals(1, SwipeChannelGesture.decide(-300f, 1000f, 150f))
        assertEquals(-1, SwipeChannelGesture.decide(300f, 1000f, 150f))
        assertEquals(0, SwipeChannelGesture.decide(-100f, 1000f, 150f))
        assertEquals(0, SwipeChannelGesture.decide(130f, 1000f, 150f))
    }

    @Test
    fun officialAndHdUrlsStartAhead() {
        val now = 1_000_000L
        val official = StreamQualityScorer.computeScore(null, "https://tv-trt1.medya.trt.com.tr/master.m3u8", now)
        val unknown = StreamQualityScorer.computeScore(null, "https://stream.example/a.m3u8", now)
        val low = StreamQualityScorer.computeScore(null, "https://stream.example/live/480/index.m3u8", now)
        assertTrue(official > unknown)
        assertTrue(unknown > low)
        assertTrue(StreamUrlHints.isOfficialHost("https://tv-trt1.medya.trt.com.tr/master.m3u8"))
        assertFalse(StreamUrlHints.isOfficialHost("https://example.com/trt.com.tr.m3u8"))
        assertTrue(StreamUrlHints.priorBoost("https://cdn.example/channel_1080/index.m3u8") > 0f)
        assertEquals(0f, StreamUrlHints.priorBoost("https://cdn.example/chd/index.m3u8"))
    }
}
