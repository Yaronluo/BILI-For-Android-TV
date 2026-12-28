package com.bili.tv.data

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PgcWebBannerTest {
    private fun item(link: String, id: Long = 0) = JSONObject()
        .put("title", "作品$id").put("link", link).put("season_id", id)
        .put("cover", "//i0.hdslb.com/bfs/banner.png")
        .put("big_cover", "https://i0.hdslb.com/bfs/large.png")

    private fun root(vararg items: JSONObject) = JSONObject().put("code", 0).put("data",
        JSONObject().put("modules", JSONArray().put(JSONObject().put("style", "web_banner_v3")
            .put("items", JSONArray(items.toList())))))

    @Test fun usesLargeArtworkAndExactEpisodeWhileKeepingSeasonIdentity() {
        val parsed = parsePgcWebBanners(root(item("https://www.bilibili.com/bangumi/play/ep123?from=web", 45)), PgcBannerCategory.GUOCHUANG).single()
        assertEquals("https://i0.hdslb.com/bfs/large.png", parsed.imageUrl)
        assertEquals(123L, parsed.video.epId)
        assertEquals(45L, parsed.video.seasonId)
        assertEquals(4, parsed.video.seasonType)
        assertTrue(parsed.video.isPgc)
        assertEquals("", parsed.video.seasonLandscapeCoverUrl)
    }

    @Test fun acceptsSeasonAndEpisodeLinksWithoutSeasonMetadata() {
        val parsed = parsePgcWebBanners(root(
            item("//www.bilibili.com/bangumi/play/ss88"),
            item("https://www.bilibili.com/bangumi/play/ep99").removeLarge(),
        ), PgcBannerCategory.MOVIE)
        assertEquals(listOf("ss88", "ep99"), parsed.map { it.video.id })
        assertEquals(99L, parsed.last().video.epId)
        assertEquals("https://i0.hdslb.com/bfs/banner.png", parsed.last().imageUrl)
    }

    private fun JSONObject.removeLarge() = apply { remove("big_cover") }

    @Test fun rejectsCampaignsCollectionsArchivesUntrustedHostsAndMalformedTargets() {
        val links = listOf("https://www.bilibili.com/blackboard/abc", "https://www.bilibili.com/bangumi/list/sl1",
            "https://www.bilibili.com/video/BV1abc", "https://evil.example/bangumi/play/ss1",
            "https://www.bilibili.com/bangumi/play/ss0", "https://www.bilibili.com/bangumi/play/ss12suffix")
        assertTrue(parsePgcWebBanners(root(*links.map { item(it, 7) }.toTypedArray()), PgcBannerCategory.TV).isEmpty())
    }

    private fun group(category: PgcBannerCategory, count: Int) = parsePgcWebBanners(
        root(*(1..count).map { item("https://www.bilibili.com/bangumi/play/ss${category.ordinal * 100 + it}") }.toTypedArray()), category)

    @Test fun animeChoosesFourPerCategoryAndAlternatesWithoutRepeats() {
        val groups = listOf(group(PgcBannerCategory.ANIME, 7), group(PgcBannerCategory.GUOCHUANG, 7))
        val selected = selectPgcWebBanners(groups, Random(42))
        assertEquals(8, selected.size)
        assertEquals(List(4) { listOf(PgcBannerCategory.ANIME, PgcBannerCategory.GUOCHUANG) }.flatten(), selected.map { it.category })
        assertEquals(8, selected.map { it.video.id }.distinct().size)
        assertNotEquals(selectPgcWebBanners(groups, Random(1)), selectPgcWebBanners(groups, Random(2)))
    }

    @Test fun cinemaChoosesTwoOfEachAndMissingEntriesAreNotDuplicated() {
        val categories = listOf(PgcBannerCategory.MOVIE, PgcBannerCategory.TV, PgcBannerCategory.VARIETY, PgcBannerCategory.DOCUMENTARY)
        val selected = selectPgcWebBanners(categories.map { group(it, 6) }, Random(3))
        assertEquals(categories + categories, selected.map { it.category })
        val short = selectPgcWebBanners(listOf(group(PgcBannerCategory.MOVIE, 1), emptyList()), Random(3))
        assertEquals(1, short.size)
    }

    @Test fun requestsTheChannelBannerExperimentForAnimeButNotCinema() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(root(item("//www.bilibili.com/bangumi/play/ss123")).toString()))
            server.enqueue(MockResponse().setBody(root(item("//www.bilibili.com/bangumi/play/ss456")).toString()))
            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                assertEquals(1, BiliApiClient.pgcWebBanners(PgcBannerCategory.ANIME).size)
                assertEquals(1, BiliApiClient.pgcWebBanners(PgcBannerCategory.MOVIE).size)
                assertEquals(
                    "/pgc/page/web/v3?name=anime&abtest_key=ogv_channel_page_26_9&abtest_result=1",
                    server.takeRequest().path,
                )
                assertEquals("/pgc/page/web/v2?name=movie", server.takeRequest().path)
            } finally { BiliApiClient.apiBaseOverride = previous }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun businessFailureDoesNotBecomeAnEmptySuccess() {
        parsePgcWebBanners(JSONObject().put("code", -403), PgcBannerCategory.TV)
    }
}
