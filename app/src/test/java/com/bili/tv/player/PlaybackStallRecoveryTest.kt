package com.bili.tv.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackStallRecoveryTest {
    @Test
    fun `backup route is preferred for the first stalled connection`() {
        assertEquals(
            PlaybackStallRecoveryAction.SWITCH_BACKUP,
            playbackStallRecoveryAction(
                recoveryCount = 0,
                hasBackupUrl = true,
                hasLowerQuality = true,
            ),
        )
    }

    @Test
    fun `fresh playback source is requested when no backup exists`() {
        assertEquals(
            PlaybackStallRecoveryAction.REFRESH_SOURCE,
            playbackStallRecoveryAction(
                recoveryCount = 0,
                hasBackupUrl = false,
                hasLowerQuality = true,
            ),
        )
    }

    @Test
    fun `second stall refreshes source even when more backups exist`() {
        assertEquals(
            PlaybackStallRecoveryAction.REFRESH_SOURCE,
            playbackStallRecoveryAction(
                recoveryCount = 1,
                hasBackupUrl = true,
                hasLowerQuality = true,
            ),
        )
    }

    @Test
    fun `exhausted dash backup goes straight to compatibility`() {
        assertEquals(
            PlaybackStallRecoveryAction.GIVE_UP,
            playbackStallRecoveryAction(
                recoveryCount = 1,
                hasBackupUrl = false,
                hasLowerQuality = true,
                canUseCompatibility = true,
                failedTrackExhausted = true,
            ),
        )
    }

    @Test
    fun `route exhaustion without a compatibility source keeps the existing refresh`() {
        assertEquals(
            PlaybackStallRecoveryAction.REFRESH_SOURCE,
            playbackStallRecoveryAction(
                recoveryCount = 1,
                hasBackupUrl = false,
                hasLowerQuality = true,
                canUseCompatibility = false,
                failedTrackExhausted = true,
            ),
        )
    }

    @Test
    fun `first failure still tries a backup before compatibility`() {
        assertEquals(
            PlaybackStallRecoveryAction.SWITCH_BACKUP,
            playbackStallRecoveryAction(
                recoveryCount = 0,
                hasBackupUrl = true,
                hasLowerQuality = true,
                canUseCompatibility = true,
                failedTrackExhausted = false,
            ),
        )
    }

    @Test
    fun `first failure without a backup refreshes before compatibility`() {
        assertEquals(
            PlaybackStallRecoveryAction.REFRESH_SOURCE,
            playbackStallRecoveryAction(
                recoveryCount = 0,
                hasBackupUrl = false,
                hasLowerQuality = true,
                canUseCompatibility = true,
                failedTrackExhausted = true,
            ),
        )
    }

    @Test
    fun `remaining backup keeps the normal refresh path`() {
        assertEquals(
            PlaybackStallRecoveryAction.REFRESH_SOURCE,
            playbackStallRecoveryAction(
                recoveryCount = 1,
                hasBackupUrl = true,
                hasLowerQuality = true,
                canUseCompatibility = true,
                failedTrackExhausted = false,
            ),
        )
    }

    @Test
    fun `third stall lowers quality`() {
        assertEquals(
            PlaybackStallRecoveryAction.DOWNGRADE_QUALITY,
            playbackStallRecoveryAction(
                recoveryCount = 2,
                hasBackupUrl = true,
                hasLowerQuality = true,
            ),
        )
    }

    @Test
    fun `decoder fallback lowers one explicit quality step`() {
        val qualities = listOf(127, 120, 116, 112, 80, 64).map { id ->
            com.bili.tv.data.BiliApiClient.PlaybackQuality(id, "q$id")
        }

        assertEquals(120, decoderFallbackQuality(qualities, 127)?.id)
        assertEquals(116, decoderFallbackQuality(qualities, 120)?.id)
        assertEquals(112, decoderFallbackQuality(qualities, 116)?.id)
    }

    @Test
    fun `stable playback resets the automatic recovery budget`() {
        assertTrue(
            shouldResetStallRecovery(
                recoveryCount = 1,
                isPlaying = true,
                buffering = false,
                hasError = false,
            ),
        )
        assertFalse(
            shouldResetStallRecovery(
                recoveryCount = 0,
                isPlaying = true,
                buffering = false,
                hasError = false,
            ),
        )
        assertFalse(
            shouldResetStallRecovery(
                recoveryCount = 1,
                isPlaying = false,
                buffering = false,
                hasError = false,
            ),
        )
        assertFalse(
            shouldResetStallRecovery(
                recoveryCount = 1,
                isPlaying = true,
                buffering = true,
                hasError = false,
            ),
        )
        assertFalse(
            shouldResetStallRecovery(
                recoveryCount = 1,
                isPlaying = true,
                buffering = false,
                hasError = true,
            ),
        )
    }

    @Test
    fun `automatic recovery is bounded`() {
        assertEquals(
            PlaybackStallRecoveryAction.GIVE_UP,
            playbackStallRecoveryAction(
                recoveryCount = MAX_AUTOMATIC_STALL_RECOVERIES,
                hasBackupUrl = true,
                hasLowerQuality = true,
            ),
        )
    }

    @Test
    fun `a failed URL does not exclude another URL on the same host`() {
        val preferred = preferHealthyPlaybackUrls(
            primary = "https://bad.example.com/video.m4s?token=1",
            backups = listOf(
                "https://bad.example.com/video.m4s?token=2",
                "https://good.example.com/video.m4s",
            ),
            failedUrls = setOf("https://bad.example.com/video.m4s?token=1"),
        )

        assertEquals("https://bad.example.com/video.m4s?token=2", preferred.primary)
        assertEquals(listOf("https://good.example.com/video.m4s"), preferred.backups)
    }

    @Test
    fun `buffer progress distinguishes slow loading from a dead connection`() {
        assertTrue(
            playbackBufferMadeProgress(
                previousPositionMs = 0,
                currentPositionMs = 0,
                previousBufferedPositionMs = 2_000,
                currentBufferedPositionMs = 8_000,
            ),
        )
        assertFalse(
            playbackBufferMadeProgress(
                previousPositionMs = 0,
                currentPositionMs = 0,
                previousBufferedPositionMs = 2_000,
                currentBufferedPositionMs = 2_000,
            ),
        )
    }
}
