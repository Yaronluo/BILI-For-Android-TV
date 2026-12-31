package com.bili.tv.ui

import com.bili.tv.data.TvUiScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvUiScaleTest {
    @Test
    fun `television mode retains original density and layout even in small windows`() {
        for ((width, height) in listOf(640f to 360f, 960f to 540f, 1280f to 720f, 1920f to 1080f)) {
            for (preference in TvUiScale.entries) {
                assertFalse(useCompactUi(width, height, television = true))
                assertEquals(
                    tvUiDensityScale(width, height, preference),
                    appUiDensityScale(width, height, preference, television = true),
                    0f,
                )
            }
        }
    }

    @Test
    fun `phone landscape gets enough logical height for menus while preserving manual scale`() {
        val automatic = appUiDensityScale(800f, 360f, TvUiScale.AUTO, television = false)
        assertTrue(useCompactUi(800f, 360f, television = false))
        assertEquals(540f / 0.86f, 360f / automatic, 0.001f)
        assertEquals(automatic * 1.2f,
            appUiDensityScale(800f, 360f, TvUiScale.EXTRA_LARGE, television = false), 0.001f)
    }

    @Test
    fun `phone portrait clamps compact scale floor so text and dialogs stay readable`() {
        val automatic = appUiDensityScale(411.4f, 914.3f, TvUiScale.AUTO, television = false)
        assertTrue(useCompactUi(411.4f, 914.3f, television = false))
        assertEquals(0.86f * 0.62f, automatic, 0.001f)
        assertEquals(
            automatic * 1.1f,
            appUiDensityScale(411.4f, 914.3f, TvUiScale.LARGE, television = false),
            0.001f,
        )
    }

    @Test
    fun `large non television windows and invalid dimensions do not activate compact layout`() {
        assertFalse(useCompactUi(1280f, 800f, television = false))
        assertFalse(useCompactUi(0f, 360f, television = false))
        assertFalse(useCompactUi(Float.NaN, 360f, television = false))
    }

    @Test
    fun `card columns respond only in compact layouts and never disappear`() {
        assertEquals(4, compactCardColumns(400f, 4, compact = false))
        assertEquals(2, compactCardColumns(500f, 4, compact = true))
        assertEquals(3, compactCardColumns(800f, 4, compact = true))
        assertEquals(4, compactCardColumns(1200f, 4, compact = true))
        assertEquals(1, compactCardColumns(80f, 4, compact = true))
    }

    @Test
    fun `1080p TVs with different reported dpi keep the same physical UI size`() {
        val standardDpiScale = tvUiDensityScale(960f, 540f, TvUiScale.AUTO)
        val tclDpiScale = tvUiDensityScale(1280f, 720f, TvUiScale.AUTO)

        assertEquals(320f * standardDpiScale, 240f * tclDpiScale, 0.001f)
    }

    @Test
    fun `4k TVs keep the 1080p visual proportions at common densities`() {
        val reference = tvUiDensityScale(960f, 540f, TvUiScale.AUTO)
        val lowDpi4k = tvUiDensityScale(1920f, 1080f, TvUiScale.AUTO)

        assertEquals(320f * reference, 640f * reference / 2f, 0.001f)
        assertEquals(320f * reference, 320f * lowDpi4k / 2f, 0.001f)
        assertEquals(reference * 2f, lowDpi4k, 0.001f)
    }

    @Test
    fun `manual size choice adjusts automatic density without changing the viewport rule`() {
        val automatic = tvUiDensityScale(1280f, 720f, TvUiScale.AUTO)

        assertEquals(automatic * 0.9f, tvUiDensityScale(1280f, 720f, TvUiScale.SMALL), 0.001f)
        assertEquals(automatic * 1.2f, tvUiDensityScale(1280f, 720f, TvUiScale.EXTRA_LARGE), 0.001f)
    }
}
