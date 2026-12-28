package com.bili.tv.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.upstream.Allocation
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PlaybackBufferBudgetDeviceTest {
    @Test
    fun highBitrateSamplesStopAtMemoryBudgetBeforeMinimumBufferTime() {
        for (lowRam in listOf(false, true)) {
            val budget = playbackBufferBudget(256L * 1024 * 1024, lowRam)
            val control = createPlaybackLoadControl(budget)
            val playerId = PlayerId.UNSET
            val periodId = MediaPeriodId("period")
            val parameters = LoadControl.Parameters(
                playerId, Timeline.EMPTY, periodId,
                0L, 1_000_000L, 1f, true, false, C.TIME_UNSET,
            )
            control.onPrepared(playerId)
            control.onTracksSelected(
                playerId, Timeline.EMPTY, periodId, emptyArray(),
                TrackGroupArray.EMPTY, emptyArray(),
            )
            val allocator = control.allocator
            val allocations = mutableListOf<Allocation>()
            try {
                assertTrue(control.shouldContinueLoading(parameters))
                // Simulate a high-bitrate stream whose encoded samples reach the byte budget
                // while only one second is buffered (well below the twenty-second time target).
                while (allocator.totalBytesAllocated < budget.targetBytes) {
                    allocations += allocator.allocate()
                }
                assertFalse(control.shouldContinueLoading(parameters))
                assertTrue(control.shouldStartPlayback(parameters))
            } finally {
                allocations.forEach(allocator::release)
                control.onReleased(playerId)
            }
            assertEquals(0, allocator.totalBytesAllocated)
        }
    }
}
