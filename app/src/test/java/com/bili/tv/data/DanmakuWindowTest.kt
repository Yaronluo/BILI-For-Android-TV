package com.bili.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuWindowTest {
    @Test fun completionReflectsAllSegmentsLoadedAndPreservesReportedTotal() {
        val window = DanmakuWindow(360_000, segmentCount = 4, reportedTotalCount = 12_500L)
        assertEquals(12_500L, window.reportedTotalCount)
        assertFalse(window.isComplete())
        window.put(1, listOf(item(1, 1000)), 0)
        window.put(2, listOf(item(2, 361_000)), 0)
        window.put(3, listOf(item(3, 721_000)), 0)
        assertFalse(window.isComplete())
        window.put(4, listOf(item(4, 1_081_000)), 720_000)
        assertTrue(window.isComplete())

        val longVideo = DanmakuWindow(360_000, segmentCount = 10, reportedTotalCount = 24_000L)
        for (segment in 1..3) longVideo.put(segment, listOf(item(segment.toLong(), (segment - 1) * 360_000L)), 0)
        assertFalse(longVideo.isComplete())
    }

    @Test fun resumeAndSeekAlwaysRequestTargetBeforeFutureAndPast() {
        val window = DanmakuWindow(360_000, 100)
        assertEquals(listOf(1, 2, 3), window.requests(0))
        assertEquals(listOf(51, 52, 53, 50), window.requests(18_000_000))
        assertEquals(listOf(2, 3, 4, 1), window.requests(360_000))
        assertEquals(listOf(100, 99), window.requests(Long.MAX_VALUE))
    }

    @Test fun emptyPageIsSuccessfulAndFarSeekEvictsOldPages() {
        val window = DanmakuWindow(360_000, 100)
        window.put(1, emptyList(), 0)
        assertEquals(listOf(2, 3), window.requests(0))
        window.put(51, listOf(item(51, 18_000_000)), 18_000_000)
        assertEquals(listOf(52, 53, 50), window.requests(18_000_000))
        assertEquals(listOf(51L), window.snapshot().map { it.id })
        assertTrue(1 in window.requests(0))
    }

    @Test fun boundaryKeepsPreviousTailAndOrdersOutOfOrderPages() {
        val window = DanmakuWindow(360_000, 3)
        window.put(2, listOf(item(2, 360_100)), 360_000)
        window.put(1, listOf(item(1, 359_900), item(2, 360_100)), 360_000)
        assertEquals(listOf(1L, 2L), window.snapshot().map { it.id })
        assertEquals(listOf(3), window.requests(360_000))
    }

    private fun item(id: Long, time: Long) = BiliApiClient.DanmakuItem(id, time, 1, 25, 0xFFFFFF, "测试")
}
