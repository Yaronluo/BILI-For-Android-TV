package com.bili.tv.data

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliPlaybackReportTest {
    @Test
    fun archiveReport_usesCrossDeviceProgressFields() {
        val parameters = BiliApiClient.archivePlaybackReportParameters(
            video = archive(),
            positionMs = 42_000L,
            finished = false,
            csrf = "csrf",
        )

        assertEquals("100", parameters["aid"])
        assertEquals("200", parameters["cid"])
        assertEquals("42", parameters["progress"])
        assertEquals("android", parameters["platform"])
        assertEquals("BV1", parameters["bvid"])
        assertFalse(parameters.containsKey("played_time"))
    }

    @Test
    fun archiveReport_marksCompletionWithoutUsingHeartbeatFields() {
        val parameters = BiliApiClient.archivePlaybackReportParameters(
            video = archive(),
            positionMs = 99_000L,
            finished = true,
            csrf = "csrf",
        )

        assertEquals("-1", parameters["progress"])
        assertTrue(parameters.containsKey("csrf_token"))
    }

    @Test
    fun archiveReport_doesNotInventAnAidWhenTheCallerOnlyHasBvid() {
        val parameters = BiliApiClient.archivePlaybackReportParameters(
            video = archive().copy(aid = 0L),
            positionMs = 42_000L,
            finished = false,
            csrf = "csrf",
        )

        assertFalse(parameters.containsKey("aid"))
        assertEquals("BV1", parameters["bvid"])
    }

    @Test
    fun pgcHeartbeat_keepsEpisodeIdentityAndEventSemantics() {
        val parameters = BiliApiClient.pgcPlaybackHeartbeatParameters(
            video = VideoItem(
                id = "ss11-ep7",
                title = "番剧",
                subtitle = "第7话",
                description = "",
                duration = "24:00",
                category = "番剧",
                views = "",
                accentStart = 0L,
                accentEnd = 0L,
                videoUrl = "",
                cid = 200L,
                epId = 7L,
                seasonId = 11L,
                isPgc = true,
            ),
            positionMs = 42_000L,
            durationMs = 1_440_000L,
            startedAtSeconds = 100L,
            realtimeSeconds = 42L,
            finished = false,
            eventType = PlaybackReportEventType.PAUSE,
            csrf = "csrf",
        )

        assertEquals("7", parameters["epid"])
        assertEquals("11", parameters["sid"])
        assertEquals("42", parameters["played_time"])
        assertEquals("1440", parameters["video_duration"])
        assertEquals("2", parameters["play_type"])
        assertEquals("4", parameters["type"])
    }

    private fun archive() = VideoItem(
        id = "BV1",
        title = "视频",
        subtitle = "",
        description = "",
        duration = "01:40",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = "BV1",
        aid = 100L,
        cid = 200L,
    )
}
