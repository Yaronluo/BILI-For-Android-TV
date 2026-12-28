package com.bili.tv.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackScreenOnTest {
    @Test fun playingWithoutErrorKeepsScreenOn() {
        assertTrue(shouldKeepPlaybackScreenOn(playWhenReady = true, hasPlaybackError = false))
    }

    @Test fun pauseOrErrorReleasesTheRequest() {
        assertFalse(shouldKeepPlaybackScreenOn(playWhenReady = false, hasPlaybackError = false))
        assertFalse(shouldKeepPlaybackScreenOn(playWhenReady = true, hasPlaybackError = true))
    }

    @Test fun clearingTheErrorWhilePausedDoesNotRestoreKeepScreenOn() {
        assertFalse(shouldKeepPlaybackScreenOn(playWhenReady = false, hasPlaybackError = true))
        assertFalse(shouldKeepPlaybackScreenOn(playWhenReady = false, hasPlaybackError = false))
    }
}
