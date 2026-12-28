package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import org.junit.Assert.*
import org.junit.Test

class LiveDanmakuPlacementTest {
    private fun engine(lanes: Int = 3) = DanmakuPlacementEngine(1920, lanes, 40f, 16f, 1f, 1f,
        { _, text -> text.length * 20f }, { 30f }, scrollDurationMs = 9000, fixedDurationMs = 4000)
    private fun item(id: Long, at: Long = 0, text: String = "comment-$id") =
        BiliApiClient.DanmakuItem(id, at, 1, 25, 0xFFFFFF, text)
    private fun live(lanes: Int = 3) = LiveDanmakuPlacement(engine(lanes), 9000, 4000, DanmakuFilters())

    @Test fun continuousRecyclingPreservesObjectsLanesAndStartTimesForActiveComments() {
        val live = live()
        var previous = emptyList<PreparedDanmaku>()
        for (tick in 0L..600L) {
            val now = tick * 100
            val current = live.update(listOf(item(tick + 1, now)), now)
            val byId = current.associateBy { it.item.id }
            for (before in previous) {
                if (now - before.item.timeMs < 9000) {
                    assertSame("Recycling must not reassign active comments", before, byId[before.item.id])
                }
            }
            assertTrue(current.all { now - it.item.timeMs < 9000 })
            previous = current
        }
    }

    @Test fun denseBurstHasBoundedWorkAndQueueAndDropsStaleBacklog() {
        val live = live(1)
        live.update((1L..2000L).map { item(it) }, 0)
        assertTrue(live.pendingCount <= LiveDanmakuPlacement.MAX_PENDING)
        assertTrue(live.attemptsLastUpdate <= LiveDanmakuPlacement.MAX_PER_UPDATE)
        val survivor = live.update(emptyList(), 1300)
        assertEquals(0, live.pendingCount)
        assertEquals(1, survivor.size)
        assertTrue(live.dropped > 1700)
    }

    @Test fun delayedAdmissionStartsAtRightEdgeAndNeverMovesExistingComment() {
        val live = live(1)
        val first = live.update(listOf(item(1, text = "x"), item(2, text = "x")), 0).single()
        assertEquals(1, live.pendingCount)
        val later = live.update(emptyList(), 220)
        assertEquals(2, later.size)
        assertSame(first, later.first())
        assertEquals(220L, later.last().item.timeMs)
    }

    @Test fun expiredActiveCommentsAreRemovedWithoutClearingLaneHistory() {
        val live = live(1)
        live.update(listOf(item(1)), 0)
        assertTrue(live.update(emptyList(), 9000).isEmpty())
        assertEquals(2L, live.update(listOf(item(2, 9001)), 9001).single().item.id)
    }

    @Test fun yieldingRetainsUnprocessedMessagesAndFiltersCannotOccupyLanes() {
        val live = live()
        assertTrue(live.update(listOf(item(1)), 0) { true }.isEmpty())
        assertEquals(1, live.pendingCount)
        assertEquals(1, live.update(emptyList(), 1).size)
        val filtered = LiveDanmakuPlacement(engine(1), 9000, 4000, DanmakuFilters(hideScroll = true))
        assertTrue(filtered.update(listOf(item(1)), 0).isEmpty())
        assertEquals(0, filtered.pendingCount)
    }
}
