package com.mybrow.app.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp4RemuxerTimelineTest {

    @Test
    fun `stitches segment PTS resets smoothly without collapsing frame durations`() {
        val aligner = SegmentTimelineAligner(defaultDeltaUs = 33_333L)

        // Segment 1: raw PTS 0..3,000,000 us in 33,333 us steps
        aligner.beginSegment()
        val p1 = aligner.mapSamplePts(0L, 0L, 0L)
        val p2 = aligner.mapSamplePts(33_333L, 0L, 33_333L)
        val p3 = aligner.mapSamplePts(3_000_000L, 0L, 33_333L)
        aligner.finishSegment(3_000_000L)

        assertEquals(0L, p1)
        assertEquals(33_333L, p2)
        assertEquals(3_000_000L, p3)

        // Segment 2 resets raw PTS back to 0..3,000,000 us; aligner must advance smoothly
        aligner.beginSegment()
        val s2p1 = aligner.mapSamplePts(0L, 0L, 0L)
        val s2p2 = aligner.mapSamplePts(33_333L, 0L, 33_333L)
        aligner.finishSegment(3_000_000L)

        assertTrue("Expected segment 2 to continue after segment 1 (>= 3,033,333 us)", s2p1 >= 3_033_333L)
        assertEquals(s2p1 + 33_333L, s2p2)
    }

    @Test
    fun `normalizes large initial MPEG-TS PTS offsets to start at zero`() {
        val aligner = SegmentTimelineAligner(defaultDeltaUs = 40_000L)
        val highBase = 36_000_000_000L // 10 hours in microseconds

        aligner.beginSegment()
        val t0 = aligner.mapSamplePts(highBase, highBase, 0L)
        val t1 = aligner.mapSamplePts(highBase + 40_000L, highBase, 40_000L)
        aligner.finishSegment(40_000L)

        assertEquals(0L, t0)
        assertEquals(40_000L, t1)
    }
}
