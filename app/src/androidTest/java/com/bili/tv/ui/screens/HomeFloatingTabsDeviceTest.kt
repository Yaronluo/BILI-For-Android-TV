package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeFloatingTabsDeviceTest {
    @Test fun popularAllCapsuleDownEntersSubnav() = popularCapsuleDown(com.bili.tv.data.PopularSection.All)
    @Test fun popularWeeklyCapsuleDownEntersSubnav() = popularCapsuleDown(com.bili.tv.data.PopularSection.Weekly)
    @Test fun popularPreciousCapsuleDownEntersSubnav() = popularCapsuleDown(com.bili.tv.data.PopularSection.Precious)
    @Test fun popularRankingCapsuleDownEntersSubnav() = popularCapsuleDown(com.bili.tv.data.PopularSection.Ranking)

    private fun popularCapsuleDown(section: com.bili.tv.data.PopularSection) {
        fun remoteStep(key: Int) {
            remote(key)
            // Let the frame-confirmed entry coroutine finish before reversing direction.
            android.os.SystemClock.sleep(180)
            compose.waitForIdle()
        }
        val state = HomeScreenState()
        state.popular.section = section
        state.popular.snapshot().apply {
            page = com.bili.tv.data.PopularPage((1..60).map(::video))
            loading = false
        }
        compose.setContent { BiliTheme {
            CompositionLocalProvider(com.bili.tv.ui.LocalRouteActive provides false) {
                HomeScreen(state, PgcPlaybackState(), {}, {}, {}, HomeTab.Popular, {})
            }
        } }
        remoteStep(KeyEvent.KEYCODE_DPAD_DOWN)
        focus("热门")
        repeat(3) {
            compose.onNode(hasText("热门") and hasClickAction()).assertIsFocused()
            remoteStep(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText(section.title) and hasClickAction()).assertIsFocused().assertIsDisplayed()
            val root = compose.onNodeWithTag("home-floating-tabs").fetchSemanticsNode().boundsInRoot
            val control = compose.onNode(hasText(section.title) and hasClickAction()).fetchSemanticsNode().boundsInRoot
            assertTrue("Section must be completely below the home capsule", control.top >= root.bottom)
            remoteStep(KeyEvent.KEYCODE_DPAD_UP)
        }
        remoteStep(KeyEvent.KEYCODE_DPAD_DOWN)
        repeat(3) { if (state.popular.snapshot().focus.focusedVideoId == null) remoteStep(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertTrue("Section Down must reach a first-row card", state.popular.snapshot().focus.focusedVideoId != null)
        repeat(6) { remoteStep(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.onNode(hasText(section.title) and hasClickAction()).assertIsNotDisplayed()
        assertTrue(state.popular.snapshot().focus.firstVisibleItemIndex > 0)
        for (step in 0 until 30) {
            if (compose.onNode(hasText("热门") and hasClickAction()).fetchSemanticsNode().config
                    .getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Focused) { false }) break
            remoteStep(KeyEvent.KEYCODE_DPAD_UP)
        }
        compose.onNode(hasText("热门") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        remoteStep(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText(section.title) and hasClickAction()).assertIsFocused().assertIsDisplayed()
    }
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
    }

    private fun remoteToTop(viewport: HomeTabFocusState) {
        // Scroll/focus transfers span frames. Stop on the actual target instead of
        // assuming a fixed burst of key presses all completed their transfers.
        for (step in 0 until 30) {
            if (viewport.selectedTabIsFocused) break
            remote(KeyEvent.KEYCODE_DPAD_UP)
            android.os.SystemClock.sleep(120)
            compose.waitForIdle()
        }
    }

    private fun focus(text: String) {
        compose.onNode(hasText(text) and hasClickAction())
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
    }

    private fun video(index: Int) = VideoItem(
        "BVfixture$index", "胶囊视频$index", "作者", "简介", "", "", "", 0, 0, "",
    )

    @Test fun emptyFailedFeedKeepsCapsuleAndDownCanReachRetry() {
        val state = HomeScreenState().apply {
            loadedContentKey = "Recommended:0:0:1"
            loadedTab = HomeTab.Recommended
            remoteStateState.value = HomeRemoteState(loading = false, error = "胶囊失败样例", hasMore = false)
            focusState(HomeTab.Recommended).viewportAtTop = false
        }
        compose.setContent { BiliTheme {
            HomeScreen(state, PgcPlaybackState(), {}, {}, {}, HomeTab.Recommended, {})
        } }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("home-floating-tabs").assertIsDisplayed()
        focus("推荐")
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("重试") and hasClickAction()).assertIsFocused().assertIsDisplayed()
    }

    @Test fun mainDashboardHidesWhileBrowsingRailsAndRevealsAtHero() {
        val state = HomeScreenState().apply {
            dashboard.reset(0)
            dashboard.pageLoaded = true
            dashboard.pageRevision = 0
            dashboard.highlights = listOf(video(99))
            dashboard.bannerLoadedAt = System.currentTimeMillis()
        }
        val viewport = state.focusState(HomeTab.Main)
        compose.setContent { BiliTheme {
            CompositionLocalProvider(com.bili.tv.ui.LocalRouteActivation provides
                com.bili.tv.ui.RouteActivation(reason = com.bili.tv.ui.RouteActivationReason.BACK_RESTORE)) {
            HomeScreen(state, PgcPlaybackState(), {}, {}, {}, HomeTab.Main, {},
                localHistory = (1..12).map { video(it).copy(
                    progressSeconds = 30, durationSeconds = 100, watchedAt = it.toLong()) })
            }
        } }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("home-floating-tabs").assertIsDisplayed()
        compose.waitUntil(5000) { state.dashboard.rails[DashboardRail.Continue]?.size == 12 }
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasTestTag("dashboard-hero")))
            .performScrollToIndex(1)
        focus("胶囊视频12")
        compose.waitUntil(5000) { !viewport.viewportAtTop }
        compose.onNodeWithTag("home-floating-tabs").assertIsNotDisplayed()
        remoteToTop(viewport)
        compose.waitUntil(5000) { viewport.viewportAtTop }
        compose.onNodeWithTag("home-floating-tabs").assertIsDisplayed()
        compose.onNode(hasText("主页") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
        compose.waitUntil(5000) { viewport.viewportAtTop }
        compose.onNodeWithTag("home-floating-tabs").assertIsDisplayed()
        assertTrue("Focusing the lower detail button must keep the hero title visible",
            compose.onNodeWithTag("dashboard-hero-title").fetchSemanticsNode().boundsInRoot.top >= 0f)
    }

    @Test fun overlayHidesOnScrollRestoresWithDetailAndRevealsOnDpadUp() {
        val state = HomeScreenState().apply {
            loadedContentKey = "Recommended:0:0:1"
            loadedTab = HomeTab.Recommended
            remoteStateState.value = HomeRemoteState(loading = false, videos = (1..60).map(::video), hasMore = false)
        }
        val viewport = state.focusState(HomeTab.Recommended)
        var child by mutableStateOf(false)
        var opened = ""
        compose.setContent { BiliTheme {
            Box(Modifier.fillMaxSize().testTag("home-test-root")) {
                if (child) FocusButton("返回胶囊首页", { child = false })
                else HomeScreen(state, PgcPlaybackState(),
                    onOpenVideo = { opened = it.title; viewport.restoreVideoFocus = true; child = true },
                    onOpenMyBangumi = {}, onOpenPgcIndex = {},
                    selectedTab = HomeTab.Recommended, onSelectedTab = {})
            }
        } }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("home-floating-tabs").assertIsDisplayed()
        val root = compose.onNodeWithTag("home-test-root").fetchSemanticsNode().boundsInRoot
        val pill = compose.onNodeWithTag("home-floating-tabs").fetchSemanticsNode().boundsInRoot
        assertTrue("Capsule must stay compact over the banner", pill.width < root.width * .3f)
        assertEquals("Capsule centers in the viewport", root.center.x, pill.center.x, 3f)
        focus("胶囊视频1")
        repeat(7) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.waitUntil(5000) { !viewport.viewportAtTop }
        compose.onNodeWithTag("home-floating-tabs").assertIsNotDisplayed()
        val savedIndex = viewport.firstVisibleItemIndex
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        focus("返回胶囊首页")
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5000) { !viewport.restoreVideoFocus }
        compose.onNode(hasText(opened) and hasClickAction()).assertIsFocused()
        assertEquals(savedIndex, viewport.firstVisibleItemIndex)
        compose.onNodeWithTag("home-floating-tabs").assertIsNotDisplayed()
        remoteToTop(viewport)
        compose.waitUntil(5000) { viewport.viewportAtTop }
        compose.onNodeWithTag("home-floating-tabs").assertIsDisplayed()
        compose.onNode(hasText("推荐") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Down from the centered capsule must enter a visible first-row card: ${viewport.focusedVideoId}",
            viewport.focusedVideoId in (1..4).map { "BVfixture$it" })
        compose.onNode(hasText("胶囊视频${viewport.focusedVideoId!!.removePrefix("BVfixture")}") and hasClickAction())
            .assertIsFocused().assertIsDisplayed()
    }

    @Test fun bangumiAndCinemaRevealFromTheirScrolledSections() {
        val state = HomeScreenState()
        var selected by mutableStateOf(HomeTab.Bangumi)
        fun seed(tab: HomeTab) {
            state.loadedContentKey = "${tab.name}:0:0:1"
            state.loadedTab = tab
            state.remoteStateState.value = HomeRemoteState(loading = false, hasMore = false,
                sections = (0..11).map { section ->
                    HomeSection("胶囊栏目$section", "", (1..5).map { video(section * 5 + it) })
                })
        }
        seed(selected)
        compose.setContent { BiliTheme {
            HomeScreen(state, PgcPlaybackState(), {}, {}, {}, selected,
                onSelectedTab = { seed(it); selected = it })
        } }
        for (tab in listOf(HomeTab.Bangumi, HomeTab.Cinema)) {
            if (selected != tab) { focus(tab.title); remote(KeyEvent.KEYCODE_DPAD_CENTER) }
            compose.onNodeWithTag("home-floating-tabs").assertIsDisplayed()
            focus("胶囊视频1")
            repeat(6) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
            compose.waitUntil(5000) { !state.focusState(tab).viewportAtTop }
            compose.onNodeWithTag("home-floating-tabs").assertIsNotDisplayed()
            remoteToTop(state.focusState(tab))
            compose.waitUntil(5000) { state.focusState(tab).viewportAtTop }
            compose.onNodeWithTag("home-floating-tabs").assertIsDisplayed()
            compose.onNode(hasText(tab.title) and hasClickAction()).assertIsFocused()
        }
    }

    @Test fun bangumiPlaybackReturnKeepsFocusAndTabReentryPromotesLocalSeason() {
        val state = HomeScreenState()
        val cards = (1..5).map { video(it).copy(id = "ss$it", seasonId = it.toLong(), isPgc = true) }
        var selected by mutableStateOf(HomeTab.Bangumi)
        var playing by mutableStateOf<VideoItem?>(null)
        var activation by mutableStateOf(com.bili.tv.ui.RouteActivation(10, com.bili.tv.ui.RouteActivationReason.BACK_RESTORE))
        val pgc = PgcPlaybackState()
        fun seed(tab: HomeTab) {
            state.loadedContentKey = "${tab.name}:0:0:1"
            state.loadedTab = tab
            state.loadedSessionRevision = 0
            state.remoteStateState.value = HomeRemoteState(loading = false, hasMore = false,
                sections = if (tab == HomeTab.Bangumi) listOf(HomeSection("我的追番", "", state.orderedBangumiSnapshot(cards))) else emptyList())
        }
        seed(selected)
        compose.setContent { BiliTheme {
            CompositionLocalProvider(com.bili.tv.ui.LocalRouteActivation provides activation) {
                if (playing == null) HomeScreen(state, pgc, { playing = it }, {}, {}, selected,
                    onSelectedTab = { seed(it); selected = it })
                else {
                    androidx.activity.compose.BackHandler {
                        state.recordBangumiPlayback(playing!!, 8000, 0)
                        activation = com.bili.tv.ui.RouteActivation(activation.sequence + 1, com.bili.tv.ui.RouteActivationReason.BACK_RESTORE)
                        playing = null
                    }
                    FocusButton("测试番剧播放", {})
                }
            }
        } }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        focus("胶囊视频3")
        val before = compose.onNode(hasText("胶囊视频3") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(3L, playing?.seasonId) }
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5000) { !state.focusState(HomeTab.Bangumi).restoreVideoFocus }
        compose.onNode(hasText("胶囊视频3") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        val after = compose.onNode(hasText("胶囊视频3") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertEquals(before, after)
        compose.runOnIdle { assertEquals(cards, state.remoteStateState.value.sections.first().videos) }
        remoteToTop(state.focusState(HomeTab.Bangumi))
        focus("推荐"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
        focus("番剧"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(listOf(3L, 1L, 2L, 4L, 5L), state.remoteStateState.value.sections.first().videos.map { it.seasonId }) }
        focus("胶囊视频3")
        compose.onNode(hasText("胶囊视频3") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        val promoted = compose.onNode(hasText("胶囊视频3") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertTrue("Recent season must occupy the first column", promoted.left < before.left)
    }
}
