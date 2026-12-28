package com.bili.tv.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTabVisibilityTest {
    @Test
    fun showHomeTab_keepsEveryTab() {
        assertEquals(HomeTab.entries, homeTabs(showHomeTab = true))
    }

    @Test
    fun hideHomeTab_removesOnlyTheHomeTab() {
        val tabs = homeTabs(showHomeTab = false)

        assertFalse(HomeTab.Main in tabs)
        assertTrue(tabs.containsAll(listOf(
            HomeTab.Recommended,
            HomeTab.Popular,
            HomeTab.Bangumi,
            HomeTab.Cinema,
        )))
        assertEquals(HomeTab.entries.size - 1, tabs.size)
    }

    @Test
    fun hidingHomeStartsOnRecommendedWhileTheDefaultStillStartsOnHome() {
        assertEquals(HomeTab.Main, initialHomeTab(showHomeTab = true))
        assertEquals(HomeTab.Recommended, initialHomeTab(showHomeTab = false))
    }
}
