package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliHttpClient
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Refresh recommendations while their previous lazy generation is visible and focused. */
class DetailShelfRefreshDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun delayedRecommendationReplacementSupportsRemoteFocusAndConfirm() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val originalClient = BiliHttpClient.client
        val clientField = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val fixtureClient = originalClient.newBuilder().addInterceptor { chain ->
            val body = if (chain.request().url.encodedPath.contains("related/recommend")) {
                started.countDown()
                check(release.await(15, TimeUnit.SECONDS))
                """{"code":0,"data":{"relates":[{"season_id":23884,"season_type":1,"title":"新推荐一"},{"season_id":5012,"season_type":1,"title":"新推荐二"}]}}"""
            } else {
                """{"code":0,"result":{"season_id":1,"title":"刷新测试详情","type":1,"episodes":[],"seasons":[]}}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        clientField.set(null, fixtureClient)
        try {
            val parentVideo = card(1, "刷新测试详情")
            val state = DetailScreenState().apply {
                page = BiliApiClient.PgcDetailPage(parentVideo, emptyList(), emptyList(), BiliApiClient.PgcDetailStats())
                related = listOf(card(1172, "旧推荐"))
            }
            var opened: VideoItem? = null
            compose.setContent {
                BiliTheme {
                    DetailScreen(parentVideo, onBack = {}, onPlay = { _, _ -> }, onOpenVideo = { opened = it }, state = state)
                }
            }
            compose.waitUntil(10000) { started.count == 0L }
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(1)
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNodeWithText("旧推荐").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.onNodeWithText("旧推荐").assertIsFocused()
            release.countDown()
            compose.waitUntil(10000) { state.related.firstOrNull()?.id == "ss23884" }
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(1)
            compose.onNodeWithText("新推荐一").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.onNodeWithText("新推荐一").assertIsFocused()
            compose.waitForIdle()
            val scroll = compose.onAllNodes(hasScrollAction()).onFirst()
            val before = scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.waitForIdle()
            compose.onNodeWithText("新推荐二").assertIsFocused().assertIsDisplayed()
            val after = scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            assertEquals("horizontal card focus must not move the detail page", before, after, 1f)
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.runOnIdle { assertEquals("ss5012", opened?.id) }
        } finally {
            release.countDown()
            clientField.set(null, originalClient)
        }
    }

    private fun card(id: Long, title: String) = VideoItem("ss$id", title, "", "", "", "番剧", "", 0L, 0L, "", seasonId = id, isPgc = true)
}
