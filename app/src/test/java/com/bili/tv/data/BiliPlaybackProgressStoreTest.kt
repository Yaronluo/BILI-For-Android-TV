package com.bili.tv.data

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliPlaybackProgressStoreTest {
    @Test
    fun progressKeys_areScopedToThePlaybackProfile() {
        val video = VideoItem(
            id = "video-1",
            title = "视频",
            subtitle = "",
            description = "",
            duration = "",
            category = "",
            views = "",
            accentStart = 0L,
            accentEnd = 0L,
            videoUrl = "",
            bvid = "BV1",
        )

        val firstAccountKey = playbackProgressStorageKey(PlaybackProfile.Account(1L), video)
        val secondAccountKey = playbackProgressStorageKey(PlaybackProfile.Account(2L), video)

        assertNotEquals(firstAccountKey, secondAccountKey)
        assertTrue(firstAccountKey.startsWith("profile:account:1:"))
        assertTrue(secondAccountKey.startsWith("profile:account:2:"))
    }

    @Test
    fun positionBeforeThreeSeconds_isNotResumable() {
        assertEquals(
            0L,
            BiliPlaybackProgressStore.resumablePositionMs(
                positionMs = 2_999L,
                durationMs = 120_000L,
            ),
        )
    }

    @Test
    fun normalPosition_isPreserved() {
        assertEquals(
            42_000L,
            BiliPlaybackProgressStore.resumablePositionMs(
                positionMs = 42_000L,
                durationMs = 120_000L,
            ),
        )
    }

    @Test
    fun positionWithinLastFifteenSeconds_isCleared() {
        assertEquals(
            0L,
            BiliPlaybackProgressStore.resumablePositionMs(
                positionMs = 105_000L,
                durationMs = 120_000L,
            ),
        )
    }

    @Test
    fun positionWithinLastTenSecondsAtNinetyFivePercent_isCleared() {
        assertEquals(
            0L,
            BiliPlaybackProgressStore.resumablePositionMs(
                positionMs = 190_000L,
                durationMs = 200_000L,
            ),
        )
    }

    @Test
    fun longMoviePastNinetyFivePercent_isStillResumableWhileMinutesRemain() {
        assertEquals(
            9_962_526L,
            BiliPlaybackProgressStore.resumablePositionMs(
                positionMs = 9_962_526L,
                durationMs = 10_358_983L,
            ),
        )
    }

    @Test
    fun finishedPlayback_isCleared() {
        assertEquals(
            0L,
            BiliPlaybackProgressStore.resumablePositionMs(
                positionMs = 60_000L,
                durationMs = 120_000L,
                finished = true,
            ),
        )
    }

    @Test
    fun unknownDuration_keepsValidPosition() {
        assertEquals(
            60_000L,
            BiliPlaybackProgressStore.resumablePositionMs(
                positionMs = 60_000L,
                durationMs = 0L,
            ),
        )
    }
}
