package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.model.VideoItem
import com.bili.tv.model.SearchMediaItem
import com.bili.tv.ui.components.SectionTitle
import com.bili.tv.ui.components.requestFocusConfirmed
import kotlin.math.abs
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The search results page is one scrolling flow: the page header (page title + search box), the
 * "…的搜索结果" heading and the section labels all belong to the result list, so scrolling the rows
 * scrolls them away instead of leaving anything pinned to the top of the list viewport. Runs on the
 * TV emulator with isolated result data, so it is a layout/scroll regression, not a network check.
 */
class SearchResultsScrollFlowDeviceTest {
    @get:Rule val compose = createComposeRule()

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
        // The result list throttles repeats of the same direction inside 160ms, so keep every test
        // press outside that window or the step is swallowed.
        Thread.sleep(220)
        compose.waitForIdle()
    }

    private fun textTop(text: String): Float? = compose.onAllNodesWithText(text)
        .fetchSemanticsNodes()
        .firstOrNull()
        ?.boundsInRoot
        ?.top

    private fun assertScrolledAway(text: String) {
        val top = textTop(text)
        assertTrue(
            "「$text」必须随页面一起滚出可视区域（实际 top=$top）",
            top == null || top < 0f,
        )
    }

    private fun videos(count: Int): List<VideoItem> = (1..count).map { index ->
        VideoItem(
            id = "BV1flow$index",
            title = "结果视频%02d".format(index),
            subtitle = "UP主$index",
            description = "样例简介$index",
            duration = "01:00",
            category = "生活",
            views = "1.0万",
            accentStart = 0xFF2B3554,
            accentEnd = 0xFF151C2E,
            videoUrl = "",
        )
    }

    @Test fun pageHeaderHeadingAndSectionLabelAllScrollAwayWithTheRows() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        compose.setContent { ResultsPage(state = state, videos = videos(16)) }
        compose.mainClock.advanceTimeBy(500)

        val inputTop = textTop("java")
        val headingTop = textTop("“java”的搜索结果")
        val labelTop = textTop("视频")
        // The test host renders the page without the screen's own padding, so the header starts at 0.
        assertTrue("搜索框必须在结果页里可见", inputTop != null)
        assertTrue(
            "页面顺序必须是 搜索框 → 结果标题 → 分区标题",
            inputTop!! < headingTop!! && headingTop < labelTop!!,
        )

        // Walk down the four result rows.
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()

        compose.onNodeWithText("结果视频13").assertExists()
        assertScrolledAway("java")
        assertScrolledAway("“java”的搜索结果")
        assertScrolledAway("视频")
    }

    @Test fun leavingTheFirstRowUpwardsBringsTheSearchBoxBackFocused() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        compose.setContent { ResultsPage(state = state, videos = videos(16)) }
        compose.mainClock.advanceTimeBy(500)
        val inputTop = textTop("java")

        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertScrolledAway("java")

        // Up through the rows, then up from the first row: the header item is disposed while the rows
        // are scrolled, so it has to be scrolled back before the box can take focus again.
        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()

        val restoredTop = textTop("java")
        assertTrue(
            "回到第一排再上键必须把搜索框带回原位（实际 top=$restoredTop，原 top=$inputTop）",
            restoredTop != null && abs(restoredTop - inputTop!!) <= 2f,
        )
        assertTrue("搜索框必须重新获得焦点", state.inputFocused)
    }

    @Test fun returningUpFromAPartiallyScrolledHeaderRealignsThePageTop() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        compose.setContent { ResultsPage(state = state, videos = videos(16)) }
        compose.mainClock.advanceTimeBy(500)
        val inputTop = textTop("java")

        // One step down leaves the header only partially scrolled in the worst case: the header item
        // is still composed then, so focusing the box alone would not put the page back on top.
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        // Back to the first row, then up from it into the search box.
        repeat(2) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()

        val restoredTop = textTop("java")
        assertTrue(
            "上键回到搜索框时必须把页面顶部对齐（实际 top=$restoredTop，原 top=$inputTop）",
            restoredTop != null && abs(restoredTop - inputTop!!) <= 2f,
        )
        assertTrue("搜索框必须重新获得焦点", state.inputFocused)
    }

    @Test fun firstVideoRowUpSurvivesDisposalBehindFailedSections() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        compose.setContent {
            ResultsPage(state, videos(16), realisticHeader = true, failedSections = true)
        }
        compose.mainClock.advanceTimeBy(800)
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNode(hasText("结果视频01") and hasClickAction()).assertIsFocused()
        assertScrolledAway("java")

        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue("错误分区后的第一排上键必须完成搜索框聚焦", state.inputFocused)
        assertTrue("回顶必须恢复页面标题", textTop("搜索")?.let { it >= 0f } == true)
    }

    @Test fun initialBangumiFocusKeepsPageHeaderAtTop() = assertInitialMediaHeader("番剧")

    @Test fun initialFilmsFocusKeepsPageHeaderAtTop() = assertInitialMediaHeader("影视")

    @Test fun refreshRemovingFocusedRetryDuringHeaderReturnStillFocusesInput() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        val visibleVideos = videos(16)
        var failedSections by mutableStateOf(true)
        var refreshing = false
        var startingIndex = 0
        var startingOffset = 0
        compose.setContent {
            ResultsPage(state, visibleVideos, realisticHeader = true, failedSections = failedSections,
                onPositionChanged = { index, offset ->
                    // A refresh can complete while the user is returning to the search box. Remove
                    // the focused retry row during the animation, keeping the result cards.
                    if (refreshing && (index < startingIndex ||
                            (index == startingIndex && offset < startingOffset))) {
                        refreshing = false
                        failedSections = false
                    }
                })
        }
        compose.mainClock.advanceTimeBy(800)
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        compose.mainClock.advanceTimeBy(500)
        compose.onAllNodesWithText("重试")[0].assertIsFocused()
        compose.runOnIdle {
            startingIndex = state.resultFirstVisibleItemIndex
            startingOffset = state.resultFirstVisibleItemScrollOffset
            refreshing = true
        }
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue("回顶期间必须实际移除获焦错误行", !failedSections)
        assertTrue("刷新移除结果行不得中断搜索框聚焦", state.inputFocused)
        assertTrue("刷新后回顶必须完整", state.resultFirstVisibleItemIndex == 0 &&
            state.resultFirstVisibleItemScrollOffset == 0)
    }

    @Test fun videoPaginationRetryIsReachableAndReturnsToResults() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        var retries = 0
        compose.setContent {
            ResultsPage(state, videos(4), realisticHeader = true, videoHasMore = true,
                videoLoadMoreError = "分页失败", onLoadMore = { retries++ })
        }
        compose.mainClock.advanceTimeBy(800)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("重试").assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertTrue("确认键必须重试视频分页", retries == 1) }
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(hasText("结果视频01") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("重试往返后仍能回搜索框", state.inputFocused)
    }

    @Test fun bangumiPaginationRetryIsBetweenMediaAndVideoRows() = assertMediaRetry("番剧")

    @Test fun filmsPaginationRetryIsBetweenMediaAndVideoRows() = assertMediaRetry("影视")

    private fun assertMediaRetry(section: String) {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        val media = videos(2).map {
            SearchMediaItem(it, section, "中国", "动画", "2026", 12, "", 9.0, 100, emptyList())
        }
        var retries = 0
        compose.setContent {
            ResultsPage(state, videos(4), realisticHeader = true,
                bangumi = if (section == "番剧") media else emptyList(),
                films = if (section == "影视") media else emptyList(),
                mediaHasMore = true, mediaLoadMoreError = "媒体分页失败",
                onLoadMoreMedia = { retries++ })
        }
        compose.mainClock.advanceTimeBy(800)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("重试").assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertTrue("确认键必须重试$section 分页", retries == 1) }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("结果视频01") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithText("重试").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onAllNodesWithText("立即观看")[0].assertIsFocused()
    }

    @Test fun partialSectionRetriesAreReachedInOrderWithRemoteKeys() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        val retried = mutableListOf<String>()
        compose.setContent {
            ResultsPage(state, videos(4), realisticHeader = true, failedSections = true,
                onRetrySection = { retried.add(it) })
        }
        compose.mainClock.advanceTimeBy(800)
        repeat(3) { index ->
            compose.onAllNodesWithText("重试").filter(isFocused()).assertCountEquals(1)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            if (index < 2) remote(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        compose.runOnIdle {
            assertTrue("重试必须分别调用当前分区", retried == listOf("users", "bangumi", "films"))
        }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("结果视频01") and hasClickAction()).assertIsFocused()
        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        assertTrue("所有失败分区都能向上返回搜索框", state.inputFocused)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onAllNodesWithText("重试").filter(isFocused()).assertCountEquals(1)
    }

    @Test fun retainedRefreshRetryIsReachableWithoutReplacingOldResults() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        var retries = 0
        compose.setContent {
            ResultsPage(state, videos(4), realisticHeader = true, videoError = "刷新失败",
                onRetry = { retries++ })
        }
        compose.mainClock.advanceTimeBy(800)
        compose.onNode(hasText("结果视频01") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("重试").assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertTrue("保留结果的错误入口必须重试刷新", retries == 1) }
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(hasText("结果视频01") and hasClickAction()).assertIsFocused()
    }

    @Test fun successfulPaginationRetryFocusesNewResultsAndStillReturnsToHeader() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        var items by mutableStateOf(videos(4))
        var failure by mutableStateOf<String?>("分页失败")
        compose.setContent {
            ResultsPage(state, items, realisticHeader = true, videoHasMore = true,
                videoLoadMoreError = failure, onLoadMore = {
                    items = videos(8)
                    failure = null
                })
        }
        compose.mainClock.advanceTimeBy(800)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("重试").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(800)
        compose.onNode(hasText("结果视频05") and hasClickAction()).assertIsFocused()
        repeat(2) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        assertTrue("重试成功后方向键仍能回到搜索框", state.inputFocused)
    }

    @Test fun videoFailureDoesNotBlockMediaPaginationOrShiftItsFocusCamera() {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        val media = videos(8).map {
            SearchMediaItem(it, "番剧", "中国", "动画", "2026", 12, "", 9.0, 100, emptyList())
        }
        var loads = 0
        compose.setContent {
            ResultsPage(state, emptyList(), realisticHeader = true, bangumi = media,
                videoError = "视频搜索失败", mediaHasMore = true, onLoadMoreMedia = { loads++ })
        }
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("重试").assertIsFocused()
        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.onAllNodesWithText("立即观看").filter(isFocused()).assertCountEquals(1)
        compose.onAllNodesWithText("立即观看").filter(isFocused())[0].assertIsDisplayed()
        val focusedBounds = compose.onAllNodesWithText("立即观看").filter(isFocused())[0]
            .fetchSemanticsNode().boundsInRoot
        val viewport = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("前置视频错误不能让最后媒体排的按钮被裁切", focusedBounds.top >= viewport.top &&
            focusedBounds.bottom <= viewport.bottom)
        compose.runOnIdle { assertTrue("视频错误不能阻止番剧分页", loads > 0) }
        repeat(5) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        assertTrue("视频错误前置时媒体仍能返回搜索框", state.inputFocused)
    }

    private fun assertInitialMediaHeader(section: String) {
        val state = SearchScreenState().apply { submittedQuery = "java" }
        val media = videos(8).map {
            SearchMediaItem(it, section, "中国", "动画", "2026", 12, "", 9.0, 100, emptyList())
        }
        compose.setContent {
            ResultsPage(state, emptyList(), realisticHeader = true,
                bangumi = if (section == "番剧") media else emptyList(),
                films = if (section == "影视") media else emptyList())
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onAllNodesWithText("立即观看")[0].assertIsFocused()
        assertTrue("首次媒体焦点不得裁掉标题", textTop("搜索")?.let { it >= 0f } == true)
        assertTrue("首次媒体焦点不得滚动页面", state.resultFirstVisibleItemIndex == 0 &&
            state.resultFirstVisibleItemScrollOffset == 0)
        val inputTop = textTop("java")!!
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(500)
        assertScrolledAway("java")
        repeat(2) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        compose.mainClock.advanceTimeBy(800)
        assertTrue("媒体首排上键必须回到搜索框", state.inputFocused)
        assertTrue("媒体回顶搜索框位置必须恢复", abs(textTop("java")!! - inputTop) <= 2f)
    }

    @Composable private fun ResultsPage(
        state: SearchScreenState,
        videos: List<VideoItem>,
        realisticHeader: Boolean = false,
        failedSections: Boolean = false,
        bangumi: List<SearchMediaItem> = emptyList(),
        films: List<SearchMediaItem> = emptyList(),
        videoError: String? = null,
        videoHasMore: Boolean = false,
        videoLoadMoreError: String? = null,
        mediaHasMore: Boolean = false,
        mediaLoadMoreError: String? = null,
        onLoadMore: () -> Unit = {},
        onLoadMoreMedia: () -> Unit = {},
        onRetrySection: (String) -> Unit = {},
        onRetry: () -> Unit = {},
        onPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    ) {
        val initial = remember { FocusRequester() }
        val scope = rememberCoroutineScope()
        var requestInitialFocus by remember { mutableStateOf(true) }
        Column(Modifier.fillMaxSize().then(if (realisticHeader)
            Modifier.padding(start = 34.dp, top = 24.dp, end = 40.dp, bottom = 30.dp)
            else Modifier)) {
            SearchResultsContent(
                modifier = Modifier.weight(1f),
                keyword = "java",
                pageHeader = {
                    if (realisticHeader) {
                        SectionTitle(title = "搜索")
                        Spacer(Modifier.height(18.dp))
                    }
                    SearchInput(
                        query = "java",
                        focusRequester = state.inputFocusRequester,
                        focusEnabled = true,
                        onMoveDown = { scope.launch { state.requestReturnContentFocus() } },
                        editing = false,
                        onEditingChange = {},
                        onEditorMountedChange = {},
                        onFocusedChange = { state.inputFocused = it },
                        onEditingStarted = {},
                        onQueryChange = {},
                        onSubmit = {},
                    )
                    if (realisticHeader) Spacer(Modifier.height(6.dp))
                },
                users = emptyList(), usersError = if (failedSections) "用户搜索失败" else null,
                retryingSections = emptySet(), onRetrySection = onRetrySection,
                bangumi = bangumi, bangumiError = if (failedSections) "番剧搜索失败" else null,
                bangumiTotal = bangumi.size, bangumiHasMore = mediaHasMore && bangumi.isNotEmpty(), bangumiLoadingMore = false,
                bangumiLoadMoreError = mediaLoadMoreError.takeIf { bangumi.isNotEmpty() },
                films = films, filmsError = if (failedSections) "影视搜索失败" else null,
                filmsTotal = films.size, filmsHasMore = mediaHasMore && films.isNotEmpty(), filmsLoadingMore = false,
                filmsLoadMoreError = mediaLoadMoreError.takeIf { films.isNotEmpty() },
                results = videos, loading = false, loadingMore = false, hasMore = videoHasMore,
                loadMoreError = videoLoadMoreError, errorMessage = videoError,
                persistedFocusState = state.resultFocusState, initialFirstVisibleItemIndex = 0,
                initialFirstVisibleItemScrollOffset = 0, restoreFocus = false,
                requestInitialFocus = requestInitialFocus,
                initialFocusRequester = initial,
                searchInputFocusRequester = state.inputFocusRequester,
                onErrorFocusRequestChanged = { state.requestErrorContentFocus = it },
                onFallbackInputFocus = {
                    requestInitialFocus = false
                    requestFocusConfirmed(
                        requester = state.inputFocusRequester,
                        isFocused = { state.inputFocused },
                    )
                },
                onFocusRestoreHandled = {}, onInitialFocusHandled = { requestInitialFocus = false },
                onListPositionChanged = { index, offset ->
                    state.resultFirstVisibleItemIndex = index
                    state.resultFirstVisibleItemScrollOffset = offset
                    onPositionChanged(index, offset)
                }, onOpenVideo = {}, onOpenCreator = {},
                onRetry = onRetry, onRetryAll = {}, onLoadMore = onLoadMore, onLoadMoreBangumi = onLoadMoreMedia,
                onLoadMoreFilms = onLoadMoreMedia,
            )
        }
    }
}
