package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Test

class HomeBangumiReturnTest {
    @Test fun localPlaybackOnlyPromotesOnEntryAndSurvivesStaleSnapshots() {
        val state = HomeScreenState()
        val cards = listOf(card(1), card(2), card(3))
        state.remoteStateState.value = HomeRemoteState(sections = listOf(HomeSection("我的追番", "", cards)))
        state.freezeBangumiOrder()
        state.recordBangumiPlayback(card(3), 8000, 0)
        assertEquals(cards, state.orderedBangumiSnapshot(cards))
        state.enterBangumi()
        assertEquals(listOf(3L, 1L, 2L), state.orderedBangumiSnapshot(cards).map(VideoItem::seasonId))
        assertEquals(listOf(3L, 1L, 2L), state.remoteStateState.value.sections.first().videos.map(VideoItem::seasonId))
        state.freezeBangumiOrder()
        state.recordBangumiPlayback(card(2), 9000, 0)
        assertEquals(listOf(3L, 1L, 2L), state.orderedBangumiSnapshot(cards).map(VideoItem::seasonId))
        state.resetFocusForRootEntry(HomeTab.Bangumi)
        assertEquals(listOf(2L, 1L, 3L), state.orderedBangumiSnapshot(cards).map(VideoItem::seasonId))
        assertEquals(listOf(1L, 3L), state.orderedBangumiSnapshot(listOf(card(1), card(3))).map(VideoItem::seasonId))
    }

    @Test fun localPlaybackIgnoresZeroProgressAndPreviousAccount() {
        val state = HomeScreenState()
        val cards = listOf(card(1), card(2))
        state.recordBangumiPlayback(card(2), 8000, 0)
        state.startBangumiSession(1)
        state.recordBangumiPlayback(card(2), 8000, 0)
        state.recordBangumiPlayback(card(2), 0, 1)
        state.enterBangumi()
        assertEquals(cards, state.orderedBangumiSnapshot(cards))
    }
    @Test
    fun returnKeepsOrderWhileUpdatingProgressAndRemovingUnfollowedCards() {
        val state = HomeScreenState()
        val cards = listOf(card(1), card(2), card(3))
        state.remoteStateState.value = HomeRemoteState(sections = listOf(HomeSection("我的追番", "", cards)))
        state.freezeBangumiOrder()
        val updated = cards[2].copy(progressSeconds = 90)
        val remote = listOf(updated, cards[0], card(4))
        val retained = state.orderedBangumiSnapshot(remote)
        assertEquals(listOf(1L, 3L, 4L), retained.map(VideoItem::seasonId))
        assertEquals(90L, retained[1].progressSeconds)
        state.resetFocusForRootEntry(HomeTab.Bangumi)
        assertEquals(remote, state.orderedBangumiSnapshot(remote))
        state.freezeBangumiOrder()
        state.enterBangumi()
        assertEquals(remote, state.orderedBangumiSnapshot(remote))
    }

    @Test
    fun returnSkipsRequestsButExplicitReloadAndTabEntryStillRequest() {
        assertFalse(shouldRequestHomeBangumiRefresh(false, true))
        assertTrue(shouldRequestHomeBangumiRefresh(false, false))
        assertTrue(shouldRequestHomeBangumiRefresh(true, true))
    }

    private fun card(id: Long) = VideoItem(
        id = "ss$id", title = "番剧$id", subtitle = "", description = "", duration = "剧集",
        category = "番剧", views = "", accentStart = 0, accentEnd = 0, videoUrl = "",
        seasonId = id, isPgc = true,
    )
}
