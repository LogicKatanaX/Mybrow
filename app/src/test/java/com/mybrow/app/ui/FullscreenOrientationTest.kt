package com.mybrow.app.ui

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FullscreenOrientationTest {

    @Test
    fun `manual fullscreen rotate alternates landscape and portrait without bypassing auto-rotate`() {
        val toLandscape = nextManualFullscreenOrientation(isCurrentlyLandscape = false)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE, toLandscape)
        assertNotEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR, toLandscape)

        val toPortrait = nextManualFullscreenOrientation(isCurrentlyLandscape = true)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT, toPortrait)
        assertNotEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR, toPortrait)
    }
}
