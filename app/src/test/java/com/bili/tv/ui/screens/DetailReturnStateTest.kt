package com.bili.tv.ui.screens

import androidx.compose.foundation.lazy.LazyListState
import org.junit.Assert.*
import org.junit.Test

class DetailReturnStateTest {
    @Test fun openingAnotherDetailKeepsOnlyTheParentsReturnTargetAndIndependentViewports() {
        val parent = DetailScreenState()
        parent.prepareReturn("series:ss22", LazyListState(2, 36), LazyListState(4, 12), LazyListState(3, 8), LazyListState(7, 24))
        val child = DetailScreenState()
        assertEquals("series:ss22", parent.returnTarget)
        assertNull(child.returnTarget)
        assertEquals(2, parent.verticalIndex)
        assertEquals(36, parent.verticalOffset)
        assertEquals(4, parent.seriesIndex)
        assertEquals(12, parent.seriesOffset)
        assertEquals(3, parent.relatedIndex)
        assertEquals(8, parent.relatedOffset)
        assertEquals(7, parent.episodeIndex)
        assertEquals(24, parent.episodeOffset)
        assertEquals(0, child.episodeIndex)
        assertEquals(0, child.episodeOffset)
        assertEquals(0, child.verticalIndex)
        assertEquals(0, child.relatedIndex)
        child.prepareReturn("related:ss33", LazyListState(), LazyListState(), LazyListState(1, 10))
        assertEquals("series:ss22", parent.returnTarget)
        assertEquals("related:ss33", child.returnTarget)
    }
}
