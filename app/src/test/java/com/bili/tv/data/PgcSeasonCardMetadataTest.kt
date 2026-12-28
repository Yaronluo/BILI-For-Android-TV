package com.bili.tv.data

import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PgcSeasonCardMetadataTest {
    @Test
    fun concurrentProgressParsingKeepsEachCardsCandidatesIndependent() = runBlocking {
        (1..40).map { seconds ->
            async(Dispatchers.Default) {
                repeat(20) {
                    val item = JSONObject().put("progress_text", "更新至第5话，18:00更新")
                        .put("watch_progress", "已观看至第2话 · 01:${seconds.toString().padStart(2, '0')}")
                    assertEquals(60L + seconds, BiliApiClient.followedBangumiProgressSeconds(item))
                }
            }
        }.awaitAll()
        Unit
    }

    @Test
    fun followedListReadsExplicitWatchTimeWithoutGuessingUnknownUnits() {
        assertEquals(123L, BiliApiClient.followedBangumiProgressSeconds(
            JSONObject().put("progress_text", "看到第5话 · 02:03")))
        assertEquals(3661L, BiliApiClient.followedBangumiProgressSeconds(
            JSONObject().put("progress", JSONObject().put("text", "看到第3话 · 1:01:01"))))
        assertNull(BiliApiClient.followedBangumiProgressSeconds(
            JSONObject().put("progress", JSONObject().put("last_time", 123000))))
        assertNull(BiliApiClient.followedBangumiProgressSeconds(
            JSONObject().put("progress_text", "更新至第5话，18:00更新")))
    }
    @Test
    fun parser_readsEpisodeCountBadgeAndEpisodeLabels() {
        val metadata = BiliApiClient.pgcSeasonCardMetadataFromResult(
            JSONObject(
                """
                {
                  "badge": "独家",
                  "episodes": [
                    {"id": 101, "index_show": "1", "duration": 120000},
                    {"id": 102, "index_show": "第2集", "duration": 121000}
                  ]
                }
                """.trimIndent(),
            ),
        )

        assertEquals(2, metadata.episodeCount)
        assertEquals("独播", metadata.badge)
        assertEquals(listOf("第1话", "第2集"), metadata.episodes.map { it.label })
        assertEquals(listOf(120L, 121L), metadata.episodes.map { it.durationSeconds })
    }

    @Test
    fun parser_fallsBackToExplicitEpisodeCountWhenEpisodesAreMissing() {
        val metadata = BiliApiClient.pgcSeasonCardMetadataFromResult(
            JSONObject()
                .put("ep_size", 24)
                .put("badge_info", JSONObject().put("text", "会员")),
        )

        assertEquals(24, metadata.episodeCount)
        assertEquals("大会员", metadata.badge)
    }
}
