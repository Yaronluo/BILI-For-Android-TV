package com.bili.tv.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PgcRelatedRecommendationTest {
    @Test
    fun `related season keeps similarity metadata`() {
        val item = JSONObject(
            """
            {
              "season_id": 47841,
              "season_type": 5,
              "title": "时光代理人",
              "subtitle": "新的穿越委托请查收",
              "rcmd_reason": "高分悬疑佳作",
              "cover": "http://example.com/cover.jpg",
              "rating": {"score": 8.7},
              "styles": [{"name": "奇幻"}, {"name": "悬疑"}],
              "new_ep": {"index_show": "全24集"},
              "stat": {"view": 360031360, "danmaku": 658215}
            }
            """.trimIndent(),
        )

        val video = BiliApiClient.pgcRelatedVideo(item, fallbackSeasonType = 1)!!

        assertEquals("ss47841", video.id)
        assertEquals("时光代理人", video.title)
        assertEquals("8.7分 · 奇幻 · 悬疑", video.subtitle)
        assertEquals("高分悬疑佳作", video.description)
        assertEquals("全24集", video.duration)
        assertEquals(5, video.seasonType)
        assertTrue(video.isPgc)
        assertTrue(video.coverUrl.startsWith("https://"))
    }
}
