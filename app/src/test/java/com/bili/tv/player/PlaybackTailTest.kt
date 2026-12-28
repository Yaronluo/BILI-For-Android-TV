package com.bili.tv.player

import org.junit.Assert.*
import org.junit.Test

class PlaybackTailTest {
    @Test fun waitsOnlyForTheRemainingOfficialTimeAfterTheAudioEnds() {
        val tail = PlaybackTail()
        tail.start(1_460_094L, 1_461_000L, 100L, true)
        assertEquals(1_460_594L, tail.tick(600L, true, 1f))
        assertFalse(tail.complete)
        assertEquals(1_461_000L, tail.tick(1006L, true, 1f))
        assertTrue(tail.complete)
    }

    @Test fun pauseDoesNotCountAndResumeHonorsPlaybackSpeed() {
        val tail = PlaybackTail()
        tail.start(8_000L, 10_000L, 0L, true)
        tail.tick(500L, true, 1f)
        assertEquals(8_500L, tail.tick(10_000L, false, 1f))
        assertEquals(9_500L, tail.tick(10_500L, true, 2f))
        assertFalse(tail.complete)
    }

    @Test fun seekWithinTailAndDirectEndDoNotRestartTheWait() {
        val tail = PlaybackTail()
        tail.start(8_000L, 10_000L, 0L, true)
        tail.seek(9_000L, 100L)
        tail.start(8_000L, 10_000L, 200L, true)
        assertEquals(9_500L, tail.tick(600L, true, 1f))
        tail.finish(10_000L, 600L)
        assertTrue(tail.complete)
        assertEquals(10_000L, tail.tick(1000L, true, 1f))
    }

    @Test fun previewLiveAndLargeOrNegativeGapsEndImmediately() {
        for ((official, enabled) in listOf(10_000L to false, 20_000L to true, 7_000L to true)) {
            val tail = PlaybackTail()
            tail.start(8_000L, official, 0L, enabled)
            assertTrue(tail.complete)
            assertEquals(8_000L, tail.positionMs)
        }
    }

    @Test fun resetDropsTheOldVideoAndReplayTail() {
        val tail = PlaybackTail()
        tail.start(8_000L, 10_000L, 0L, true)
        tail.reset()
        assertNull(tail.positionMs)
        assertFalse(tail.complete)
        tail.start(19_000L, 20_000L, 100L, true)
        assertEquals(19_500L, tail.tick(600L, true, 1f))
    }

    @Test fun scrubRangeUsesOfficialTimeWithoutExtendingPreviewsOrBadMetadata() {
        assertEquals(1_461_000L, playbackSeekDurationMs(1_461_000L, 1_459_624L, 1_460_094L, true))
        assertEquals(1_459_624L, playbackSeekDurationMs(1_461_000L, 1_459_624L, 1_460_094L, false))
        assertEquals(8_000L, playbackSeekDurationMs(100_000L, 8_000L, 8_000L, true))
        assertEquals(10_000L, playbackSeekDurationMs(8_000L, 10_000L, 10_000L, true))
    }
}
