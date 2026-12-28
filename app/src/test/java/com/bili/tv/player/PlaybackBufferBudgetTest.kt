package com.bili.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackBufferBudgetTest {
    private val mib = 1024L * 1024L

    @Test
    fun constrainedHeapsLeaveRoomForUiAndDecoderResources() {
        for (heapMiB in listOf(64L, 128L, 192L, 256L)) {
            val budget = playbackBufferBudget(heapMiB * mib, lowRamDevice = false)
            assertEquals(heapMiB * mib / 8L, budget.targetBytes.toLong())
            assertEquals(heapMiB * mib, budget.heapLimitBytes)
        }
    }

    @Test
    fun largeHeapsDoNotGrowMediaBuffersIndefinitely() {
        assertEquals(64L * mib, playbackBufferBudget(1024L * mib, false).targetBytes.toLong())
        assertEquals(64L * mib, playbackBufferBudget(Long.MAX_VALUE, false).targetBytes.toLong())
    }

    @Test
    fun lowRamDevicesLimitNativeAndHeapPressureEvenWithLargeHeap() {
        val budget = playbackBufferBudget(512L * mib, lowRamDevice = true)
        assertEquals(16L * mib, budget.targetBytes.toLong())
        assertTrue(budget.lowRamDevice)
        assertEquals(8L * mib, playbackBufferBudget(64L * mib, true).targetBytes.toLong())
    }

    @Test
    fun smallHeapsStillHaveAUsableStartupBuffer() {
        assertEquals(4L * mib, playbackBufferBudget(16L * mib, true).targetBytes.toLong())
    }

    @Test
    fun unknownHeapUsesConservativeFallback() {
        for (unknown in listOf(0L, -1L)) {
            assertEquals(16L * mib, playbackBufferBudget(unknown, false).targetBytes.toLong())
        }
    }
}
