package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import org.junit.Assert.*
import org.junit.Test

class DiagnosticPlacementMetricsTest {
    @Test fun everyProcessedItemIsEitherPlacedOrHasOneRejectionReasonAndRebuildResetsCounters() {
        val engine = DanmakuPlacementEngine(1920, 1, 40f, 24f, 1f, 1f, { _, _ -> 20f }, { 20f }, filters = DanmakuFilters(hideScroll = true))
        val items = listOf(7, 1, 5, 5).mapIndexed { i, mode -> BiliApiClient.DanmakuItem(i.toLong(), 100, mode, 25, 0xFFFFFF, "test") }
        engine.rebuild(items)
        assertEquals(1, engine.unsupportedCount); assertEquals(1, engine.filteredCount); assertEquals(1, engine.laneRejectedCount)
        assertEquals(items.size, engine.placements.size + engine.unsupportedCount + engine.filteredCount + engine.laneRejectedCount)
        engine.rebuild(listOf(items[2]))
        assertEquals(0, engine.unsupportedCount + engine.filteredCount + engine.laneRejectedCount); assertEquals(1, engine.placements.size)
    }
}
