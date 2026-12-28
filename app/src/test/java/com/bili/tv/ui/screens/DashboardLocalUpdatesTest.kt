package com.bili.tv.ui.screens

import com.bili.tv.model.FavoriteFolder
import com.bili.tv.model.FollowedCreator
import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Test

class DashboardLocalUpdatesTest {
    private fun video(id: Int) = VideoItem("BVlocal$id", "视频$id", "", "", "", "", "", 0, 0, "",
        aid = id.toLong(), bvid = "BVlocal$id", coverUrl = "cover$id", progressSeconds = 20, durationSeconds = 600)

    @Test fun watchLaterAddAndRemovalSurviveDelayedCloudAndEventuallyReconcile() {
        var now = 100L
        val local = DashboardLocalUpdates { now }
        local.membership(DashboardRail.Later, video(1), true)
        assertEquals(listOf(video(1)), local.videos(DashboardRail.Later, emptyList()))
        local.membership(DashboardRail.Later, video(1), false)
        assertTrue(local.videos(DashboardRail.Later, listOf(video(1))).isEmpty())
        now += 60_000
        assertEquals(listOf(video(1)), local.videos(DashboardRail.Later, listOf(video(1))))
    }

    @Test fun followedSeasonsKeepLatestCloudMetadataAndSeparateDrama() {
        val local = DashboardLocalUpdates()
        val season = video(1).copy(id = "ss1", seasonId = 1, isPgc = true)
        local.membership(DashboardRail.Bangumi, season, true)
        assertEquals(listOf(season), local.videos(DashboardRail.Bangumi, emptyList()))
        val updated = season.copy(title = "新标题", progressSeconds = 60)
        assertEquals(listOf(updated), local.videos(DashboardRail.Bangumi, listOf(updated)))
        local.membership(DashboardRail.Drama, season, false)
        assertTrue(local.videos(DashboardRail.Drama, listOf(season)).isEmpty())
        assertEquals(listOf(updated), local.videos(DashboardRail.Bangumi, listOf(updated)))
    }

    @Test fun favoriteCountsAndCoverReflectSuccessWithoutWaitingForCloud() {
        val local = DashboardLocalUpdates()
        val folders = listOf(FavoriteFolder(1, "收藏夹", 2, "old"), FavoriteFolder(2, "其他", 3))
        local.favorite(video(1), emptySet(), setOf(1), folders)
        val added = local.folders(folders)
        assertEquals(3, added[0].mediaCount)
        assertEquals("cover1", added[0].coverUrl)
        assertEquals(folders[1], added[1])
        local.favorite(video(1), setOf(1), emptySet(), added)
        val removed = local.folders(folders)
        assertEquals(2, removed[0].mediaCount)
        assertEquals("", removed[0].coverUrl)
        // Re-reading the same stale snapshot never reapplies the count delta.
        assertEquals(removed, local.folders(folders))
    }

    @Test fun creatorChangesRespectExplicitHomepageSelection() {
        val local = DashboardLocalUpdates()
        val first = FollowedCreator(1, "UP一", "avatar1")
        val second = FollowedCreator(2, "UP二", "avatar2")
        local.creator(first, false)
        local.creator(second, true)
        val result = local.creators(listOf(first))
        assertEquals(listOf(second), result)
        assertTrue(dashboardChosenCreators(result, listOf(1)).isEmpty())
        assertEquals(listOf(second), dashboardChosenCreators(result, null))
    }

    @Test fun localHistoryAndFollowedPlaybackReorderOnlyOnNewEntry() {
        val first = video(1).copy(watchedAt = 1)
        val second = video(2).copy(watchedAt = 2)
        val season = video(3).copy(id = "ss3", seasonId = 3, isPgc = true, seasonType = 1)
        val state = DashboardState().apply { reset(1)
            rails = mapOf(DashboardRail.Continue to listOf(second, first),
                DashboardRail.Bangumi to listOf(season.copy(id = "ss4", seasonId = 4), season))
        }
        state.recordLocalPlayback(first.copy(id = "BVlocal1-p2", partNumber = 2), 60_000, 600_000, false, 1)
        assertEquals(listOf(second.id, first.id), state.rails.getValue(DashboardRail.Continue).map { it.id })
        assertEquals(60L, state.rails.getValue(DashboardRail.Continue)[1].progressSeconds)
        state.recordLocalPlayback(season, 60_000, 600_000, false, 1)
        assertEquals(4L, state.rails.getValue(DashboardRail.Bangumi).first().seasonId)
        state.enter()
        assertEquals(3L, state.rails.getValue(DashboardRail.Bangumi).first().seasonId)
        assertEquals(3L, state.entryOrder(DashboardRail.Bangumi,
            listOf(season.copy(id = "ss4", seasonId = 4), season)).first().seasonId)
        assertEquals(60L, state.rails.getValue(DashboardRail.Continue).first().progressSeconds)
    }

    @Test fun completedLocalVideoCannotBeResurrectedByAnOldCloudHistory() {
        val old = video(1).copy(watchedAt = 1)
        val state = DashboardState().apply { reset(1); rails = mapOf(DashboardRail.Continue to listOf(old)) }
        state.recordLocalPlayback(old, 600_000, 600_000, true, 1)
        assertTrue(state.continuePreview(listOf(old)).isEmpty())
        state.enter()
        assertTrue(state.rails.getValue(DashboardRail.Continue).isEmpty())
    }

    @Test fun accountChangeClearsLocalStateAndRejectsOldCheckpointsAndMutations() {
        val state = DashboardState().apply { reset(1) }
        state.localMembership(DashboardRail.Later, video(1), true, 1)
        state.recordLocalPlayback(video(1), 60_000, 600_000, false, 1)
        state.reset(2)
        state.localMembership(DashboardRail.Later, video(1), true, 1)
        state.recordLocalPlayback(video(1), 60_000, 600_000, false, 1)
        state.enter()
        assertTrue(state.rails.isEmpty())
        assertTrue(state.localUpdates.videos(DashboardRail.Later, emptyList()).isEmpty())
    }
}
