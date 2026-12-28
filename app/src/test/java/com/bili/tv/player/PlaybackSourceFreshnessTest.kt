package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import org.junit.Assert.*
import org.junit.Test

class PlaybackSourceFreshnessTest {
    private val nowSeconds = 1_800_000_000L
    private fun source(video: String = "video", audio: String? = null) = BiliApiClient.PlaybackSource(
        url = "https://cdn.example/$video", audioUrl = audio?.let { "https://cdn.example/$it" },
        quality = BiliApiClient.PlaybackQuality(80, "1080P"), availableQualities = emptyList(),
    )
    private fun needs(source: BiliApiClient.PlaybackSource, ageMs: Long = 0) =
        playbackSourceNeedsRefresh(source, 100, 100 + ageMs, nowSeconds * 1000)

    @Test fun expiredAndSoonExpiringAddressesRefreshBeforePreparingThePlayer() {
        assertTrue(needs(source("video?deadline=${nowSeconds - 1}")))
        assertTrue(needs(source("video?deadline=${nowSeconds + 60}")))
        assertFalse(needs(source("video?deadline=${nowSeconds + 61}")))
    }

    @Test fun expiredAudioRefreshesEvenWhenVideoIsStillValid() {
        assertTrue(needs(source("video?deadline=${nowSeconds + 3600}", "audio?deadline=${nowSeconds - 1}")))
    }

    @Test fun knownValidAddressesSurviveShortAndLongBackgroundReturns() {
        assertFalse(needs(source("video?deadline=${nowSeconds + 3600}", "audio?deadline=${nowSeconds + 3600}"), 30 * 60_000))
    }

    @Test fun unknownExpiryUsesMonotonicAgeIncludingAllEarlierBackgroundPeriods() {
        assertFalse(needs(source(), 15 * 60_000 - 1))
        assertTrue(needs(source(), 15 * 60_000))
        assertTrue(needs(source("video?deadline=invalid"), 84 * 60_000))
        assertTrue(needs(source("video?deadline=${nowSeconds + 3600}", "audio"), 15 * 60_000))
    }
}
