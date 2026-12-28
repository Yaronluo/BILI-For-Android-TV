package com.bili.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoplayResumeTest {
    @Test
    fun `automatic next playback ignores inherited local and remote positions`() {
        assertEquals(
            0L,
            playbackStartPositionMs(
                startFromBeginning = true,
                selectedPositionMs = 7_000L,
                localPositionMs = 9_000L,
                remotePositionMs = 11_000L,
            ),
        )
    }

    @Test
    fun `cloud resume wins even when it is behind the local checkpoint`() {
        assertEquals(
            7_000L,
            playbackStartPositionMs(
                startFromBeginning = false,
                selectedPositionMs = 7_000L,
                localPositionMs = 30_000L,
                remotePositionMs = 7_000L,
            ),
        )
    }

    @Test
    fun `explicit cloud zero clears stale local checkpoint`() {
        assertEquals(
            0L,
            playbackStartPositionMs(
                startFromBeginning = false,
                selectedPositionMs = 20_000L,
                localPositionMs = 600_000L,
                remotePositionMs = 0L,
            ),
        )
    }

    @Test
    fun `local checkpoint is only used when cloud resume is unavailable`() {
        assertEquals(
            600_000L,
            playbackStartPositionMs(
                startFromBeginning = false,
                selectedPositionMs = 0L,
                localPositionMs = 600_000L,
                remotePositionMs = null,
            ),
        )
    }

    @Test
    fun `detail cloud position overrides later local position`() {
        assertEquals(
            240_000L,
            playbackStartPositionMs(
                startFromBeginning = false,
                selectedPositionMs = 0L,
                localPositionMs = 600_000L,
                remotePositionMs = 0L,
                authoritativePositionMs = 240_000L,
            ),
        )
    }

    @Test
    fun `detail authoritative zero does not revive stale local position`() {
        assertEquals(
            0L,
            playbackStartPositionMs(
                startFromBeginning = false,
                selectedPositionMs = 0L,
                localPositionMs = 600_000L,
                remotePositionMs = 0L,
                authoritativePositionMs = 0L,
            ),
        )
    }
}
