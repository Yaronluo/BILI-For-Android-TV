package com.bili.tv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PagingSupportTest {
    @Test
    fun appendDistinctBy_appendsOnlyNewItemsInOrder() {
        val existing = listOf(Item(1), Item(2))

        val merged = appendDistinctBy(existing, listOf(Item(2), Item(3), Item(3)), Item::id)

        assertEquals(listOf(1, 2, 3), merged.map(Item::id))
    }

    @Test
    fun appendDistinctBy_reusesExistingListWhenPageContainsOnlyDuplicates() {
        val existing = listOf(Item(1), Item(2))

        val merged = appendDistinctBy(existing, listOf(Item(2), Item(1)), Item::id)

        assertSame(existing, merged)
    }

    @Test
    fun appendDistinctBy_matchesDistinctByWhenExistingListContainsDuplicates() {
        val existing = listOf(Item(1), Item(1), Item(2))

        val merged = appendDistinctBy(existing, listOf(Item(2), Item(3)), Item::id)

        assertEquals(listOf(1, 2, 3), merged.map(Item::id))
    }

    @Test
    fun verticalKeyThrottle_acceptsFirstKeyAndKeysAtInterval() {
        val throttle = TvVerticalKeyThrottle(minimumIntervalMs = 160L)

        assertFalse(throttle.shouldConsume(direction = 1, eventTimeMs = 1_000L))
        assertTrue(throttle.shouldConsume(direction = 1, eventTimeMs = 1_159L))
        assertFalse(throttle.shouldConsume(direction = 1, eventTimeMs = 1_160L))
    }

    @Test
    fun verticalKeyThrottle_acceptsDirectionChangeImmediately() {
        val throttle = TvVerticalKeyThrottle(minimumIntervalMs = 160L)

        assertFalse(throttle.shouldConsume(direction = 1, eventTimeMs = 1_000L))
        assertFalse(throttle.shouldConsume(direction = -1, eventTimeMs = 1_020L))
        assertTrue(throttle.shouldConsume(direction = -1, eventTimeMs = 1_100L))
    }

    @Test
    fun verticalKeyThrottle_acceptsClockRollbackAndIgnoresOtherKeys() {
        val throttle = TvVerticalKeyThrottle(minimumIntervalMs = 160L)

        assertFalse(throttle.shouldConsume(direction = 1, eventTimeMs = 1_000L))
        assertFalse(throttle.shouldConsume(direction = 0, eventTimeMs = 1_010L))
        assertFalse(throttle.shouldConsume(direction = 1, eventTimeMs = 900L))
    }

    private data class Item(val id: Int)
}
