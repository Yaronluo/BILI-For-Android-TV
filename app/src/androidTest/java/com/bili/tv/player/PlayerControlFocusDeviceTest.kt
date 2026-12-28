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
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Exercises the real animated toolbar and player root with consecutive remote inputs. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class PlayerControlFocusDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun rapidBackThenUpOrDownRestoresVisiblePlayButton() = withPlayer {
        // Pause the local clip so completion cannot hide a focus regression.
        compose.waitUntil(5000) { compose.onAllNodesWithContentDescription("暂停").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("暂停").performClick()
        repeat(20) { iteration ->
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            android.os.SystemClock.sleep(listOf(0L, 16L, 80L, 160L)[iteration % 4])
            instrumentation.sendKeyDownUpSync(if (iteration % 2 == 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN)
            awaitPlayFocus()
        }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
        compose.waitForIdle()
        compose.onNode(isFocused() and hasContentDescription("播放进度", substring = true)).assertIsDisplayed()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        awaitPlayFocus()
    }

    @Test fun closingPanelReturnsFocusToToolbarAfterRemount() = withPlayer {
        compose.onNodeWithContentDescription("弹幕").performClick()
        compose.waitForIdle()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5000) {
            compose.onAllNodes(isFocused() and (hasContentDescription("播放") or hasContentDescription("暂停")))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(isFocused()).assertIsDisplayed()
    }

    @Test fun networkRefreshRestoresPausedPositionWithoutShowingResumePrompt() =
        withPlayer(initialNetworkResume = 1_500L to false) {
            awaitPlayFocus()
            compose.waitUntil(5000) {
                compose.onAllNodes(hasContentDescription("播放进度 00:01", substring = true))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            repeat(5) {
                compose.waitForIdle()
                compose.onNodeWithContentDescription("播放").assertIsFocused()
                compose.onNode(hasContentDescription("播放进度 00:01", substring = true)).assertIsDisplayed()
            }
            compose.onNode(hasContentDescription("已为您定位到", substring = true)).assertDoesNotExist()
        }

    private fun awaitPlayFocus() {
        compose.waitUntil(5000) {
            compose.onAllNodes(isFocused() and hasContentDescription("播放")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("播放").assertIsFocused().assertIsDisplayed()
    }

    private fun withPlayer(initialNetworkResume: Pair<Long, Boolean>? = null, check: () -> Unit) {
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        field.set(null, original.newBuilder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"code":0,"data":{"list":[],"count":0}}""".toResponseBody("application/json".toMediaType())).build()
        }.build())
        val context = instrumentation.targetContext
        val media = File(context.cacheDir, "focus-recovery.mp4")
        val mounted = mutableStateOf(true)
        try {
            instrumentation.context.assets.open("duration-tail.mp4").use { input -> media.outputStream().use(input::copyTo) }
            val settings = BiliSettings()
            val video = VideoItem("focus-recovery", "焦点恢复测试", "", "", "00:06", "视频", "", 0, 0, "",
                aid = 20, bvid = "BV20", cid = 20, durationSeconds = 6)
            val quality = BiliApiClient.PlaybackQuality(0, "原画")
            val source = BiliApiClient.PlaybackSource(media.toURI().toString(), quality = quality,
                availableQualities = listOf(quality), declaredDurationMs = 4400)
            compose.setContent { BiliTheme {
                val input = LocalInputModeManager.current
                LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
                if (mounted.value) ResolvedPlayerScreen(
                    video = video, profile = PlaybackProfile.Guest, initialSource = source,
                    requestCookie = "", playlist = listOf(video),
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
                    initialNetworkResume = initialNetworkResume,
                )
            } }
            check()
        } finally {
            compose.runOnIdle { mounted.value = false }
            compose.waitForIdle()
            field.set(null, original)
            media.delete()
        }
    }
}
