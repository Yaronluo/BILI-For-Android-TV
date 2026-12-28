package com.bili.tv.player

import android.view.KeyEvent
import androidx.compose.runtime.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.BiliApplication
import com.bili.tv.data.*
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Real player, local video and remote keys; all account requests are intercepted. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class PlayerMoreContinuousDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun likeCoinRetryAndFavoriteReturnKeepTheMorePanelOpen() {
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val mutations = CopyOnWriteArrayList<String>()
        var coinAttempts = 0
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            if (request.method == "POST") mutations.add(path)
            val body = when {
                path.endsWith("/nav") -> """{"code":0,"data":{"isLogin":true,"mid":1,"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png","sub_url":"https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"}}}"""
                path.endsWith("/coin/add") -> if (++coinAttempts == 1) """{"code":-400,"message":"测试投币失败"}""" else """{"code":0}"""
                path.endsWith("/created/list-all") -> """{"code":0,"data":{"list":[{"id":1,"title":"测试收藏夹","fav_state":0}]}}"""
                else -> """{"code":0,"data":{"list":[],"count":0}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .addHeader("Set-Cookie", "buvid3=fixture; Path=/")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val context = instrumentation.targetContext
        val media = File(context.cacheDir, "more-continuous.mp4")
        val mounted = mutableStateOf(true)
        try {
            instrumentation.context.assets.open("duration-tail.mp4").use { input -> media.outputStream().use(input::copyTo) }
            val settings = BiliSettings()
            val video = VideoItem("more-continuous", "连续操作测试", "", "", "00:06", "视频", "", 0, 0, "",
                aid = 20, bvid = "BV20", cid = 20, durationSeconds = 6)
            val quality = BiliApiClient.PlaybackQuality(0, "原画")
            val source = BiliApiClient.PlaybackSource(media.toURI().toString(), quality = quality,
                availableQualities = listOf(quality), declaredDurationMs = 4400)
            compose.setContent { BiliTheme {
                val input = LocalInputModeManager.current
                LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
                if (mounted.value) ResolvedPlayerScreen(
                    video = video, profile = PlaybackProfile.Guest, initialSource = source,
                    requestCookie = "SESSDATA=fixture; bili_jct=fixture; DedeUserID=1", playlist = listOf(video),
                    nextSuggestion = null, relatedVideos = emptyList(), relatedLoading = false,
                    playbackEndBehavior = PlaybackEndBehavior.STOP, preferredCodec = settings.videoCodec,
                    preferredAudioTrackMode = settings.audioTrackMode,
                    deviceCapabilities = PlaybackDeviceCapabilities.detect(context), skipOpeningEndingEnabled = false,
                    defaultPlaybackSpeed = 1f, subtitleDefaultEnabled = false, subtitleFontSize = settings.subtitleFontSize,
                    onSubtitleFontSizeChanged = {}, subtitleBackgroundEnabled = false, onSubtitleBackgroundEnabledChanged = {},
                    automaticStallRecoveryCount = 0, onAutomaticStallRecovery = {}, onRecoveryBudgetReset = {}, onCompatibilityPlaybackSource = { _, _ -> }, compatibilityFallbackAttempted = false, onRefreshPlaybackSource = { _, _ -> }, onRetryPlaybackSource = { _, _ -> },
                    failedPlaybackUrls = emptySet(), onPlaybackUrlsFailed = {}, onSkipOpeningEndingChanged = {},
                    danmakuEnabled = false, danmakuArea = 100, danmakuSize = settings.danmakuFontSize,
                    danmakuOpacity = 75, danmakuSpeed = settings.danmakuSpeed,
                    danmakuFilters = DanmakuFilters(false, false, false, false),
                    onDanmakuEnabledChanged = {}, onDanmakuAreaChanged = {}, onDanmakuSizeChanged = {},
                    onDanmakuOpacityChanged = {}, onDanmakuSpeedChanged = {}, onDanmakuFilterScrollChanged = {},
                    onDanmakuFilterTopChanged = {}, onDanmakuFilterBottomChanged = {}, onDanmakuFilterColorChanged = {},
                    onTemporaryQualityChanged = {}, onPlayVideo = { _, _, _, _ -> }, onPlayVideoFromDetail = { _, _, _, _ -> },
                    onOpenVideo = {}, onOpenCreator = { _, _, _ -> }, onBack = {}, onPlaybackCheckpoint = { _, _, _, _, _ -> },
                    playbackSyncRepository = (context.applicationContext as BiliApplication).playbackSyncRepository,
                    onPlaybackReady = {},
                )
            } }
            compose.onNodeWithContentDescription("更多").performClick()
            compose.waitUntil(5000) { compose.onAllNodes(hasText("点赞") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { compose.onAllNodesWithText("已点赞").fetchSemanticsNodes().isNotEmpty() }
            action("点赞").assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { compose.onAllNodesWithText("测试投币失败", substring = true).fetchSemanticsNodes().isNotEmpty() }
            action("投币").assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { compose.onAllNodesWithText("已投币").fetchSemanticsNodes().isNotEmpty() }
            action("投币").assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { compose.onAllNodesWithText("测试收藏夹").fetchSemanticsNodes().isNotEmpty() }
            remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) { compose.onAllNodes(hasText("收藏") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { compose.onAllNodesWithText("测试收藏夹").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("测试收藏夹").performClick()
            compose.onNodeWithText("保存收藏夹").performClick()
            compose.waitUntil(5000) { compose.onAllNodes(hasText("收藏") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("已收藏").assertExists()
            assertEquals(1, mutations.count { it.endsWith("/archive/like") })
            assertEquals(2, mutations.count { it.endsWith("/coin/add") })
            assertEquals(1, mutations.count { it.endsWith("/resource/deal") })
            remote(KeyEvent.KEYCODE_BACK)
            compose.onNodeWithText("常用操作").assertDoesNotExist()
        } finally {
            compose.runOnIdle { mounted.value = false }
            compose.waitForIdle()
            field.set(null, original)
            media.delete()
        }
    }
    private fun action(label: String) = compose.onNode(hasText(label) and hasClickAction())
    private fun remote(key: Int) { instrumentation.sendKeyDownUpSync(key); compose.waitForIdle() }
}
