package com.bili.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuClockTest {
    @Test fun unevenPlayerTimestampsDoNotStopOrReverseAnimation() {
        val clock = DanmakuClock()
        clock.step(1_000_000_000L, 1000, true, 1f)
        val positions = (1..60).map { frame ->
            val raw = 1000L + (frame / 6) * 100L
            clock.step(1_000_000_000L + frame * 16_666_667L, raw, true, 1f)
        }
        assertTrue(positions.zipWithNext().all { (a, b) -> b - a in 16..17 })
        assertEquals(2000L, positions.last())
    }

    @Test fun bufferingFreezesAndResumeDoesNotIncludePausedTime() {
        val clock = DanmakuClock()
        clock.step(1_000_000_000, 1000, true, 1f)
        assertEquals(1100L, clock.step(1_100_000_000, 1100, true, 1f))
        assertEquals(1100L, clock.step(1_110_000_000, 1100, false, 1f))
        assertEquals(1100L, clock.step(9_000_000_000, 1100, false, 1f))
        assertEquals(1100L, clock.step(9_100_000_000, 1100, true, 1f))
        assertEquals(1200L, clock.step(9_200_000_000, 1200, true, 1f))
    }

    @Test fun speedChangeUsesPreviousSpeedForElapsedInterval() {
        val clock = DanmakuClock()
        clock.step(1_000_000_000, 1000, true, 1f)
        assertEquals(1100L, clock.step(1_100_000_000, 1100, true, 2f))
        assertEquals(1300L, clock.step(1_200_000_000, 1300, true, 2f))
    }

    @Test fun explicitForwardAndBackwardSeeksReanchorImmediately() {
        val clock = DanmakuClock()
        clock.step(1_000_000_000, 1000, true, 1f)
        clock.reset()
        assertEquals(600_000L, clock.step(1_100_000_000, 600_000, true, 1f))
        clock.reset()
        assertEquals(500L, clock.step(1_200_000_000, 500, false, 1f))
    }

    @Test fun longFrameGapAdvancesOnceWithoutTimelineReplay() {
        val clock = DanmakuClock()
        clock.step(1_000_000_000, 1000, true, 1f)
        assertEquals(6000L, clock.step(6_000_000_000, 6000, true, 1f))
    }
}
