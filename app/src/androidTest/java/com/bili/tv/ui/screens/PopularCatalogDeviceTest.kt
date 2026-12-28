package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.*
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliTheme
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class PopularCatalogDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun weeklyPickerFocusesCurrentScrollsAndRestoresFilterOnCancelAndConfirm() {
        val state = PopularFeedState().apply {
            section = PopularSection.Weekly
            seriesList = (395 downTo 376).map { PopularSeries(it, "2026第${it}期 10.09 - 10.15") }
            for (number in listOf(389, 388)) {
                series = number
                snapshot().page = PopularPage(emptyList(), label = "第${number}期")
            }
            series = 389
        }
        compose.setContent { BiliTheme {
            CompositionLocalProvider(com.bili.tv.ui.LocalRouteActive provides false) {
                PopularContent(state, 0, 0, "", {}, null, FocusRequester())
            }
        } }
        select("第389期  ▾")
        compose.onNode(hasText("第389期") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.waitForIdle()
        compose.onNode(hasText("第388期") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.onNodeWithText("第389期  ▾").assertIsFocused()
        assertEquals(389, state.series)
        select("第389期  ▾")
        compose.onNode(hasText("第389期") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.waitForIdle()
        compose.onNode(hasText("第388期") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
        assertEquals(388, state.series)
        compose.onNodeWithText("第388期  ▾").assertIsFocused().assertIsDisplayed()
        compose.onNodeWithText("选择期数").assertDoesNotExist()
    }

    @Test fun weeklyRequestMatchesOfficialSignatureAndReferer() = runBlocking {
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val keyField = BiliApiClient.javaClass.getDeclaredField("cachedWbiKey").apply { isAccessible = true }
        val originalKey = keyField.get(BiliApiClient)
        keyField.set(BiliApiClient, null)
        var contentRequests = 0
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val url = request.url
            val body = if (url.encodedPath.endsWith("/nav")) {
                """{"code":-101,"data":{"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/${"a".repeat(32)}.png","sub_url":"https://i0.hdslb.com/bfs/wbi/${"b".repeat(32)}.png"}}}"""
            } else {
                assertEquals("/x/web-interface/popular/series/one", url.encodedPath)
                assertEquals("https://www.bilibili.com/v/popular/weekly", request.header("Referer"))
                assertEquals("fixture=1", request.header("Cookie"))
                assertEquals("393", url.queryParameter("number"))
                assertEquals("333.934", url.queryParameter("web_location"))
                val query = "number=393&web_location=333.934&wts=${url.queryParameter("wts")!!}"
                val key = BiliApiClient.wbiMixinKey(org.json.JSONObject(
                    """{"data":{"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/${"a".repeat(32)}.png","sub_url":"https://i0.hdslb.com/bfs/wbi/${"b".repeat(32)}.png"}}}"""))
                val expected = java.security.MessageDigest.getInstance("MD5")
                    .digest((query + key).toByteArray()).joinToString("") { "%02x".format(it) }
                assertEquals(expected, url.queryParameter("w_rid"))
                contentRequests++
                """{"code":0,"data":{"list":[{"bvid":"BVweekly","title":"每周视频"}]}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        try {
            assertEquals("BVweekly", BiliApiClient.popularCatalog(
                PopularSection.Weekly, series = 393, cookie = "fixture=1").videos.single().id)
            assertEquals(1, contentRequests)
        } finally {
            field.set(null, original)
            keyField.set(BiliApiClient, originalKey)
        }
    }

    @Test fun officialLiveWeeklyReturnsContent() = runBlocking {
        val series = BiliApiClient.popularSeries()
        val weekly = BiliApiClient.popularCatalog(PopularSection.Weekly, series = series.first().number)
        assertTrue(weekly.videos.isNotEmpty())
        assertTrue(weekly.videos.any { it.popularReason.isNotBlank() })
        assertTrue(weekly.label.isNotBlank())
    }

    @Test fun officialLiveCatalogsReturnDistinctContentAndPgcRanks() = runBlocking {
        val series = BiliApiClient.popularSeries()
        assertTrue(series.isNotEmpty())
        val all = BiliApiClient.popularCatalog(PopularSection.All)
        val weekly = BiliApiClient.popularCatalog(PopularSection.Weekly, series = series.first().number)
        val precious = BiliApiClient.popularCatalog(PopularSection.Precious)
        assertTrue(all.videos.isNotEmpty())
        assertTrue(weekly.videos.any { it.popularReason.isNotBlank() })
        assertTrue(weekly.label.isNotBlank())
        assertTrue(precious.videos.any { it.popularReason.isNotBlank() })
        assertNotEquals(weekly.videos.map { it.id }, precious.videos.map { it.id })
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        field.set(null, original.newBuilder().addInterceptor { chain ->
            if (chain.request().header("Cookie").orEmpty().contains("popular_risk_fixture=1")) {
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"code":-352,"message":"风控"}""".toResponseBody("application/json".toMediaType())).build()
            } else chain.proceed(chain.request())
        }.build())
        try {
            val fallback = BiliApiClient.popularCatalog(PopularSection.Weekly, series = series.first().number, cookie = "popular_risk_fixture=1")
            assertEquals(weekly.videos.map { it.id }, fallback.videos.map { it.id })
        } finally {
            field.set(null, original)
        }
        for (category in popularRankingCategories) {
            val rank = BiliApiClient.popularCatalog(PopularSection.Ranking, category = category)
            assertTrue("${category.title} empty", rank.videos.isNotEmpty())
            assertEquals(1, rank.videos.first().popularRank)
            if (category.seasonType > 0) assertTrue(rank.videos.all { it.isPgc && it.seasonId > 0 })
        }
    }

    @Test fun remoteSwitchesFiltersRestoresAfterChildMovementAndRefreshesPageOne() {
        val requests = CopyOnWriteArrayList<String>()
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val url = chain.request().url
            requests.add(url.encodedPath + "?" + url.encodedQuery)
            val prefix = when {
                url.encodedPath.startsWith("/pgc/") -> "番剧"
                url.encodedPath.endsWith("series/one") -> "周${url.queryParameter("number")}"
                url.encodedPath.endsWith("precious") -> "经典"
                url.encodedPath.endsWith("ranking/v2") -> "排行${url.queryParameter("rid")}"
                else -> "综合${url.queryParameter("pn")}"
            }
            val body = if (url.encodedPath.endsWith("/nav")) {
                """{"code":-101,"data":{"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/${"a".repeat(32)}.png","sub_url":"https://i0.hdslb.com/bfs/wbi/${"b".repeat(32)}.png"}}}"""
            } else if (url.encodedPath.endsWith("series/list")) {
                """{"code":0,"data":{"list":[{"number":393,"name":"第393期"},{"number":392,"name":"第392期"}]}}"""
            } else {
                val list = (1..24).joinToString(",") {
                    if (url.encodedPath.startsWith("/pgc/")) {
                        """{"season_id":${1000 + it},"title":"$prefix 视频$it","ss_horizontal_cover":"https://example.com/horizontal.jpg"}"""
                    } else """{"bvid":"BV$prefix$it","title":"$prefix 视频$it","owner":{"name":"作者"},"duration":120,"rcmd_reason":{"content":"官方推荐语"},"achievement":"官方经典理由"}"""
                }
                """{"code":0,"data":{"list":[$list],"no_more":false,"config":{"label":"第${url.queryParameter("number")}期"}}}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val state = PopularFeedState()
        var child by mutableStateOf(false)
        try {
            compose.setContent {
                BiliTheme {
                    if (child) {
                        BackHandler { state.snapshot().focus.restoreVideoFocus = true; child = false }
                        Row { FocusButton("子页一", {}); FocusButton("子页二", {}) }
                    } else PopularContent(state, 0, 0, "fixture=1", { child = true }, null, FocusRequester())
                }
            }
            compose.waitUntil(15000) { state.snapshot().page != null }
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            focusText("综合1 视频2")
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { child }
            focusText("子页一")
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNodeWithText("子页二").assertIsFocused()
            remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) { !child && !state.snapshot().focus.restoreVideoFocus }
            compose.onNode(hasText("综合1 视频2") and hasClickAction()).assertIsFocused()
            val savedId = state.snapshot().focus.selectedVideoId
            select("每周必看")
            compose.waitUntil(15000) { state.series == 393 && state.snapshot().page != null }
            select("第393期  ▾")
            select("第392期")
            compose.waitUntil(15000) { state.series == 392 && state.snapshot().page != null }
            select("入站必刷")
            compose.waitUntil(15000) { state.snapshot().page != null }
            select("排行榜")
            compose.waitUntil(15000) { state.snapshot().page != null }
            compose.onNodeWithText("1", useUnmergedTree = true).assertExists()
            compose.onNodeWithText("刷新").assertDoesNotExist()
            assertTrue(compose.onNodeWithText("排行榜").fetchSemanticsNode().boundsInRoot.height >
                compose.onNodeWithText("全站").fetchSemanticsNode().boundsInRoot.height)
            compose.onAllNodes(hasScrollAction())[1].performScrollToIndex(
                popularRankingCategories.indexOfFirst { it.title == "科技数码" })
            select("科技数码")
            compose.waitUntil(15000) { state.snapshot().page?.videos?.firstOrNull()?.title == "排行1012 视频1" }
            focusText("排行1012 视频2")
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { child }
            focusText("子页一")
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) { !child && !state.snapshot().focus.restoreVideoFocus }
            compose.onNode(hasText("排行1012 视频2") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNodeWithText("科技数码").assertIsFocused()
            select("综合热门")
            compose.runOnIdle { assertEquals(savedId, state.snapshot().focus.selectedVideoId) }
            focusText("综合1 视频2")
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            assertNotEquals(savedId, state.snapshot().focus.selectedVideoId)
            compose.onAllNodes(hasScrollAction()).onLast().performScrollToIndex(23)
            compose.waitUntil(15000) { state.snapshot().pageNumber > 1 }
            select("综合热门")
            compose.waitUntil(15000) { !state.snapshot().loading && state.snapshot().pageNumber == 1 }
            assertEquals(0, state.snapshot().focus.firstVisibleItemIndex)
            assertTrue(requests.any { it.contains("web_location=333.934") })
            assertTrue(requests.last { it.startsWith("/x/web-interface/popular?") }.contains("pn=1"))

            select("排行榜")
            compose.onAllNodes(hasScrollAction())[1].performScrollToIndex(1)
            select("番剧")
            compose.waitUntil(15000) { state.snapshot().page?.videos?.firstOrNull()?.id == "ss1001" }
            focusText("番剧 视频2")
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { child }
            focusText("子页一")
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) { !child && !state.snapshot().focus.restoreVideoFocus }
            compose.onNode(hasText("番剧 视频2") and hasClickAction()).assertIsFocused()
            // The remembered PGC category must not change the decoder after leaving Ranking.
            for (section in listOf("综合热门", "每周必看", "入站必刷")) {
                select(section)
                compose.waitUntil(15000) { !state.snapshot().loading && state.snapshot().page != null }
                select(section)
                compose.waitUntil(15000) {
                    !state.snapshot().loading && state.snapshot().loadedRequestKey == "0:${state.snapshot().refresh}:0"
                }
                val videos = state.snapshot().page!!.videos
                assertEquals(24, videos.size)
                assertEquals(24, videos.map { it.id }.distinct().size)
                assertTrue(videos.none { it.isPgc })
                focusText(videos[1].title)
                compose.onNode(hasText(videos[1].title) and hasClickAction()).assertIsFocused()
            }
        } finally {
            field.set(null, original)
        }
    }

    private fun focusText(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
    }
    private fun select(text: String) { focusText(text); remote(KeyEvent.KEYCODE_DPAD_CENTER) }
    private fun remote(key: Int) = InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
}
