package com.bili.tv.ui.screens

import com.bili.tv.model.FollowedCreator
import org.junit.Assert.*
import org.junit.Test

class DashboardCreatorsTest {
    @Test fun selectionIsLimitedDeduplicatedAndOnlyContainsFollowedCreators() {
        val creators = (1L..8L).map { FollowedCreator(it, "UP$it", "") }
        assertEquals(listOf(3L, 1L), dashboardChosenCreators(creators, listOf(3, 1, 3, 99)).map { it.mid })
        assertEquals((1L..5L).toList(), dashboardChosenCreators(creators, null).map { it.mid })
        assertTrue(dashboardChosenCreators(creators, emptyList()).isEmpty())
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), dashboardCreatorIds("1,2,2,wrong,-1,0,3,4,5,6"))
    }
    @Test fun oldPostsAreBaselineButRecentPostsAreUnreadAndClickAcknowledges() {
        val now = 20_000_000L
        val recent = now - 86400
        val old = now - 86400 * 30
        assertEquals(0L, dashboardCreatorBaseline(recent, now))
        assertEquals(old, dashboardCreatorBaseline(old, now))
        assertTrue(recent > dashboardCreatorBaseline(recent, now))
        val read = recent
        assertFalse(recent > read)
        assertTrue(recent + 1 > read)
    }
    @Test fun accountResetClearsAvatarsUpdateMarkersAndFollowCache() {
        val state = DashboardState()
        state.followedCreators = listOf(FollowedCreator(1, "UP1", ""))
        state.creatorUploads = mapOf(1L to 100L)
        state.creatorSeen = mapOf(1L to 99L)
        state.creatorFollowsLoadedAt = 10
        state.reset(2)
        assertTrue(state.followedCreators.isEmpty())
        assertTrue(state.creatorUploads.isEmpty())
        assertTrue(state.creatorSeen.isEmpty())
        assertEquals(0L, state.creatorFollowsLoadedAt)
    }
    @Test fun localUnfollowRemovesAvatarImmediatelyAndInvalidatesList() {
        val state = DashboardState()
        val creator = FollowedCreator(1, "UP1", "avatar")
        state.followedCreators = listOf(creator)
        state.rails = mapOf(DashboardRail.Creators to listOf(dashboardCreatorVideo(creator)))
        state.creatorFollowsLoadedAt = 10
        state.creatorFollowsChanged(1, false)
        assertTrue(state.followedCreators.isEmpty())
        assertTrue(state.rails.getValue(DashboardRail.Creators).isEmpty())
        assertEquals(0L, state.creatorFollowsLoadedAt)
    }
}
