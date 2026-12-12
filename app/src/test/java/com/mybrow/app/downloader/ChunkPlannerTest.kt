package com.mybrow.app.downloader

import org.junit.Assert.assertEquals
import org.junit.Test

class ChunkPlannerTest {

    @Test
    fun `splits large range-supported file into requested thread chunks seamlessly`() {
        val total = 10L * 1024L * 1024L // 10 MB
        val ranges = ChunkPlanner.planRanges(totalBytes = total, requestedThreads = 4, supportsRange = true)

        assertEquals(4, ranges.size)
        assertEquals(0L, ranges.first().startByte)
        assertEquals(total - 1L, ranges.last().endByte)
        for (i in 0 until ranges.lastIndex) {
            assertEquals(ranges[i].endByte + 1L, ranges[i + 1].startByte)
        }
    }

    @Test
    fun `falls back to single stream when range unsupported or file small`() {
        val noRange = ChunkPlanner.planRanges(totalBytes = 5_000_000L, requestedThreads = 8, supportsRange = false)
        assertEquals(1, noRange.size)
        assertEquals(0L, noRange[0].startByte)
        assertEquals(4_999_999L, noRange[0].endByte)

        val small = ChunkPlanner.planRanges(totalBytes = 100_000L, requestedThreads = 4, supportsRange = true)
        assertEquals(1, small.size)
    }
}
