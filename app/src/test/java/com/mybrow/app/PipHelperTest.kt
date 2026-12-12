package com.mybrow.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PipHelperTest {

    @Test
    fun `clamps pip aspect ratios cleanly within Android OS bounds`() {
        assertEquals(16 to 9, clampPipAspectRatio(0, 0))
        assertEquals(16 to 9, clampPipAspectRatio(-10, 1080))

        val (w16, h9) = clampPipAspectRatio(1920, 1080)
        val r169 = w16.toDouble() / h9.toDouble()
        assertTrue(r169 in (1.0 / 2.39)..2.39)

        val (w9, h16) = clampPipAspectRatio(1080, 1920)
        val r916 = w9.toDouble() / h16.toDouble()
        assertTrue(r916 in (1.0 / 2.39)..2.39)

        assertEquals(239 to 100, clampPipAspectRatio(4000, 500))
        assertEquals(100 to 239, clampPipAspectRatio(200, 4000))
    }
}
