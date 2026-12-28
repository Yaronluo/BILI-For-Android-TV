package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.*
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PopularControlsDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
        android.os.SystemClock.sleep(160)
    }
    private fun tab(title: String) = compose.onNode(hasContentDescription(title) and
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
    private fun focus(title: String) {
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        tab(title).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
    }
    private fun fixture(section: PopularSection = PopularSection.All, active: Boolean = false): HomeScreenState {
        val state = HomeScreenState()
        PopularSection.entries.forEach { entry ->
            state.popular.section = entry
            val categories = if (entry == PopularSection.Ranking) popularRankingCategories else listOf(popularRankingCategories.first())
            categories.forEach { category ->
                state.popular.category = category
                state.popular.snapshot().page = PopularPage((1..24).map { index ->
                    VideoItem("fixture$index", "热门样例$index", "UP主", "", "01:23", "", "", 0L, 0L, "")
                }, note = if (entry == PopularSection.All) "综合说明" else if (entry == PopularSection.Ranking) "排行榜说明" else "")
                state.popular.snapshot().loadedRequestKey = "0:0:0"
                state.popular.snapshot().lastSuccessfulAtMs = if (entry == PopularSection.All) System.currentTimeMillis() else 0L
            }
        }
        state.popular.category = popularRankingCategories.first()
        state.popular.section = section
        compose.setContent { BiliTheme { CompositionLocalProvider(LocalRouteActive provides active) {
            HomeScreen(state, PgcPlaybackState(), {}, {}, {}, HomeTab.Popular, {})
        } } }
        return state
    }

    private fun refreshVisibleSnapshot(state: HomeScreenState) {
        // Reproduce the real refresh's loading, header-height change and viewport revision.
        // No network timing or fixture session setup can hide a focus detach in this check.
        val snapshot = state.popular.snapshot()
        val initialTop = tab(state.popular.section.title).fetchSemanticsNode().boundsInRoot.top
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { snapshot.loading = true }
            compose.mainClock.advanceTimeByFrame()
            tab(state.popular.section.title).assertIsFocused()
            compose.runOnIdle {
                snapshot.page = snapshot.page!!.copy(note = "刷新后的说明")
                snapshot.focus.firstVisibleItemIndex = 0
                snapshot.focus.firstVisibleItemScrollOffset = 0
                snapshot.focus.rootViewportRevision++
                snapshot.loading = false
            }
            repeat(12) {
                compose.mainClock.advanceTimeByFrame()
                val control = tab(state.popular.section.title).assertIsFocused().assertIsDisplayed()
                assertEquals("Refresh frame must retain the controls viewport", initialTop,
                    control.fetchSemanticsNode().boundsInRoot.top, 1f)
            }
        } finally { compose.mainClock.autoAdvance = true }
        compose.waitForIdle()
    }

    @Test fun switchingPreciousAndRankingKeepsControlsAtTheSameHeightAndFocused() {
        val state = fixture()
        focus("综合热门")
        val initial = tab("排行榜").fetchSemanticsNode().boundsInRoot.top
        remote(KeyEvent.KEYCODE_DPAD_RIGHT); remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(3) {
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(PopularSection.Precious, state.popular.section)
            refreshVisibleSnapshot(state)
            tab("入站必刷").assertIsFocused().assertIsDisplayed()
            assertEquals("Precious must not move the viewport", initial, tab("排行榜").fetchSemanticsNode().boundsInRoot.top, 1f)
            remote(KeyEvent.KEYCODE_DPAD_RIGHT); remote(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(PopularSection.Ranking, state.popular.section)
            refreshVisibleSnapshot(state)
            tab("排行榜").assertIsFocused().assertIsDisplayed()
            assertEquals("Ranking must not move the viewport", initial, tab("排行榜").fetchSemanticsNode().boundsInRoot.top, 1f)
            remote(KeyEvent.KEYCODE_DPAD_LEFT)
        }
    }

    @Test fun rankingDownEntersSelectedCategoryAndKeepsViewportStable() {
        val state = fixture(PopularSection.Ranking)
        focus("排行榜")
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        tab("全站").assertIsFocused().assertIsDisplayed()
        val top = tab("全站").fetchSemanticsNode().boundsInRoot.top
        repeat(3) {
            remote(KeyEvent.KEYCODE_DPAD_UP)
            tab("排行榜").assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            tab("全站").assertIsFocused().assertIsDisplayed()
            assertEquals(top, tab("全站").fetchSemanticsNode().boundsInRoot.top, 1f)
        }
        // Recompose the selected filter after horizontal browsing has disposed it.
        popularRankingCategories.drop(1).forEach { _ -> remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(popularRankingCategories.last(), state.popular.category)
        popularRankingCategories.drop(1).forEach { _ -> remote(KeyEvent.KEYCODE_DPAD_LEFT) }
        remote(KeyEvent.KEYCODE_DPAD_UP)
        tab("排行榜").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        tab(popularRankingCategories.last().title).assertIsFocused().assertIsDisplayed()
        assertEquals(popularRankingCategories.last(), state.popular.category)
    }

    @Test fun rankingDownKeepsVisibleSelectedCategoryAtTheSameHorizontalPosition() {
        fixture(PopularSection.Ranking)
        focus("排行榜")
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        var previousIndex = 0
        for (index in listOf(5, 16)) {
            repeat(index - previousIndex) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            val title = popularRankingCategories[index].title
            val expected = tab(title).assertIsFocused().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            repeat(3) {
                remote(KeyEvent.KEYCODE_DPAD_UP)
                tab("排行榜").assertIsFocused()
                compose.mainClock.autoAdvance = false
                try {
                    InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    // Check intermediate frames too: a jump and subsequent correction must
                    // not pass merely because the final viewport happens to be restored.
                    repeat(24) { frame ->
                        compose.mainClock.advanceTimeByFrame()
                        val node = tab(title).assertIsDisplayed()
                        val bounds = node.fetchSemanticsNode().boundsInRoot
                        assertEquals("Down must preserve the horizontal viewport", expected.left, bounds.left, 1f)
                        assertEquals("Down must preserve the vertical viewport", expected.top, bounds.top, 1f)
                        if (frame >= 3) node.assertIsFocused()
                    }
                } finally { compose.mainClock.autoAdvance = true }
                compose.waitForIdle()
            }
            previousIndex = index
        }
    }

    @Test fun rankingCategoriesScrollWithFocusInBothDirectionsAndReturnFromCards() {
        val state = fixture(PopularSection.Ranking)
        focus("排行榜")
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        tab("全站").assertIsFocused().assertIsDisplayed()
        val top = tab("全站").fetchSemanticsNode().boundsInRoot.top
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        fun assertVisible(title: String) {
            val node = tab(title).assertIsFocused().assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue("$title must be completely visible", bounds.left >= root.left && bounds.right <= root.right)
            assertEquals("horizontal navigation must keep vertical position", top, bounds.top, 1f)
        }
        popularRankingCategories.drop(1).forEach { category ->
            remote(KeyEvent.KEYCODE_DPAD_RIGHT); assertVisible(category.title)
        }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(popularRankingCategories.last(), state.popular.category)
        assertVisible(popularRankingCategories.last().title)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        assertNotNull("Down must reach content", state.popular.snapshot().focus.focusedVideoId)
        remote(KeyEvent.KEYCODE_DPAD_UP)
        assertVisible(popularRankingCategories.last().title)
        popularRankingCategories.dropLast(1).reversed().forEach { category ->
            remote(KeyEvent.KEYCODE_DPAD_LEFT); assertVisible(category.title)
        }
        // The selected last filter is now offscreen and may have been disposed. Up from
        // content must recompose it, rather than repeatedly request a detached requester.
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        assertNotNull(state.popular.snapshot().focus.focusedVideoId)
        remote(KeyEvent.KEYCODE_DPAD_UP)
        assertVisible(popularRankingCategories.last().title)
    }
}
