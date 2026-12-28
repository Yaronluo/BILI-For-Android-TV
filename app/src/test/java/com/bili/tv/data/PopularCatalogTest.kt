package com.bili.tv.data

import org.junit.Assert.*
import org.junit.Test

class PopularCatalogTest {
    private val archive = """{"bvid":"BVtest","title":"测试","duration":125,"owner":{"name":"作者"},"stat":{"view":12345},"rcmd_reason":{"content":"每周推荐语"},"achievement":"经典入选理由"}"""

    @Test fun leavingPgcRankCannotApplyItsSeasonTypeToArchiveCatalogs() {
        val body = """{"code":0,"data":{"list":[$archive,${archive.replace("BVtest", "BVsecond")}]}}"""
        for (section in listOf(PopularSection.All, PopularSection.Weekly, PopularSection.Precious)) {
            for (previousSeasonType in listOf(1, 2, 3, 4, 5, 7)) {
                val page = BiliApiClient.decodePopularCatalog(body, section, previousSeasonType)
                assertEquals(listOf("BVtest", "BVsecond"), page.videos.map { it.id })
                assertTrue(page.videos.none { it.isPgc })
                assertEquals(2, page.videos.map { it.id }.distinct().size)
            }
        }
    }

    @Test fun pgcRanksPreferHorizontalArtworkAndKeepPortraitForDetails() {
        for (seasonType in listOf(1, 2, 3, 4, 5, 7)) {
            val body = """{"code":0,"data":{"list":[{"season_id":123,"title":"剧集","cover":"//example.com/poster.jpg","ss_horizontal_cover":"//example.com/horizontal.jpg","new_ep":{"cover":"//example.com/episode.jpg"}}]}}"""
            val video = BiliApiClient.decodePopularCatalog(body, PopularSection.Ranking, seasonType).videos.single()
            assertEquals("https://example.com/horizontal.jpg", video.landscapeCoverUrl)
            assertEquals("https://example.com/poster.jpg", video.coverUrl)
            val withoutHorizontal = body.replace("\"ss_horizontal_cover\":\"//example.com/horizontal.jpg\",", "")
            assertEquals("https://example.com/episode.jpg", BiliApiClient.decodePopularCatalog(
                withoutHorizontal, PopularSection.Ranking, seasonType).videos.single().landscapeCoverUrl)
        }
    }

    @Test fun weeklyUsesOfficialReasonAndLabelWithoutPaging() {
        val page = BiliApiClient.decodePopularCatalog("""{"code":0,"data":{"list":[$archive],"config":{"label":"第393期"},"reminder":"每周五更新"}}""", PopularSection.Weekly)
        assertEquals("每周推荐语", page.videos.single().popularReason)
        assertEquals("第393期", page.label)
        assertEquals("每周五更新", page.note)
        assertFalse(page.hasMore)
        assertEquals(0, page.videos.single().popularRank)
    }

    @Test fun preciousUsesAchievementAndRankingKeepsServerOrder() {
        val body = """{"code":0,"data":{"list":[$archive,${archive.replace("BVtest", "BVsecond")}]}}"""
        assertEquals("经典入选理由", BiliApiClient.decodePopularCatalog(body, PopularSection.Precious).videos.first().popularReason)
        val rank = BiliApiClient.decodePopularCatalog(body, PopularSection.Ranking)
        assertEquals(listOf("BVtest", "BVsecond"), rank.videos.map { it.id })
        assertEquals(listOf(1, 2), rank.videos.map { it.popularRank })
        assertFalse(rank.hasMore)
    }

    @Test fun popularHonorsNoMoreAndPgcRankUsesSeasonIdentity() {
        val popular = BiliApiClient.decodePopularCatalog("""{"code":0,"data":{"list":[$archive],"no_more":true}}""", PopularSection.All)
        assertFalse(popular.hasMore)
        val pgc = BiliApiClient.decodePopularCatalog("""{"code":0,"result":{"list":[{"season_id":123,"title":"番剧","rating":"8.8分","new_ep":{"index_show":"更新至第12话"},"stat":{"view":12000}}],"note":"官方榜单"}}""", PopularSection.Ranking, 1)
        assertEquals(123L, pgc.videos.single().seasonId)
        assertTrue(pgc.videos.single().isPgc)
        assertEquals("更新至第12话", pgc.videos.single().duration)
        assertEquals("官方榜单", pgc.note)
    }

    @Test fun riskControlIsAnErrorRatherThanEmptyOrRecommendationFallback() {
        assertThrows(BiliApiException::class.java) {
            BiliApiClient.decodePopularCatalog("""{"code":-352,"message":"风控"}""", PopularSection.Weekly)
        }
    }
}
