package com.bili.tv.ui.screens

import com.bili.tv.data.BiliApiClient
import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Test

class DetailSeriesReturnTest {
    @Test fun firstLoadPublishesBasicSeriesWithoutWaitingForSupplementaryMetadata() {
        val state = DetailScreenState()
        val fresh = page(listOf(card("ss2")))
        assertEquals(fresh, state.cachePageForSeriesRefresh(fresh))
        assertEquals(fresh, state.page)
    }

    @Test fun returnKeepsCompleteCardsWhileRefreshIsPendingAndReusesTheirMetadata() {
        val state = DetailScreenState()
        val complete = card("ss2").copy(
            danmaku = "12345", rating = "9.5", officialSubtitle = "官方副标题",
            subtitle = "官方副标题", description = "官方副标题",
        )
        state.page = page(listOf(complete))
        val refresh = state.cachePageForSeriesRefresh(page(listOf(card("ss2"))))
        // This snapshot must remain complete even if leaving cancels the refresh task.
        assertEquals(listOf(complete), state.page!!.series)
        assertEquals(listOf(complete), refresh.series)
    }

    @Test fun refreshUsesNewValuesAndMembershipWithoutSharingMetadataBetweenCards() {
        val state = DetailScreenState()
        state.page = page(listOf(
            card("ss2").copy(danmaku = "100", officialSubtitle = "旧副标题", rating = "9.0"),
            card("ss3").copy(danmaku = "200", officialSubtitle = "其他作品", rating = "8.0"),
        ))
        val refresh = state.cachePageForSeriesRefresh(page(listOf(
            card("ss4"),
            card("ss2").copy(danmaku = "0", officialSubtitle = "新副标题", rating = "9.5"),
        )))
        assertEquals(listOf("ss2", "ss3"), state.page!!.series.map { it.id })
        assertEquals(listOf("ss4", "ss2"), refresh.series.map { it.id })
        assertEquals("", refresh.series.first().danmaku)
        assertEquals("", refresh.series.first().officialSubtitle)
        assertEquals("0", refresh.series.last().danmaku)
        assertEquals("新副标题", refresh.series.last().subtitle)
        assertEquals("9.5", refresh.series.last().rating)
        state.page = state.page!!.copy(series = refresh.series)
        assertEquals(refresh.series, state.page!!.series)
    }

    private fun page(series: List<VideoItem>) = BiliApiClient.PgcDetailPage(
        video = card("ss1"), episodes = emptyList(), series = series,
        stats = BiliApiClient.PgcDetailStats(),
    )

    private fun card(id: String) = VideoItem(
        id, "作品$id", "", "", "", "番剧", "", 0L, 0L, "",
        seasonId = id.removePrefix("ss").toLong(), isPgc = true,
    )
}
