package com.bili.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuLaneSchedulingTest {
    @Test
    fun `equal width comments wait until the entrance is clear`() {
        val release = danmakuLaneReleaseTimeMs(
            previousStartTimeMs = 10_000L,
            previousTextWidthPx = 300f,
            nextTextWidthPx = 300f,
            viewportWidthPx = 1_920,
            sameDirection = true,
            scrollDurationMs = 9_000L,
            horizontalGapPx = 24f,
        )

        assertEquals(11_314L, release)
    }

    @Test
    fun `long following comment waits long enough not to catch a short comment`() {
        val release = danmakuLaneReleaseTimeMs(
            previousStartTimeMs = 0L,
            previousTextWidthPx = 100f,
            nextTextWidthPx = 800f,
            viewportWidthPx = 1_920,
            sameDirection = true,
            scrollDurationMs = 9_000L,
            horizontalGapPx = 24f,
        )

        assertTrue(release > 2_700L)
        assertEquals(2_727L, release)
    }

    @Test
    fun `opposite directions cannot reuse a lane before the prior comment exits`() {
        assertEquals(
            14_000L,
            danmakuLaneReleaseTimeMs(
                previousStartTimeMs = 5_000L,
                previousTextWidthPx = 200f,
                nextTextWidthPx = 200f,
                viewportWidthPx = 1_920,
                sameDirection = false,
                scrollDurationMs = 9_000L,
                horizontalGapPx = 24f,
            ),
        )
    }
}
