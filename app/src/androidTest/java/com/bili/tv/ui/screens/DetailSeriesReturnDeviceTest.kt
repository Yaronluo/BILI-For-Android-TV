package com.bili.tv.ui.screens

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliHttpClient
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.atomic.AtomicInteger

/** Isolated Debug response fixtures; exercises real composition disposal and remote return. */
class DetailSeriesReturnDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun recommendationChildReturnNeverDropsSeriesSubtitleOrDanmaku() {
        val parentResponses = AtomicInteger()
        val seriesRequests = AtomicInteger()
        val originalClient = BiliHttpClient.client
        val clientField = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val fixtureClient = originalClient.newBuilder().addInterceptor { chain ->
            val path = chain.request().url.toString()
            val body = when {
                path.contains("related/recommend") -> """{"code":0,"data":{"relates":[{"season_id":3,"season_type":1,"title":"推荐子详情","stat":{"danmaku":42}}]}}"""
                path.contains("season_id=2") -> {
                    // A repeated enrichment request would expose the regression for several frames.
                    if (seriesRequests.incrementAndGet() > 1) SystemClock.sleep(3000)
                    """{"code":0,"result":{"season_id":2,"title":"系列作品","rating":{"score":9.5},"share_sub_title":"系列官方副标题","stat":{"danmakus":12345}}}"""
                }
                path.contains("season_id=3") -> """{"code":0,"result":{"season_id":3,"title":"推荐子详情","type":1,"episodes":[],"seasons":[]}}"""
                else -> """{"code":0,"result":{"season_id":1,"title":"父详情","type":1,"episodes":[],"seasons":[{"season_id":2,"season_title":"系列作品"}]}}"""
            }
            if (path.contains("/pgc/view/web/season?") && path.contains("season_id=1")) parentResponses.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        clientField.set(null, fixtureClient)
        try {
            val parent = DetailScreenState()
            val childState = DetailScreenState()
            val child = mutableStateOf<VideoItem?>(null)
            compose.setContent {
                BiliTheme {
                    key(child.value?.id) {
                        DetailScreen(
                            video = child.value ?: VideoItem("ss1", "父详情", "", "", "", "番剧", "", 0L, 0L, "", seasonId = 1, isPgc = true),
                            state = if (child.value == null) parent else childState,
                            onBack = { child.value = null }, onPlay = { _, _ -> },
                            onOpenVideo = { child.value = it },
                        )
                    }
                }
            }
            compose.waitUntil(15000) { parent.page?.series?.firstOrNull()?.officialSubtitle == "系列官方副标题" && parent.related.isNotEmpty() }
            val complete = parent.page!!.series
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(2)
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNodeWithText("推荐子详情").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.waitForIdle()
            compose.onNodeWithText("推荐子详情").assertIsFocused()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitForIdle()
            compose.waitUntil(10000) { child.value != null && childState.page != null }
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(10000) { child.value == null && parentResponses.get() >= 2 }
            repeat(30) {
                compose.runOnIdle { assertEquals("Series metadata must survive every refresh frame", complete, parent.page!!.series) }
                SystemClock.sleep(50)
            }
            compose.onNodeWithText("推荐子详情").assertIsFocused()
            assertEquals("Already complete series must not be fetched again", 1, seriesRequests.get())
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(1)
            compose.onNodeWithText("系列官方副标题").assertExists()
        } finally {
            clientField.set(null, originalClient)
        }
    }
}
