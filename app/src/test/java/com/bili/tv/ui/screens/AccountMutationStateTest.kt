package com.bili.tv.ui.screens

import com.bili.tv.model.*
import org.junit.Assert.*
import org.junit.Test

class AccountMutationStateTest {
    private fun video(id: String) = VideoItem(id, id, "", "", "", "", "", 0, 0, "", aid = id.toLong())
    private fun resource(id: String) = FavoriteResource(id, id, "", FavoriteResource.Kind.VIDEO,
        FavoriteResource.Status.PLAYABLE, "", video(id))

    @Test fun favoriteRemovalUpdatesRetainedFolderWithoutReorderingOtherCards() {
        val state = MineScreenState()
        state.favoriteFoldersState.value = listOf(FavoriteFolder(7, "收藏夹", 3), FavoriteFolder(8, "其他", 9))
        state.selectedFolderState.value = state.favoriteFoldersState.value.first()
        state.favoriteResourcesState.value = listOf(resource("1"), resource("2"), resource("3"))
        state.favoriteTotalCountState.intValue = 3
        state.favoriteFolderLastCloudSyncAtState.value = mapOf(7L to 100, 8L to 200)
        state.applyLocalFavoriteChange(video("2"), setOf(7), emptySet())
        assertEquals(listOf("1", "3"), state.favoriteResourcesState.value.map { it.key })
        assertEquals(2, state.favoriteTotalCountState.intValue)
        assertEquals(2, state.selectedFolderState.value!!.mediaCount)
        assertEquals(mapOf(8L to 200L), state.favoriteFolderLastCloudSyncAtState.value)
        assertTrue(state.favoritesCloudDirtyState.value)
    }

    @Test fun favoriteAdditionAndUnchangedSelectionKeepExistingOrderAndCounts() {
        val state = MineScreenState()
        state.favoriteFoldersState.value = listOf(FavoriteFolder(7, "收藏夹", 1))
        state.selectedFolderState.value = state.favoriteFoldersState.value.first()
        state.favoriteTotalCountState.intValue = 1
        state.favoriteResourcesState.value = listOf(resource("1"))
        state.applyLocalFavoriteChange(video("2"), emptySet(), setOf(7))
        state.applyLocalFavoriteChange(video("2"), setOf(7), setOf(7))
        assertEquals(listOf("1", "2"), state.favoriteResourcesState.value.map { it.video!!.id })
        assertEquals(2, state.favoriteTotalCountState.intValue)
    }

    @Test fun unfollowRemovesRetainedCreatorAndForcesNextReconciliation() {
        val state = FollowedCreatorsScreenState()
        state.creatorsState.value = listOf(FollowedCreator(1, "甲", ""), FollowedCreator(2, "乙", ""))
        state.lastSuccessfulAtMs = 100
        state.applyLocalFollowChange(1, false)
        assertEquals(listOf(2L), state.creatorsState.value.map { it.mid })
        assertEquals(0L, state.lastSuccessfulAtMs)
        assertEquals(1, state.reloadKeyState.intValue)
    }
}
