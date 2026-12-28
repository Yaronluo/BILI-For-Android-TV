package com.bili.tv.ui.screens

import com.bili.tv.data.*
import org.junit.Assert.*
import org.junit.Test

class PopularRefreshStateTest {
    @Test fun cacheExpiryMatchesEachCatalogAndIncludesBoundary() {
        val start = 100_000L
        for ((section, ttl) in listOf(PopularSection.All to 300_000L,
            PopularSection.Ranking to 600_000L, PopularSection.Precious to 21_600_000L,
            PopularSection.Weekly to 21_600_000L)) {
            assertEquals(ttl, popularRefreshTtlMs(section))
            assertFalse(shouldRefreshTvContent(start, start + ttl - 1, popularRefreshTtlMs(section)))
            assertTrue(shouldRefreshTvContent(start, start + ttl, popularRefreshTtlMs(section)))
        }
    }

    @Test fun newestSeriesAdvancesButExplicitHistoryDoesNot() {
        val state = PopularFeedState()
        state.acceptSeriesList(listOf(PopularSeries(393, "393"), PopularSeries(392, "392")))
        assertEquals(393, state.series)
        state.acceptSeriesList(listOf(PopularSeries(394, "394"), PopularSeries(393, "393"), PopularSeries(392, "392")))
        assertEquals(394, state.series)
        state.selectSeries(392)
        state.acceptSeriesList(listOf(PopularSeries(395, "395"), PopularSeries(394, "394"), PopularSeries(392, "392")))
        assertEquals(392, state.series)
        state.selectSeries(395)
        state.acceptSeriesList(listOf(PopularSeries(396, "396"), PopularSeries(395, "395")))
        assertEquals(396, state.series)
    }
}
