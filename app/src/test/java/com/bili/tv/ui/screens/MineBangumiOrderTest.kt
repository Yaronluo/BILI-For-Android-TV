package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MineBangumiOrderTest {
    @Test
    fun sharedCompleteSnapshotCannotMoveCardsBeforeTheFirstPlaybackCheckpoint() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(season("A", 11), season("B", 22), season("C", 33))
        state.freezeBangumiOrder()
        state.acceptBangumiSnapshot(listOf(season("B", 22), season("C", 33), season("A", 11)), true, 100)
        assertEquals(listOf(11L, 22L, 33L), state.followedBangumiState.value.map(VideoItem::seasonId))
    }

    @Test
    fun partialSnapshotAndMetadataKeepThePlaybackReturnOrderEvenWithoutATimestamp() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(season("A", 11), season("B", 22), season("C", 33))
        state.freezeBangumiOrder()
        state.acceptBangumiSnapshot(listOf(season("C", 33), season("B", 22).copy(progressSeconds = 123)), false, 0)
        assertEquals(listOf(11L, 22L, 33L), state.followedBangumiState.value.map(VideoItem::seasonId))
        assertEquals(123L, state.followedBangumiState.value[1].progressSeconds)
    }

    @Test
    fun playbackReturnDefersReorderUntilRealEntryAndLaterMetadataKeepsTheNewOrder() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(season("A", 11), season("B", 22), season("C", 33))
        state.freezeBangumiOrder()
        state.recordPlayback(episode(22, 201), 60_000, 1_200_000, false, 1, 1)
        state.acceptBangumiSnapshot(listOf(season("B", 22), season("A", 11), season("C", 33)), true, 100)
        state.applyPendingBangumiReorder()
        assertEquals(listOf(11L, 22L, 33L), state.followedBangumiState.value.map(VideoItem::seasonId))
        assertEquals(22L, state.pendingBangumiReorderSeasonId)
        state.resetFocusForRootEntry(MineSection.BANGUMI)
        state.applyPendingBangumiReorder()
        assertEquals(listOf(22L, 11L, 33L), state.followedBangumiState.value.map(VideoItem::seasonId))
        state.acceptBangumiSnapshot(listOf(season("A", 11), season("B", 22).copy(progressSeconds = 70), season("C", 33)), true, 100)
        assertEquals(listOf(22L, 11L, 33L), state.followedBangumiState.value.map(VideoItem::seasonId))
        assertEquals(70L, state.followedBangumiState.value.first().progressSeconds)
        // Even a later complete response with a new timestamp must not undo the entry's reorder.
        state.acceptBangumiSnapshot(listOf(season("A", 11), season("B", 22), season("C", 33)), true, 200)
        assertEquals(listOf(22L, 11L, 33L), state.followedBangumiState.value.map(VideoItem::seasonId))
    }
    @Test
    fun playbackKeepsBangumiOrderUntilTheTabIsEnteredAgain() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(
            season(id = "A", seasonId = 11L),
            season(id = "B", seasonId = 22L),
            season(id = "C", seasonId = 33L),
        )

        state.recordPlayback(
            video = episode(seasonId = 22L, episodeId = 201L),
            positionMs = 60_000L,
            durationMs = 1_200_000L,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1L,
        )

        // Player return only updates playback state; it must not move the card.
        assertEquals(listOf("A", "B", "C"), state.followedBangumiState.value.map(VideoItem::id))

        // Switching away does not expose a reorder. It is committed when Bangumi is entered.
        state.resetFocusForTabSwitch(MineSection.HISTORY)
        assertEquals(listOf("A", "B", "C"), state.followedBangumiState.value.map(VideoItem::id))

        state.resetFocusForTabSwitch(MineSection.BANGUMI)
        assertEquals(
            "Tab 切换只重置焦点，排序由进入后的刷新流程提交",
            listOf("A", "B", "C"),
            state.followedBangumiState.value.map(VideoItem::id),
        )
        state.applyPendingBangumiReorder()
        assertEquals(listOf("B", "A", "C"), state.followedBangumiState.value.map(VideoItem::id))
        assertNull("entry boundary must consume the pending reorder", state.pendingBangumiReorderSeasonId)
    }

    @Test
    fun acknowledgedBangumiRefreshPreservesOrderUntilEntryCommitsReorder() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(
            season(id = "A", seasonId = 11L),
            season(id = "B", seasonId = 22L),
            season(id = "C", seasonId = 33L),
        )

        state.recordPlayback(
            video = episode(seasonId = 22L, episodeId = 201L),
            positionMs = 60_000L,
            durationMs = 1_200_000L,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1L,
        )

        // The server has already moved B to the front, but a report acknowledgement while the
        // player is returning must update cards without changing the saved viewport's order.
        state.followedBangumiState.value = state.mergeBangumiRemoteSnapshot(
            listOf(
                season(id = "B-server", seasonId = 22L),
                season(id = "A-server", seasonId = 11L),
                season(id = "C-server", seasonId = 33L),
            ),
        )
        assertEquals(listOf(11L, 22L, 33L), state.followedBangumiState.value.map(VideoItem::seasonId))
        assertEquals(22L, state.pendingBangumiReorderSeasonId)

        // Only an actual Tab/root entry is allowed to expose the delayed reorder.
        state.applyPendingBangumiReorder()
        assertEquals(listOf(22L, 11L, 33L), state.followedBangumiState.value.map(VideoItem::seasonId))
    }

    @Test
    fun rootBangumiEntryAlsoCommitsPendingReorder() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(
            season(id = "A", seasonId = 11L),
            season(id = "B", seasonId = 22L),
        )
        state.recordPlayback(
            video = episode(seasonId = 22L, episodeId = 201L),
            positionMs = 1L,
            durationMs = 1_000L,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1L,
        )

        state.resetFocusForRootEntry(MineSection.BANGUMI)
        state.applyPendingBangumiReorder()

        assertEquals(listOf("B", "A"), state.followedBangumiState.value.map(VideoItem::id))
    }

    @Test
    fun playbackOfUnfollowedSeasonDoesNotCreateBangumiReorder() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(season(id = "A", seasonId = 11L))

        state.recordPlayback(
            video = episode(seasonId = 22L, episodeId = 201L),
            positionMs = 1L,
            durationMs = 1_000L,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1L,
        )
        state.resetFocusForTabSwitch(MineSection.BANGUMI)
        state.applyPendingBangumiReorder()

        assertEquals(listOf("A"), state.followedBangumiState.value.map(VideoItem::id))
        assertNull(state.pendingBangumiReorderSeasonId)
    }

    @Test
    fun localFollowAddsCardImmediatelyAndMarksCloudSnapshotDirty() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(season(id = "A", seasonId = 11L))

        state.applyLocalBangumiFollowChange(season(id = "new", seasonId = 44L), following = true)

        assertEquals(listOf("ss44", "A"), state.followedBangumiState.value.map(VideoItem::id))
        assertEquals(true, state.bangumiCloudDirtyState.value)
    }

    @Test
    fun staleCloudSnapshotDoesNotEraseLocalFollowUntilItIsConfirmed() {
        val state = MineScreenState()
        state.applyLocalBangumiFollowChange(season(id = "new", seasonId = 44L), following = true)

        val stale = state.mergeBangumiRemoteSnapshot(
            listOf(season(id = "A", seasonId = 11L)),
        )
        assertEquals(listOf("ss44", "A"), stale.map(VideoItem::id))
        assertEquals(true, state.bangumiCloudDirtyState.value)

        val confirmed = state.mergeBangumiRemoteSnapshot(
            listOf(
                season(id = "ss44", seasonId = 44L),
                season(id = "A", seasonId = 11L),
            ),
        )
        assertEquals(listOf("ss44", "A"), confirmed.map(VideoItem::id))
        assertEquals(false, state.bangumiCloudDirtyState.value)
    }

    @Test
    fun localUnfollowRemovesCardUntilCloudSnapshotConfirmsIt() {
        val state = MineScreenState()
        state.followedBangumiState.value = listOf(
            season(id = "A", seasonId = 11L),
            season(id = "B", seasonId = 22L),
        )

        state.applyLocalBangumiFollowChange(season(id = "B", seasonId = 22L), following = false)
        assertEquals(listOf("A"), state.followedBangumiState.value.map(VideoItem::id))
        assertEquals(true, state.bangumiCloudDirtyState.value)

        val stale = state.mergeBangumiRemoteSnapshot(
            listOf(
                season(id = "A", seasonId = 11L),
                season(id = "B", seasonId = 22L),
            ),
        )
        assertEquals(listOf("A"), stale.map(VideoItem::id))
        assertEquals(true, state.bangumiCloudDirtyState.value)

        val confirmed = state.mergeBangumiRemoteSnapshot(
            listOf(season(id = "A", seasonId = 11L)),
        )
        assertEquals(listOf("A"), confirmed.map(VideoItem::id))
        assertEquals(false, state.bangumiCloudDirtyState.value)
    }

    private fun season(id: String, seasonId: Long) = VideoItem(
        id = id,
        title = "番剧 $id",
        subtitle = "看到第1话",
        description = "",
        duration = "剧集",
        category = "我的追番",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        seasonId = seasonId,
        isPgc = true,
    )

    private fun episode(seasonId: Long, episodeId: Long) = season(
        id = "season-$seasonId-episode-$episodeId",
        seasonId = seasonId,
    ).copy(epId = episodeId, subtitle = "第2话")
}
