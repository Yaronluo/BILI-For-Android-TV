package com.bili.tv.data

import com.bili.tv.model.VideoItem
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PgcDetailLoadingTest {
    @Test
    fun thousandEpisodesAreAvailableWithoutFetchingOtherSeasons() = runBlocking {
        MockWebServer().use { server ->
            val episodes = JSONArray()
            for (id in 1..1500) episodes.put(JSONObject()
                .put("id", id).put("cid", id).put("bvid", "BV$id")
                .put("title", id.toString()).put("duration", 1440000))
            val seasons = JSONArray()
            for (id in 1..40) seasons.put(JSONObject()
                .put("season_id", id).put("season_title", "作品$id"))
            val result = JSONObject().put("season_id", 1).put("title", "超长动画")
                .put("type", 1).put("episodes", episodes).put("seasons", seasons)
            server.enqueue(MockResponse().setBody(JSONObject().put("code", 0).put("result", result).toString()))
            server.start()
            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val page = BiliApiClient.pgcDetailPage(video())
                assertEquals(1500, page.episodes.size)
                assertEquals((1L..1500L).toList(), page.episodes.map { it.epId })
                assertEquals(1440L, page.episodes.last().durationSeconds)
                assertEquals(40, page.series.size)
                assertEquals("Initial detail must not request supplementary series metadata", 1, server.requestCount)
                assertEquals("/pgc/view/web/season", server.takeRequest().requestUrl?.encodedPath)
            } finally {
                BiliApiClient.apiBaseOverride = previous
            }
        }
    }

    @Test
    fun supplementaryMetadataCanBeLoadedAfterThePlayablePage() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"code":0,"result":{"season_id":2,"title":"另一部","rating":{"score":9.5},"share_sub_title":"官方简介","stat":{"danmakus":12345}}}"""))
            server.start()
            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val series = listOf(video(), video().copy(id = "ss2", seasonId = 2))
                val enriched = BiliApiClient.enrichPgcSeriesRatings(series, "", 1)
                assertEquals(series.map { it.id }, enriched.map { it.id })
                assertEquals(series.first(), enriched.first())
                assertEquals("9.5", enriched.last().rating)
                assertEquals("官方简介", enriched.last().officialSubtitle)
                assertTrue(enriched.last().danmaku.isNotBlank())
                assertEquals(1, server.requestCount)
            } finally {
                BiliApiClient.apiBaseOverride = previous
            }
        }
    }

    private fun video() = VideoItem(
        id = "ss1", title = "超长动画", subtitle = "", description = "", duration = "",
        category = "番剧", views = "", accentStart = 0L, accentEnd = 0L, videoUrl = "",
        seasonId = 1L, seasonType = 1, isPgc = true,
    )
}
