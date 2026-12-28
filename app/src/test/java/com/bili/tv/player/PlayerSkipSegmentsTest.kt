package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlayerSkipSegmentsTest {
    @Test
    fun openingAtVideoStartWarnsForFiveSecondsBeforeSkipping() {
        val segment = segment(
            startMs = 0,
            endMs = 90_000,
            type = BiliApiClient.PlaybackSkipType.OPENING,
        )

        assertEquals(5_000L, skipTriggerPositionMs(segment))
        assertEquals("还有5s跳过片头", skipNoticeMessageAt(0, true, listOf(segment)))
        assertEquals("还有5s跳过片头", skipNoticeMessageAt(4_999, true, listOf(segment)))
        assertNull(skipSegmentAt(4_999, true, listOf(segment)))
        assertSame(segment, skipSegmentAt(5_000, true, listOf(segment)))
    }

    @Test
    fun endingWarnsDuringFiveSecondsBeforeOfficialSegmentStart() {
        val segment = segment(
            startMs = 1_000_000,
            endMs = 1_090_000,
            type = BiliApiClient.PlaybackSkipType.ENDING,
        )

        assertNull(skipNoticeMessageAt(994_999, true, listOf(segment)))
        assertEquals("还有5s跳过片尾", skipNoticeMessageAt(995_000, true, listOf(segment)))
        assertEquals("还有5s跳过片尾", skipNoticeMessageAt(999_999, true, listOf(segment)))
        assertSame(segment, skipSegmentAt(1_000_000, true, listOf(segment)))
    }

    @Test
    fun disabledSkippingHasNoNoticeOrAutomaticSkip() {
        val segment = segment(
            startMs = 10_000,
            endMs = 80_000,
            type = BiliApiClient.PlaybackSkipType.OPENING,
        )

        assertNull(skipNoticeMessageAt(5_000, false, listOf(segment)))
        assertNull(skipSegmentAt(10_000, false, listOf(segment)))
    }

    private fun segment(
        startMs: Long,
        endMs: Long,
        type: BiliApiClient.PlaybackSkipType,
    ) = BiliApiClient.PlaybackSkipSegment(
        startMs = startMs,
        endMs = endMs,
        type = type,
    )
}
