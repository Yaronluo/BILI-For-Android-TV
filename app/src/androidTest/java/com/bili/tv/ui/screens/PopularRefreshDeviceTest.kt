package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.*
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.RouteActivation
import com.bili.tv.ui.RouteActivationReason
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class PopularRefreshDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val requests = CopyOnWriteArrayList<String>()
    private val generation = AtomicInteger(1)
    private val newest = AtomicInteger(393)
    private var failAll = false
    private var failSeries = false
    private var allowPaging = false
    private var pagingStarted: CountDownLatch? = null
    private var releasePaging: CountDownLatch? = null

    @Test fun confirmedSectionAndFiltersKeepRemoteFocusAcrossLoading() = fixture {
        val state = PopularFeedState()
        compose.setContent { BiliTheme { PopularContent(state, 0, 0, "fixture=1", {}, null, FocusRequester()) } }
        loaded(state)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        for (title in listOf("每周必看", "入站必刷", "排行榜", "综合热门")) {
            select(title); loaded(state)
            compose.onNode(hasText(title) and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_CENTER); loaded(state)
            compose.onNode(hasText(title) and hasClickAction()).assertIsFocused()
        }
        select("排行榜"); loaded(state)
        select("全站"); loaded(state)
        compose.onNode(hasText("全站") and hasClickAction()).assertIsFocused()
    }

    @Test fun controlsScrollAwayAndUpRestoresThem() = fixture {
        val state = PopularFeedState()
        compose.setContent { BiliTheme { PopularContent(state, 0, 0, "fixture=1", {}, null, FocusRequester()) } }
        loaded(state)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        focus("综合1 视频1")
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.onNode(hasText("综合1 视频13") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        val controls = compose.onAllNodesWithText("综合热门").fetchSemanticsNodes()
        assertTrue("section controls must scroll out of the viewport", controls.isEmpty() || controls.all { it.boundsInRoot.bottom <= 0f })
        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        compose.onNodeWithText("综合热门").assertIsFocused().assertIsDisplayed()
    }

    @Test fun delayedOldSessionPaginationCannotWriteIntoRefreshedFeed() = fixture {
        val state = PopularFeedState()
        var session by mutableIntStateOf(1)
        allowPaging = true
        pagingStarted = CountDownLatch(1)
        releasePaging = CountDownLatch(1)
        compose.setContent { BiliTheme { PopularContent(state, 0, session, "fixture=1", {}, null, FocusRequester()) } }
        loaded(state)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).performScrollToIndex(21)
        compose.waitUntil(5000) { pagingStarted!!.count == 0L }
        allowPaging = false
        generation.set(2)
        compose.runOnIdle { session++ }
        releasePaging!!.countDown()
        compose.waitUntil(10000) { state.snapshot().page?.videos?.firstOrNull()?.title == "综合2 视频1" && !state.snapshot().loading }
        assertEquals(24, state.snapshot().page!!.videos.size)
        assertTrue(state.snapshot().page!!.videos.all { it.title.startsWith("综合2") })
        assertFalse(state.snapshot().loadingMore)
    }

    @Test fun failedRefreshKeepsFocusedCardBoundsAndScroll() = fixture {
        val clock = AtomicLong(1_000_000)
        val state = PopularFeedState(clock::get)
        compose.setContent { BiliTheme { PopularContent(state, 0, 0, "fixture=1", {}, null, FocusRequester()) } }
        loaded(state)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        focus("综合1 视频2")
        val node = compose.onNode(hasText("综合1 视频2") and hasClickAction())
        node.assertIsFocused()
        val bounds = node.fetchSemanticsNode().boundsInRoot
        val index = state.snapshot().focus.firstVisibleItemIndex
        val offset = state.snapshot().focus.firstVisibleItemScrollOffset
        failAll = true
        clock.addAndGet(popularRefreshTtlMs(PopularSection.All))
        compose.runOnIdle { state.enter() }
        compose.waitUntil(5000) { state.snapshot().error != null && !state.snapshot().loading }
        node.assertIsFocused()
        assertEquals(bounds, node.fetchSemanticsNode().boundsInRoot)
        assertEquals(index, state.snapshot().focus.firstVisibleItemIndex)
        assertEquals(offset, state.snapshot().focus.firstVisibleItemScrollOffset)
    }

    @Test fun ttlOnlyRefreshesOnEntryAndExpiredChildReturnKeepsViewportAndFocus() = fixture {
        val clock = AtomicLong(1_000_000L)
        val state = PopularFeedState(clock::get)
        var child by mutableStateOf(false)
        var activation by mutableStateOf(RouteActivation())
        compose.setContent {
            CompositionLocalProvider(LocalRouteActivation provides activation) {
                BiliTheme {
                    if (child) {
                        BackHandler {
                            activation = RouteActivation(activation.sequence + 1, RouteActivationReason.BACK_RESTORE)
                            state.snapshot().focus.restoreVideoFocus = true
                            child = false
                        }
                        Row { FocusButton("子页一", {}); FocusButton("子页二", {}) }
                    } else PopularContent(state, 0, 0, "fixture=1", { child = true }, null, FocusRequester())
                }
            }
        }
        loaded(state)
        assertEquals(1, calls("/x/web-interface/popular?"))
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).performScrollToIndex(13)
        focus("综合1 视频13")
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        val selected = state.snapshot().focus.selectedVideoId
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5000) { child }
        val index = state.snapshot().focus.firstVisibleItemIndex
        val offset = state.snapshot().focus.firstVisibleItemScrollOffset
        clock.addAndGet(popularRefreshTtlMs(PopularSection.All))
        generation.set(2)
        focus("子页一"); remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5000) { !child && !state.snapshot().focus.restoreVideoFocus }
        assertEquals(1, calls("/x/web-interface/popular?"))
        assertEquals(index, state.snapshot().focus.firstVisibleItemIndex)
        assertEquals(offset, state.snapshot().focus.firstVisibleItemScrollOffset)
        assertEquals(selected, state.snapshot().focus.selectedVideoId)
        compose.onNode(hasText("综合1 视频14") and hasClickAction()).assertIsFocused()

        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        select("排行榜"); loaded(state)
        select("综合热门"); loaded(state)
        assertEquals(2, calls("/x/web-interface/popular?"))
        assertEquals("综合2 视频1", state.snapshot().page!!.videos.first().title)
        assertEquals(0, state.snapshot().focus.firstVisibleItemIndex)
        select("入站必刷"); loaded(state)
        select("综合热门"); loaded(state)
        assertEquals(2, calls("/x/web-interface/popular?"))
        clock.addAndGet(popularRefreshTtlMs(PopularSection.All))
        compose.waitForIdle()
        assertEquals("Browsing has no idle refresh", 2, calls("/x/web-interface/popular?"))
        select("入站必刷"); loaded(state)
        assertEquals("Precious stays fresh for six hours", 1, calls("/x/web-interface/popular/precious?"))
        select("综合热门"); loaded(state)
        assertEquals(3, calls("/x/web-interface/popular?"))

        select("排行榜"); loaded(state)
        val rankTime = state.snapshot().lastSuccessfulAtMs
        val rankCalls = calls("/x/web-interface/ranking/v2?")
        select("综合热门"); loaded(state)
        clock.set(rankTime + popularRefreshTtlMs(PopularSection.Ranking) - 1)
        select("排行榜"); loaded(state)
        assertEquals(rankCalls, calls("/x/web-interface/ranking/v2?"))
        select("综合热门"); loaded(state)
        clock.set(rankTime + popularRefreshTtlMs(PopularSection.Ranking))
        select("排行榜"); loaded(state)
        assertEquals(rankCalls + 1, calls("/x/web-interface/ranking/v2?"))

        select("综合热门"); loaded(state)
        val old = state.snapshot().page
        val lastSuccess = state.snapshot().lastSuccessfulAtMs
        clock.addAndGet(popularRefreshTtlMs(PopularSection.All))
        select("入站必刷"); loaded(state)
        failAll = true
        select("综合热门")
        compose.waitUntil(5000) { !state.snapshot().loading && state.snapshot().error != null }
        assertSame(old, state.snapshot().page)
        assertEquals("Failure must not extend TTL", lastSuccess, state.snapshot().lastSuccessfulAtMs)
        failAll = false
        select("综合热门"); loaded(state)
        assertNull(state.snapshot().error)
        assertEquals(clock.get(), state.snapshot().lastSuccessfulAtMs)
    }

    @Test fun weeklyDetectsNewSeriesKeepsHistoryAndRetainsContentWhenSeriesCheckFails() = fixture {
        val state = PopularFeedState { 1_000_000L }
        state.selectSection(PopularSection.Weekly)
        compose.setContent {
            BiliTheme { PopularContent(state, 0, 0, "fixture=1", {}, null, FocusRequester()) }
        }
        compose.waitUntil(10000) { state.series == 393 && state.snapshot().page != null && !state.snapshot().loading }
        assertEquals(1, calls("/x/web-interface/popular/series/list?"))
        newest.set(394)
        select("入站必刷"); loaded(state)
        select("每周必看")
        compose.waitUntil(10000) { state.series == 394 && state.snapshot().page != null && !state.snapshot().loading }
        assertEquals(394, state.seriesList.first().number)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        select("第394期  ▾")
        select("第393期")
        compose.waitUntil(10000) { state.series == 393 && !state.snapshot().loading }
        assertFalse(state.followLatestSeries)
        val historyCalls = calls("/x/web-interface/popular/series/one?number=393")
        newest.set(395)
        select("入站必刷"); loaded(state)
        select("每周必看"); loaded(state)
        assertEquals(395, state.seriesList.first().number)
        assertEquals(393, state.series)
        assertEquals(historyCalls, calls("/x/web-interface/popular/series/one?number=393"))
        val retained = state.snapshot().page
        failSeries = true
        select("入站必刷"); loaded(state)
        select("每周必看")
        compose.waitUntil(5000) { !state.snapshot().loading && state.weeklyError != null }
        assertSame(retained, state.snapshot().page)
        assertEquals(393, state.series)
        failSeries = false
        newest.set(396)
        select("每周必看")
        compose.waitUntil(10000) { !state.snapshot().loading && state.weeklyError == null && state.seriesList.first().number == 396 }
        assertEquals(393, state.series)
        assertEquals(historyCalls + 1, calls("/x/web-interface/popular/series/one?number=393"))
    }

    private fun loaded(state: PopularFeedState) {
        compose.waitUntil(10000) { state.snapshot().page != null && !state.snapshot().loading }
    }
    private fun focus(text: String) = compose.onNode(hasText(text) and hasClickAction())
        .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
    private fun select(text: String) { focus(text); remote(KeyEvent.KEYCODE_DPAD_CENTER) }
    private fun remote(key: Int) {
        android.os.SystemClock.sleep(180)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
    }
    private fun calls(prefix: String) = requests.count { it.startsWith(prefix) }

    private fun fixture(test: () -> Unit) {
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val url = chain.request().url
            val path = url.encodedPath
            requests.add(path + "?" + url.encodedQuery.orEmpty())
            val requestGeneration = generation.get()
            if (url.queryParameter("pn") == "2" && releasePaging != null) {
                pagingStarted!!.countDown()
                releasePaging!!.await(10, TimeUnit.SECONDS)
            }
            val body = when {
                path.endsWith("/nav") ->
                    """{"code":-101,"data":{"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/${"a".repeat(32)}.png","sub_url":"https://i0.hdslb.com/bfs/wbi/${"b".repeat(32)}.png"}}}"""
                (failAll && path == "/x/web-interface/popular") || (failSeries && path.endsWith("series/list")) ->
                    """{"code":-500,"message":"模拟请求失败"}"""
                path.endsWith("series/list") -> {
                    val list = (newest.get() downTo 392).joinToString(",") { """{"number":$it,"name":"第${it}期"}""" }
                    """{"code":0,"data":{"list":[$list]}}"""
                }
                else -> {
                    val label = when {
                        path.endsWith("series/one") -> "周${url.queryParameter("number")}"
                        path.endsWith("precious") -> "经典"
                        path.endsWith("ranking/v2") -> "排行"
                        else -> "综合$requestGeneration"
                    }
                    val list = (1..24).joinToString(",") { """{"bvid":"BV${path.substringAfterLast('/')}-$it","title":"$label 视频$it","duration":120}""" }
                    """{"code":0,"data":{"list":[$list],"no_more":${!allowPaging},"config":{"label":"第${url.queryParameter("number")}期"}}}"""
                }
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        try { test() } finally { field.set(null, original) }
    }
}
