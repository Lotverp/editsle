package com.slereader.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WindowMetricsTest {

    @Test
    fun scales_window_proportionally_for_1080p_screen() {
        val m = computeInitialWindowMetrics(usableWidth = 1920, usableHeight = 1026)
        assertEquals(1280, m.widthDp)
        assertEquals(820, m.heightDp)
        assertTrue(m.widthDp < 1920)
        assertTrue(m.heightDp < 1026)
    }

    @Test
    fun fits_inside_1366x768_laptop_screen_without_overflow() {
        val m = computeInitialWindowMetrics(usableWidth = 1366, usableHeight = 720)
        assertTrue(m.widthDp in 980..1342, "widthDp=${m.widthDp}")
        assertTrue(m.heightDp in 576..696, "heightDp=${m.heightDp}")
    }

    @Test
    fun fits_inside_small_or_high_scale_screen_without_overflow() {
        val m = computeInitialWindowMetrics(usableWidth = 800, usableHeight = 560)
        assertTrue(m.widthDp <= 800 - 24, "widthDp=${m.widthDp}")
        assertTrue(m.heightDp <= 560 - 24, "heightDp=${m.heightDp}")
        assertTrue(m.minWidthDp <= m.widthDp)
        assertTrue(m.minHeightDp <= m.heightDp)
    }

    @Test
    fun caps_window_size_on_4k_display() {
        val m = computeInitialWindowMetrics(usableWidth = 3840, usableHeight = 2100)
        assertEquals(1280, m.widthDp)
        assertEquals(820, m.heightDp)
    }
}
