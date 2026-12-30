package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliHttpClient
import com.bili.tv.data.BiliPlaybackProgressStore
import com.bili.tv.data.PlaybackProfile
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class DetailResumeReturnDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun childReturnKeepsResolvedEpisodeBeforeRefreshAndAcceptsNewRemoteProgress() {
        val requests = AtomicInteger()
        val refreshStarted = CountDownLatch(1)
        val releaseRefresh = CountDownLatch(1)
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val url = chain.request().url
            val body = when {
                url.encodedPath.contains("related/recommend") -> """{"code":0,"data":{"relates":[{"season_id":3,"season_type":1,"title":"子详情"},{"season_id":4,"season_type":1,"title":"子页推荐"}]}}"""
                url.queryParameter("season_id") == "1" && url.encodedPath == "/pgc/view/web/season" -> {
                    val count = requests.incrementAndGet()
                    if (count > 1) {
                        refreshStarted.countDown()
                        check(releaseRefresh.await(30, TimeUnit.SECONDS))
                    }
                    val ep = if (count == 1) 102 else 103
                    """{"code":0,"result":{"season_id":1,"title":"父详情","type":1,"episodes":[{"id":101,"cid":101,"bvid":"BV1xx411c7mD","title":"1","long_title":"第一话","duration":1440000},{"id":102,"cid":102,"bvid":"BV1xx411c7mD","title":"2","long_title":"第二话","duration":1440000},{"id":103,"cid":103,"bvid":"BV1xx411c7mD","title":"3","long_title":"第三话","duration":1440000}],"user_status":{"progress":{"last_ep_id":$ep,"last_time":120}},"seasons":[]}}"""
                }
                url.encodedPath.contains("user/status") -> """{"code":-1}"""
                url.encodedPath.contains("history") -> """{"code":0,"data":{"list":[]}}"""
                else -> """{"code":0,"result":{"season_id":3,"title":"子详情","type":1,"episodes":[],"seasons":[]}}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        try {
            val parent = DetailScreenState()
            val childState = DetailScreenState()
            val child = mutableStateOf<VideoItem?>(null)
            var played: VideoItem? = null
            compose.setContent {
                BiliTheme {
                    key(child.value?.id) {
                        DetailScreen(
                            video = child.value ?: VideoItem("ss1", "父详情", "", "", "", "番剧", "", 0L, 0L, "", seasonId = 1, isPgc = true),
                            state = if (child.value == null) parent else childState,
                            onBack = { child.value = null }, onPlay = { item, _ -> played = item },
                            onOpenVideo = { child.value = it },
                        )
                    }
                }
            }
            compose.waitUntil(15000) { parent.resume?.video?.epId == 102L && parent.related.isNotEmpty() }
            val resume = parent.resume
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(2)
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNodeWithText("子详情").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(10000) { child.value != null && childState.related.isNotEmpty() }
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(1)
            compose.onNodeWithText("子页推荐").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            remote(KeyEvent.KEYCODE_DPAD_LEFT)
            remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(10000) { child.value == null && refreshStarted.count == 0L }
            compose.onNodeWithText("子详情").assertIsFocused()
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(0)
            compose.onNode(hasText("继续播放", substring = true) and hasText("第二话", substring = true)).assertExists()
            compose.runOnIdle { assertEquals(resume, parent.resume) }
            // The visible button must also play the cached episode while the request is blocked.
            compose.onNode(hasText("继续播放", substring = true) and hasText("第二话", substring = true)).performClick()
            compose.runOnIdle { assertEquals(102L, played?.epId) }
            releaseRefresh.countDown()
            compose.waitUntil(15000) { parent.resume?.video?.epId == 103L }
            compose.onNode(hasText("继续播放", substring = true) and hasText("第三话", substring = true)).assertExists()
        } finally {
            releaseRefresh.countDown()
            field.set(null, original)
        }
    }

    @Test fun playerReturnUsesFreshLocalProgressBeforeTheDetailRefreshCompletes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val progressStore = BiliPlaybackProgressStore(context, PlaybackProfile.Guest)
        val watchedEpisode = VideoItem(
            id = "ss1-ep-101",
            title = "正片",
            subtitle = "",
            description = "",
            duration = "",
            category = "",
            views = "",
            accentStart = 0L,
            accentEnd = 0L,
            videoUrl = "",
            bvid = "BV1xx411c7mD",
            cid = 101L,
            epId = 101L,
            durationSeconds = 10_359L,
        )
        progressStore.save(watchedEpisode, 8_690_272L, 10_358_983L)

        val blockRefresh = AtomicBoolean(false)
        val refreshStarted = CountDownLatch(1)
        val releaseRefresh = CountDownLatch(1)
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val url = chain.request().url
            val body = when {
                url.encodedPath == "/pgc/view/web/season" -> {
                    if (blockRefresh.get()) {
                        refreshStarted.countDown()
                        check(releaseRefresh.await(30, TimeUnit.SECONDS))
                    }
                    """{"code":0,"result":{"season_id":1,"title":"电影","type":1,"episodes":[{"id":101,"cid":101,"bvid":"BV1xx411c7mD","title":"正片","long_title":"","duration":10359}],"user_status":{"progress":{"last_ep_id":101,"last_time":45}},"seasons":[]}}"""
                }
                url.encodedPath.contains("user/status") -> """{"code":-1}"""
                url.encodedPath.contains("history") -> """{"code":0,"data":{"list":[]}}"""
                else -> """{"code":0,"result":{"season_id":1,"title":"电影","type":1,"episodes":[],"seasons":[]}}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        try {
            val state = DetailScreenState()
            val showDetail = mutableStateOf(true)
            var playedPositionMs: Long? = null
            compose.setContent {
                BiliTheme {
                    if (showDetail.value) {
                        DetailScreen(
                            video = VideoItem("ss1", "电影", "", "", "", "电影", "", 0L, 0L, "", seasonId = 1, isPgc = true),
                            state = state,
                            profile = PlaybackProfile.Guest,
                            onBack = {},
                            onPlay = { _, positionMs -> playedPositionMs = positionMs },
                            onOpenVideo = {},
                        )
                    }
                }
            }
            compose.waitUntil(15000) { state.resume?.positionMs == 45_000L && state.resumeReady }
            compose.onNodeWithText("继续播放").performClick()
            compose.runOnIdle { assertEquals(45_000L, playedPositionMs) }

            blockRefresh.set(true)
            compose.runOnIdle {
                showDetail.value = false
                state.resumeMayBeStale = true
            }
            compose.waitForIdle()
            compose.runOnIdle { showDetail.value = true }
            compose.waitUntil(15000) {
                refreshStarted.count == 1L && state.resume?.positionMs == 8_690_272L
            }
            compose.onNodeWithText("继续播放").performClick()
            compose.runOnIdle { assertEquals(8_690_272L, playedPositionMs) }
        } finally {
            releaseRefresh.countDown()
            field.set(null, original)
            progressStore.save(watchedEpisode, 0L, 10_358_983L, finished = true)
        }
    }

    private fun remote(key: Int) = InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
}
