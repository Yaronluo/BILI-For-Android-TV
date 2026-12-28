package com.bili.tv.ui.screens

import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Test

class AccountCollectionsFocusTest {
    private fun video(id: Int) = VideoItem("ss$id", "剧$id", "", "", "", "电视剧", "", 0, 0, "", seasonId = id.toLong(), seasonType = 5)
    @Test fun dramaReturnTargetUsesItsOwnPosterRowKeys() {
        val target = bangumiFocusTarget((1..12).map(::video), "ss9", "drama")!!
        assertEquals("drama-row-ss6", target.rowKey)
        assertEquals(3, target.itemIndex)
        assertEquals(5, target.itemCount)
    }
    @Test fun invalidWatchLaterItemCanBeSelectedAfterRemoval() {
        val resources = (1..6).map { FavoriteResource(it.toString(), "视频", "", FavoriteResource.Kind.VIDEO, FavoriteResource.Status.INVALID, "失效", null) }
        val target = resourceFocusTarget("watchlater", resources, "6")!!
        assertEquals("watchlater-row-5", target.rowKey)
        assertEquals(1, target.itemIndex)
    }
    @Test fun dramaFollowDoesNotModifyBangumi() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(video(1).copy(seasonType = 1))
        state.applyLocalDramaFollowChange(video(2), true)
        assertEquals(listOf(1L), state.followedBangumiState.value.map { it.seasonId })
        assertEquals(listOf(2L), state.followedDramaState.value.map { it.seasonId })
        state.applyLocalDramaFollowChange(video(2), false)
        assertTrue(state.followedDramaState.value.isEmpty())
    }
    @Test fun followLabelsRespectAnimeAndFilmTypes() {
        assertEquals("追番", pgcFollowLabel(1)); assertEquals("追番", pgcFollowLabel(4))
        listOf(2, 3, 5, 7).forEach { assertEquals("追剧", pgcFollowLabel(it)) }
    }
    @Test fun staleDramaMembershipCannotUndoSuccessfulUnfollow() {
        val state = MineScreenState()
        state.followedDramaState.value = listOf(video(1), video(2))
        state.applyLocalDramaFollowChange(video(2), false)
        state.acceptDramaSnapshot(listOf(video(1), video(2)), true)
        assertEquals(listOf(1L), state.followedDramaState.value.map { it.seasonId })
        state.acceptDramaSnapshot(listOf(video(1)), true)
        state.clearDrama()
        state.acceptDramaSnapshot(listOf(video(2)), true)
        assertEquals(listOf(2L), state.followedDramaState.value.map { it.seasonId })
    }
}
