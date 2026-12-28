package com.bili.tv.ui.screens

import com.bili.tv.data.BiliApiClient
import com.bili.tv.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DashboardCatalogTest {
    private fun card(id: Int) = VideoItem("ss$id", "作品$id", "", "", "", "番剧", "", 0, 0, "",
        seasonId = id.toLong(), seasonType = 1, progressSeconds = 300, durationSeconds = 1000, genreTags = listOf("恋爱"))

    @Test fun failedDetailsRetainSixOfficialCatalogueCovers() = runBlocking {
        val candidates = (1..6).map { card(it).copy(seasonLandscapeCoverUrl = "official-$it") }
        val result = dashboardResolveSelections(candidates, emptyList(), emptyList(), emptyMap(), 1) { emptyList() }
        assertEquals(6, result.size)
        assertEquals(candidates.map { it.seasonId }.toSet(), result.map { it.video.seasonId }.toSet())
        assertTrue(result.all { it.reason.kind == DashboardHighlightReasonKind.Discovery })
    }

    @Test fun exhaustedSingleFranchiseStillProducesSixDifferentSeasons() = runBlocking {
        val candidates = (1..6).map { card(it).copy(seasonLandscapeCoverUrl = "official-$it", pgcSeriesId = 1) }
        val result = dashboardResolveSelections(candidates, emptyList(), emptyList(), emptyMap(), 1) { it }
        assertEquals(6, result.size)
        assertEquals(6, result.map { it.video.seasonId }.distinct().size)
    }

    @Test fun detailResolutionStopsAfterFirstSmallBatchWhenSixWorksAreReady() = runBlocking {
        val sizes = mutableListOf<Int>()
        val candidates = (1..60).map { card(it).copy(seasonLandscapeCoverUrl = "official-$it") }
        val result = dashboardResolveSelections(candidates, emptyList(), emptyList(), emptyMap(), 1) {
            sizes += it.size; it
        }.map { it.video }
        assertEquals(listOf(DASHBOARD_ENRICH_BATCH), sizes)
        assertEquals(6, result.size)
    }

    @Test fun missingArtworkExpandsInSmallBatchesUntilEnoughOfficialCoversExist() = runBlocking {
        val sizes = mutableListOf<Int>()
        val result = dashboardResolveSelections((1..60).map(::card), emptyList(), emptyList(), emptyMap(), 1) { batch ->
            sizes += batch.size
            batch.map { if (it.seasonId > 14) it.copy(seasonLandscapeCoverUrl = "official") else it }
        }.map { it.video }
        assertEquals(listOf(DASHBOARD_ENRICH_BATCH), sizes)
        assertEquals(6, result.size)
        assertTrue(result.all { it.seasonId > 14 })
    }

    @Test fun resolutionKeepsGoingWhileTheResolvedBatchIsInsideTheSeriesWindow() = runBlocking {
        val sizes = mutableListOf<Int>()
        val candidates = (1..60).map { card(it).copy(seasonLandscapeCoverUrl = "official-$it") }
        // Series identity only arrives with the season detail: 1..30 all belong to a franchise shown at round 5.
        val result = dashboardResolveSelections(candidates, emptyList(), emptyList(), emptyMap(), 6,
            mapOf(900L to 5L)) { batch ->
            sizes += batch.size
            batch.map { if (it.seasonId <= 30) it.copy(pgcSeriesId = 900) else it }
        }.map { it.video }
        assertEquals(listOf(DASHBOARD_ENRICH_BATCH, DASHBOARD_ENRICH_REFILL), sizes)
        assertEquals(DASHBOARD_HIGHLIGHT_COUNT, result.size)
        assertTrue(result.all { it.seasonId > 30 })
    }

    @Test fun samplingCanReachDeepCatalogPagesWithoutTopRankCap() {
        val pages = (1L..300L).flatMap { dashboardCatalogSamplePages(100_000, it, 7, 1) }
        assertTrue(pages.all { it in 2..5000 })
        assertTrue(pages.any { it > 4500 })
        assertTrue(pages.distinct().size > 200)
        assertEquals(listOf(1), dashboardCatalogSamplePages(0, 1, 1, 2))
        assertEquals(listOf(1), dashboardCatalogSamplePages(20, 1, 1, 2))
        assertEquals(listOf(2), dashboardCatalogSamplePages(21, 1, 1, 2))
    }
    @Test fun wholeCatalogAndGenreQueriesKeepFilterAndInterleaveDeepWorks() = runBlocking {
        val requests = mutableListOf<Triple<Int, Int, Map<String, String>>>()
        val filter = mapOf("style_id" to "123")
        val result = dashboardCatalogSample(2, filter, 2, 42) { type, page, filters ->
            requests += Triple(type, page, filters)
            BiliApiClient.PgcIndexResultPage(if (page == 1) listOf(card(1), card(2)) else listOf(card(50 + page), card(1)),
                page, page == 1, 10_000)
        }
        assertEquals(3, requests.size)
        assertEquals(1, requests.first().second)
        val deepPages = requests.drop(1).map { it.second }
        assertEquals(DASHBOARD_CATALOG_SAMPLE_PAGES, deepPages.distinct().size)
        assertTrue(deepPages.all { it in 2..500 })
        assertTrue(requests.all { it.first == 2 && it.third == filter })
        // Sampled shelves lead the result; the fixed popular head only fills what they leave.
        assertTrue(result.first().seasonId > 50)
        assertEquals(deepPages.map { 50L + it }, result.map { it.seasonId }.filter { it > 50 })
        assertEquals(listOf(1L, 2L), result.map { it.seasonId }.filter { it <= 50 })
        assertEquals(2 + deepPages.size, result.size)
    }
    @Test fun everyLaunchOpensDifferentDeepShelves() {
        val shelves = (1L..40L).map { round -> dashboardCatalogSamplePages(10_000, round, 7, DASHBOARD_CATALOG_SAMPLE_PAGES) }
        assertTrue(shelves.all { it.size == DASHBOARD_CATALOG_SAMPLE_PAGES })
        assertTrue(shelves.all { shelf -> shelf.distinct().size == shelf.size })
        assertTrue(shelves.flatten().all { it in 2..500 })
        assertTrue(shelves.distinct().size > 30)
        // The same launch always opens the same shelves.
        assertEquals(shelves.first(), dashboardCatalogSamplePages(10_000, 1, 7, DASHBOARD_CATALOG_SAMPLE_PAGES))
        // A catalogue with a single page ignores deep sampling instead of requesting nothing.
        assertEquals(listOf(1), dashboardCatalogSamplePages(20, 3, 7, 2))
    }
    @Test fun deepPageFailureRetainsHeadAndSmallCatalogNeedsOnlyOneRequest() = runBlocking {
        val result = dashboardCatalogSample(1, emptyMap(), 2, 1) { _, page, _ ->
            if (page > 1) error("temporary failure")
            BiliApiClient.PgcIndexResultPage(listOf(card(1)), 1, true, 400)
        }
        assertEquals(listOf(1L), result.map { it.seasonId })
        var calls = 0
        dashboardCatalogSample(1, emptyMap(), 2, 1) { _, _, _ ->
            calls++; BiliApiClient.PgcIndexResultPage(listOf(card(1)), 1, false, 1)
        }
        assertEquals(1, calls)
    }
    @Test(expected = CancellationException::class) fun cancellationIsNeverTurnedIntoFallback() = runBlocking {
        dashboardCatalogSample(1, emptyMap(), 2, 1) { _, page, _ ->
            if (page > 1) throw CancellationException("account changed")
            BiliApiClient.PgcIndexResultPage(listOf(card(1)), 1, true, 400)
        }
        Unit
    }
    @Test fun genreQueryUsesEachAccountsTasteAndOfficialOptionInsteadOfHardcodedPureLove() {
        val conditions = BiliApiClient.PgcIndexConditions(listOf(BiliApiClient.PgcIndexFilter("style_id", "风格",
            listOf(BiliApiClient.PgcIndexOption("-1", "全部"), BiliApiClient.PgcIndexOption("1", "恋爱"),
                BiliApiClient.PgcIndexOption("2", "悬疑"), BiliApiClient.PgcIndexOption("3", "漫画改")))), emptyList())
        assertEquals("1", dashboardCatalogGenreFilter(conditions, listOf(card(1)), emptyList(), 1)!!.second.keyword)
        assertEquals("2", dashboardCatalogGenreFilter(conditions, listOf(card(2).copy(genreTags = listOf("悬疑"))), emptyList(), 1)!!.second.keyword)
        assertNull(dashboardCatalogGenreFilter(conditions, emptyList(), emptyList(), 1))
        assertNull(dashboardCatalogGenreFilter(conditions, listOf(card(3).copy(genreTags = listOf("漫画改"))), emptyList(), 1))
    }
}
