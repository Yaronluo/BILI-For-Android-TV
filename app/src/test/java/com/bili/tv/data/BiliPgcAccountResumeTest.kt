package com.bili.tv.data

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.json.JSONObject
import org.junit.Test

class BiliPgcAccountResumeTest {
    @Test
    fun `history progress overrides stale season status snapshot`() {
        val history = episode(epId = 7L, progressSeconds = 387L)

        val resume = BiliApiClient.selectPgcAccountResume(
            historyResume = history,
            statusResumeEpId = 7L,
            statusResumePositionMs = 555_000L,
        )

        assertEquals(7L, resume.epId)
        assertEquals("历史页 06:27 必须覆盖状态快照 09:15", 387_000L, resume.positionMs)
    }

    @Test
    fun `season status remains fallback when recent history misses season`() {
        val resume = BiliApiClient.selectPgcAccountResume(
            historyResume = null,
            statusResumeEpId = 10L,
            statusResumePositionMs = 555_000L,
        )

        assertEquals(10L, resume.epId)
        assertEquals(555_000L, resume.positionMs)
    }

    @Test
    fun `newer season status wins over an older history row`() {
        val history = episode(epId = 7L, progressSeconds = 387L).copy(watchedAt = 100L)

        val resume = BiliApiClient.selectPgcAccountResume(
            historyResume = history,
            statusResumeEpId = 8L,
            statusResumePositionMs = 555_000L,
            statusUpdatedAtSeconds = 200L,
        )

        assertEquals(8L, resume.epId)
        assertEquals(555_000L, resume.positionMs)
    }

    @Test
    fun `history cursor kid identifies the pgc season`() {
        val item = JSONObject(
            """
            {
              "title": "番剧",
              "kid": 26193,
              "history": {
                "business": "pgc",
                "epid": 326789,
                "cid": 199204975
              },
              "progress": 533,
              "duration": 1402,
              "view_at": 1592985807
            }
            """.trimIndent(),
        )

        val history = BiliApiClient.historyVideo(item)

        assertEquals(26193L, history?.seasonId)
        assertEquals("pgc-history:ss26193", history?.id)
    }

    @Test
    fun `archive history kid is not mistaken for a season id`() {
        val item = JSONObject(
            """
            {
              "title": "视频",
              "kid": 12345,
              "history": {
                "business": "archive",
                "oid": 12345,
                "bvid": "BV1",
                "cid": 67890
              },
              "progress": 12,
              "duration": 100,
              "view_at": 1000
            }
            """.trimIndent(),
        )

        val history = BiliApiClient.historyVideo(item)

        assertEquals(0L, history?.seasonId)
        assertEquals("BV1", history?.id)
    }

    private fun episode(epId: Long, progressSeconds: Long) = VideoItem(
        id = "ep$epId",
        title = "第${epId}话",
        subtitle = "",
        description = "",
        duration = "23:37",
        category = "番剧",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        epId = epId,
        isPgc = true,
        progressSeconds = progressSeconds,
        durationSeconds = 1_417L,
    )
}
