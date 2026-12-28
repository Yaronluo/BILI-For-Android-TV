package com.bili.tv.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeBangumiEmptyStateTest {

    private val emptyBangumi = HomeSection(
        title = "我的追番",
        subtitle = "",
        videos = emptyList(),
    )

    @Test
    fun loggedInEmptyFollowedShowsHaveAnExplicitHomeState() {
        assertTrue(shouldShowHomeBangumiEmptyState(emptyBangumi, loggedIn = true))
    }

    @Test
    fun loggedOutEmptyFollowedShowsKeepTheLoginPrompt() {
        assertFalse(shouldShowHomeBangumiEmptyState(emptyBangumi, loggedIn = false))
    }

    @Test
    fun failedFollowedShowsRequestIsNotMaskedAsAnEmptyState() {
        val failed = emptyBangumi.copy(error = "请求失败")

        assertFalse(shouldShowHomeBangumiEmptyState(failed, loggedIn = true))
    }

    @Test
    fun loadingFollowedShowsIsNotPresentedAsAnEmptyResult() {
        assertFalse(shouldShowHomeBangumiEmptyState(emptyBangumi.copy(loading = true), loggedIn = true))
    }
}
