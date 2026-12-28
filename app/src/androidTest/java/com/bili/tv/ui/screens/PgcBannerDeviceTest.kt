package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.PgcBannerCategory
import com.bili.tv.data.PgcWebBanner
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PgcBannerDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun video(i: Int) = VideoItem("ss$i", "测试作品$i", "", "", "", "", "", 0, 0, "", seasonId = i.toLong(), isPgc = true)
    private fun state(tab: HomeTab) = HomeScreenState().apply {
        seed(this, tab)
        val categories = if (tab == HomeTab.Bangumi) listOf(PgcBannerCategory.ANIME, PgcBannerCategory.GUOCHUANG)
            else listOf(PgcBannerCategory.MOVIE, PgcBannerCategory.TV, PgcBannerCategory.VARIETY, PgcBannerCategory.DOCUMENTARY)
        (if (tab == HomeTab.Bangumi) bangumiBanner else cinemaBanner).apply {
            items = (0..7).map { PgcWebBanner(categories[it % categories.size], "", video(100 + it)) }
            attempted = true
        }
    }
    private fun seed(state: HomeScreenState, tab: HomeTab) {
        state.loadedContentKey = "${tab.name}:0:0:1"
        state.loadedTab = tab
        state.remoteStateState.value = HomeRemoteState(loading = false, hasMore = false,
            sections = (0..7).map { section -> HomeSection("测试栏目$section", "",
                (1..5).map { video(section * 5 + it) }, viewAllCategory = PgcIndexCategory.MOVIE) })
    }
    private fun remote(code: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        android.os.SystemClock.sleep(180)
        compose.waitForIdle()
    }
    private fun focus(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
    }
    private fun assertWholeBannerVisible() {
        val banner = compose.onNodeWithTag("pgc-banner-open").fetchSemanticsNode().boundsInRoot
        val root = compose.onNodeWithTag("banner-test-root").fetchSemanticsNode().boundsInRoot
        val tabs = compose.onNodeWithTag("home-floating-tabs").fetchSemanticsNode().boundsInRoot
        assertTrue("Artwork must be fully inside viewport", banner.top >= root.top && banner.bottom <= root.bottom)
        assertEquals("Artwork begins at the top of the page", root.top, banner.top, 1f)
        assertEquals("Artwork reaches the left content edge", root.left, banner.left, 1f)
        assertEquals("Artwork reaches the right content edge", root.right, banner.right, 1f)
        val controls = compose.onNodeWithTag("pgc-banner-category").fetchSemanticsNode().boundsInRoot
        assertTrue("Banner controls remain below the floating tabs", controls.top >= tabs.bottom)
    }

    @Test fun animeSwitchesRestoresDetailAndReturnsThroughBannerToTabs() = navigation(HomeTab.Bangumi)
    @Test fun cinemaSwitchesRestoresDetailAndReturnsThroughBannerToTabs() = navigation(HomeTab.Cinema)

    @Test fun delayedAnimeBannerKeepsSectionAndFocusInPlace() = delayedBanner(HomeTab.Bangumi)
    @Test fun delayedCinemaBannerKeepsSectionAndFocusInPlace() = delayedBanner(HomeTab.Cinema)

    private fun delayedBanner(tab: HomeTab) {
        val state = state(tab)
        val banner = if (tab == HomeTab.Bangumi) state.bangumiBanner else state.cinemaBanner
        val items = banner.items
        banner.items = emptyList()
        banner.loading = true
        compose.setContent { BiliTheme {
            HomeScreen(state, PgcPlaybackState(), {}, {}, {}, tab, {})
        } }
        focus(tab.title)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        val target = compose.onNodeWithTag("pgc-banner-open")
        target.assertIsFocused().assertIsDisplayed()
        val before = target.fetchSemanticsNode().boundsInRoot
        val section = compose.onNode(hasText("测试栏目0") and hasClickAction())
        val sectionBefore = section.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { banner.items = items; banner.loading = false }
        repeat(12) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            assertEquals(before, target.fetchSemanticsNode().boundsInRoot)
            assertEquals(sectionBefore, section.fetchSemanticsNode().boundsInRoot)
            target.assertIsFocused()
        }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        section.assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        target.assertIsFocused().assertIsDisplayed()
    }

    @Test fun cameraFollowsVisibleRowsAndHeadersWithoutReversing() {
        val state = state(HomeTab.Bangumi)
        state.remoteStateState.value = HomeRemoteState(loading = false, hasMore = false, sections = listOf(
            HomeSection("我的追番", "", (1..5).map(::video)),
            HomeSection("番剧推荐", "", (6..10).map(::video), viewAllCategory = PgcIndexCategory.BANGUMI),
            HomeSection("国创推荐", "", (11..15).map(::video), viewAllCategory = PgcIndexCategory.GUOCHUANG),
        ))
        val viewport = state.focusState(HomeTab.Bangumi)
        compose.setContent { BiliTheme {
            HomeScreen(state, PgcPlaybackState(), {}, {}, {}, HomeTab.Bangumi, {})
        } }
        compose.onNodeWithTag("home-section-list").performScrollToIndex(1)
        focus("测试作品1")
        fun scrollPosition() = viewport.firstVisibleItemIndex * 1_000_000L + viewport.firstVisibleItemScrollOffset
        val header = compose.onNode(hasText("番剧推荐") and hasClickAction())
        val row = compose.onNode(hasText("测试作品1") and hasClickAction())
        var normalizedPosition: Long? = null
        var rowTop: Float? = null
        repeat(4) {
            val beforeDown = scrollPosition()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.waitUntil(5000) {
                compose.onAllNodes(hasText("番剧推荐") and hasClickAction() and isFocused())
                    .fetchSemanticsNodes().isNotEmpty()
            }
            header.assertIsFocused().assertIsDisplayed()
            val afterDown = scrollPosition()
            assertTrue("Down must move the camera forward even for a visible target", afterDown > beforeDown)
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.waitUntil(5000) {
                compose.onAllNodes(hasText("测试作品1") and hasClickAction() and isFocused())
                    .fetchSemanticsNodes().isNotEmpty()
            }
            row.assertIsFocused().assertIsDisplayed()
            assertTrue("Up must move the camera backward", scrollPosition() < afterDown)
            if (normalizedPosition == null) {
                normalizedPosition = scrollPosition()
                rowTop = row.fetchSemanticsNode().boundsInRoot.top
            } else {
                assertEquals(normalizedPosition, scrollPosition())
                assertEquals(rowTop!!, row.fetchSemanticsNode().boundsInRoot.top, 1f)
            }
        }
    }

    @Test fun cinemaOpeningShowsFirstRowTitlesAndSubtitlesWithoutScrolling() {
        val state = state(HomeTab.Cinema)
        state.remoteStateState.value = HomeRemoteState(loading = false, hasMore = false, sections = listOf(
            HomeSection("正在热播", "", (1..5).map { video(it).copy(
                title = "影视首排很长的作品标题用于验证两行文字显示$it",
                subtitle = "这是首排底部说明$it",
            ) }),
            HomeSection("电影热播", "", (6..10).map(::video), viewAllCategory = PgcIndexCategory.MOVIE),
        ))
        compose.setContent { BiliTheme {
            Box(Modifier.fillMaxSize().padding(start = 68.dp)) {
                Box(Modifier.fillMaxSize().testTag("banner-test-root")) {
                    HomeScreen(state, PgcPlaybackState(), {}, {}, {}, HomeTab.Cinema, {})
                }
            }
        } }
        focus("影视")
        val root = compose.onNodeWithTag("banner-test-root").fetchSemanticsNode().boundsInRoot
        for (i in 1..5) {
            val subtitle = compose.onNodeWithText("这是首排底部说明$i", useUnmergedTree = true)
            subtitle.assertIsDisplayed()
            val bottom = with(compose.density) { subtitle.getUnclippedBoundsInRoot().bottom.toPx() }
            assertTrue("The complete subtitle must fit with bottom breathing room ($i: $bottom / ${root.bottom})", bottom <= root.bottom - 4f)
            assertTrue("The first row must align near the bottom", bottom >= root.bottom - with(compose.density) { 24.dp.toPx() })
        }
        compose.onNode(hasText("电影热播") and hasClickAction()).assertIsNotDisplayed()
        assertEquals(0, state.focusState(HomeTab.Cinema).firstVisibleItemIndex)
        assertEquals(0, state.focusState(HomeTab.Cinema).firstVisibleItemScrollOffset)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("pgc-banner-open").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("影视首排很长的作品标题用于验证两行文字显示1") and hasClickAction()).assertIsFocused()
        assertTrue("Entering the row must move the camera with focus",
            state.focusState(HomeTab.Cinema).firstVisibleItemIndex > 0 || state.focusState(HomeTab.Cinema).firstVisibleItemScrollOffset > 0)
    }

    private fun navigation(tab: HomeTab) {
        val state = state(tab)
        val banner = if (tab == HomeTab.Bangumi) state.bangumiBanner else state.cinemaBanner
        val viewport = state.focusState(tab)
        var child by mutableStateOf(false)
        var opened = ""
        compose.setContent { BiliTheme {
            Box(Modifier.fillMaxSize().testTag("banner-test-root")) {
                if (child) FocusButton("返回横幅", { child = false })
                else HomeScreen(state, PgcPlaybackState(), {}, {}, {}, tab, {},
                    onViewDetail = { opened = it.id; child = true })
            }
        } }
        focus(tab.title)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("pgc-banner-open").assertIsFocused()
        assertWholeBannerVisible()
        remote(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(7, banner.index)
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(0, banner.index)
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
        val before = banner.items
        val expected = banner.items[3].video.id
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(expected, opened)
        focus("返回横幅")
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5000) { !viewport.restoreVideoFocus }
        compose.onNodeWithTag("pgc-banner-open").assertIsFocused()
        assertEquals(3, banner.index)
        assertEquals(before, banner.items)
        assertWholeBannerVisible()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("测试栏目0") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("测试作品1") and hasClickAction()).assertIsFocused()
        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.waitUntil(5000) { !viewport.viewportAtTop }
        for (step in 0..25) {
            if (viewport.bannerSelected) break
            remote(KeyEvent.KEYCODE_DPAD_UP)
        }
        compose.onNodeWithTag("pgc-banner-open").assertIsFocused()
        assertWholeBannerVisible()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(hasText(tab.title) and hasClickAction()).assertIsFocused().assertIsDisplayed()
    }

    @Test fun failedFirstBannerDoesNotBlockSections() {
        val state = state(HomeTab.Cinema)
        state.cinemaBanner.items = emptyList()
        state.cinemaBanner.error = "故障样例"
        compose.setContent { BiliTheme {
            HomeScreen(state, PgcPlaybackState(), {}, {}, {}, HomeTab.Cinema, {})
        } }
        focus("影视")
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("pgc-banner-open").assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("测试栏目0") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("pgc-banner-open").assertIsFocused()
    }

    @Test fun refreshFailurePreservesBatchAndSelectedArtwork() {
        MockWebServer().use { server ->
            repeat(4) { server.enqueue(MockResponse().setBody("{\"code\":-500}")) }
            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val state = state(HomeTab.Cinema)
                val before = state.cinemaBanner.items
                state.cinemaBanner.index = 3
                state.cinemaBanner.refresh++
                compose.setContent { BiliTheme { HomeScreen(state, PgcPlaybackState(), {}, {}, {}, HomeTab.Cinema, {}) } }
                compose.waitUntil(8000) { state.cinemaBanner.error != null && !state.cinemaBanner.loading }
                assertEquals(before, state.cinemaBanner.items)
                assertEquals(3, state.cinemaBanner.index)
                focus("影视")
                remote(KeyEvent.KEYCODE_DPAD_DOWN)
                compose.onNodeWithTag("pgc-banner-open").assertIsFocused().assertIsDisplayed()
            } finally { BiliApiClient.apiBaseOverride = previous }
        }
    }
}
