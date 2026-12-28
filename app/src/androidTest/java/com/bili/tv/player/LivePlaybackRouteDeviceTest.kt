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
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import kotlinx.coroutines.flow.emptyFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Real Media3 and player UI; all media/API requests remain inside the test fixture. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class LivePlaybackRouteDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun liveDecoderInitializationFailureLowersQualityAndStops() = liveDecoderRecovery(4001)
    @Test fun liveDecoderRuntimeFailureLowersQualityAndStops() = liveDecoderRecovery(4003)
    @Test fun malformedContainerRefreshesTwiceThenShowsStableRemoteRetry() = containerRecovery(3001)
    @Test fun malformedManifestRefreshesTwiceThenShowsStableRemoteRetry() = containerRecovery(3002)
    @Test fun unsupportedContainerRefreshesTwiceThenShowsStableRemoteRetry() = containerRecovery(3003)

    @Test fun anExistingEngineUsesTheCurrentRecoveryCount() = withPlayer(
        avoidFailed = true, initialRecoveries = MAX_AUTOMATIC_STALL_RECOVERIES,
    ) { fixture ->
        fixture.awaitFrame()
        compose.runOnIdle { fixture.recoveries = 0 }
        compose.waitForIdle()
        assertEquals(1, fixture.events("engine_prepare").size)
        compose.runOnIdle {
            injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", null, 3002))
        }
        compose.waitUntil(5_000) { fixture.refreshes.get() == 1 }
        assertTrue(fixture.events("network_error_recovery").single().contains("recoveryCount=0"))
    }

    private fun containerRecovery(code: Int) = withPlayer(true) { fixture ->
        fixture.awaitFrame()
        repeat(2) { attempt ->
            val frames = fixture.events("first_frame").size
            compose.runOnIdle { injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", null, code)) }
            compose.waitUntil(20_000) { fixture.refreshes.get() == attempt + 1 && fixture.events("first_frame").size > frames }
        }
        compose.runOnIdle { injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", null, code)) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsFocused().assertIsDisplayed()
        compose.onNodeWithText("当前媒体无法解析").assertIsDisplayed()
        compose.onNodeWithText("已尝试重新获取片源，请重试或选择其他视频。").assertIsDisplayed()
        repeat(5) { compose.waitForIdle(); compose.onNodeWithText("重新播放").assertIsFocused() }
        assertEquals(2, fixture.refreshes.get())
        assertEquals(0, fixture.preferenceChanges.get())
    }

    private fun liveDecoderRecovery(code: Int) = withPlayer(true) { fixture ->
        fixture.awaitFrame()
        repeat(3) {
            if (compose.onAllNodesWithText("电视无法解码当前视频").fetchSemanticsNodes().isEmpty()) {
                val frames = fixture.events("first_frame").size
                compose.runOnIdle { injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", null, code)) }
                compose.waitUntil(20_000) {
                    fixture.events("first_frame").size > frames ||
                        compose.onAllNodesWithText("电视无法解码当前视频").fetchSemanticsNodes().isNotEmpty()
                }
            }
        }
        assertTrue(fixture.events("quality_switch_success").any { "actualQuality=150" in it })
        assertEquals(0, fixture.preferenceChanges.get())
        fixture.assertReleaseBeforeNextPrepare()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("电视无法解码当前视频").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsFocused().assertIsDisplayed()
    }

    @Test fun repeatedLiveWindowCallbacksSurviveReadyAndRefreshThenStop() = withPlayer(true) { fixture ->
        fixture.awaitFrame()
        // A renderer can deliver its first frame before the initial READY callback.
        // Establish the first READY before injecting, so the next READY proves recovery.
        compose.waitUntil(10_000) { fixture.events("state_changed").any { "state=ready" in it } }
        fun inject() = compose.runOnIdle {
            injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", null, 1002))
        }
        inject()
        compose.waitUntil(5_000) { fixture.events("live_window_recovery").size == 1 }
        // Reprepare reaches READY but cannot refill the shared target budget.
        compose.waitUntil(10_000) { fixture.events("state_changed").count { "state=ready" in it } >= 2 }
        inject()
        compose.waitUntil(10_000) { fixture.refreshes.get() == 1 && fixture.events("engine_prepare").size >= 2 }
        inject()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("直播进度持续落后").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsDisplayed().assertIsFocused()
        assertEquals(listOf("CATCH_UP", "REFRESH", "STOP"), fixture.events("live_window_recovery").map { it.substringAfter("action=").substringBefore(' ') })
        repeat(3) { compose.waitForIdle(); compose.onNodeWithText("重新播放").assertIsFocused() }
        assertEquals(1, fixture.refreshes.get())
    }

    @Test fun repeatedLiveWindowFailureTriesOneAlternateRouteThenStops() = withPlayer(
        avoidFailed = true, liveWindowBackup = true,
    ) { fixture ->
        fixture.awaitFrame()
        fun inject() = compose.runOnIdle {
            injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", null, 1002))
        }
        inject()
        compose.waitUntil(10_000) { fixture.events("live_window_recovery").size == 1 }
        inject()
        compose.waitUntil(10_000) { fixture.refreshes.get() == 1 && fixture.events("engine_prepare").size >= 2 }
        val frames = fixture.events("first_frame").size
        inject()
        compose.waitUntil(10_000) {
            fixture.requests.any { it.endsWith("window-backup.flv") } &&
                fixture.events("first_frame").size > frames
        }
        compose.onNodeWithText("重新播放").assertDoesNotExist()
        inject()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("直播进度持续落后").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsFocused()
        assertEquals(listOf("CATCH_UP", "REFRESH", "SWITCH_BACKUP", "STOP"),
            fixture.events("live_window_recovery").map { it.substringAfter("action=").substringBefore(' ') })
        assertEquals(1, fixture.refreshes.get())
    }

    @Test fun failedHlsSwitchesToFlvAndRemotePanelShowsTheActualQuality() = withPlayer(false) { fixture ->
        fixture.awaitFrame()
        assertTrue(fixture.requests.any { it.endsWith("index.m3u8") })
        assertTrue(fixture.requests.any { it.endsWith("live.flv") })
        assertTrue(fixture.events("network_error_recovery").any { "action=switch_backup" in it })
        fixture.assertReleaseBeforeNextPrepare()
        assertActualQualityWithRemote()
        assertEquals(0, fixture.preferenceChanges.get())
        assertEquals(0, fixture.refreshes.get())
        assertFalse(fixture.events("playback_error").any { "errorCode=3002" in it || "errorCode=3003" in it })
    }

    @Test fun refreshedSourceAvoidingHlsStartsFlvWithMatchingMetadata() = withPlayer(true) { fixture ->
        fixture.awaitFrame()
        assertFalse(fixture.requests.any { it.endsWith("index.m3u8") })
        assertTrue(fixture.requests.any { it.endsWith("live.flv") })
        compose.onNodeWithText("重新播放").assertDoesNotExist()
        assertActualQualityWithRemote()
        assertEquals(0, fixture.preferenceChanges.get())
        assertTrue(fixture.events("playback_error").isEmpty())
    }

    @Test fun malformedHlsRetriesACompatibleRouteAndRendersFrame() = withPlayer(false, malformedHls = true) { fixture ->
        fixture.awaitFrame()
        assertTrue(fixture.events("playback_error").any { "errorCode=3002" in it })
        assertTrue(fixture.requests.any { it.endsWith("live.flv") })
        fixture.assertReleaseBeforeNextPrepare()
        assertEquals(0, fixture.preferenceChanges.get())
    }

    private fun assertActualQualityWithRemote() {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.waitUntil(5_000) {
            compose.onAllNodes(isFocused() and hasContentDescription("暂停")).fetchSemanticsNodes().isNotEmpty()
        }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("弹幕").assertIsFocused().assertIsDisplayed()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("画质").assertIsFocused().assertIsDisplayed()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("当前画质：超清").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("当前画质：超清").assertIsDisplayed()
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused() and hasText("超清", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(isFocused()).assertIsDisplayed()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused() and hasContentDescription("暂停")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(isFocused()).assertIsDisplayed()
    }

    private inner class Fixture(val malformedHls: Boolean) {
        val id = "live-route-${UUID.randomUUID()}"
        val requests = CopyOnWriteArrayList<String>()
        val preferenceChanges = AtomicInteger()
        val refreshes = AtomicInteger()
        var recoveries by mutableIntStateOf(0)
        private val flv = instrumentation.context.assets.open("live-fallback.flv").use { it.readBytes() }
        val video = VideoItem(id, "直播线路恢复测试", "", "", "", "直播", "", 0, 0, "", liveRoomId = 123)
        val source = BiliApiClient.decodeLivePlaySource("""{"code":0,"data":{"live_status":1,"playurl_info":{"playurl":{"stream":[
          {"protocol_name":"http_hls","format":[{"format_name":"fmp4","codec":[{"codec_name":"avc","current_qn":400,"accept_qn":[400,250],"base_url":"/$id/index.m3u8","url_info":[{"host":"https://live-media.example","extra":""}]}]}]},
          {"protocol_name":"http_stream","format":[{"format_name":"flv","codec":[{"codec_name":"avc","current_qn":250,"accept_qn":[400,250,150],"base_url":"/$id/live.flv","url_info":[{"host":"https://live-media.example","extra":""}]}]}]}
        ]}}}}""")

        fun response(chain: okhttp3.Interceptor.Chain): Response {
            val request = chain.request()
            val path = request.url.encodedPath
            requests.add(path)
            val isMedia = request.url.host in setOf("live-media.example", "live-backup.example")
            val status = if (isMedia && path.endsWith("index.m3u8") && !malformedHls) 503 else 200
            val body = when {
                status != 200 -> "fixture unavailable".toByteArray()
                isMedia -> flv
                path.endsWith("getRoomPlayInfo") -> {
                    val quality = request.url.queryParameter("qn")?.toIntOrNull() ?: 150
                    """{"code":0,"data":{"live_status":1,"playurl_info":{"playurl":{"stream":[
                    {"protocol_name":"http_stream","format":[{"format_name":"flv","codec":[{"codec_name":"avc","current_qn":$quality,"accept_qn":[400,250,150],"base_url":"/$id/live-$quality.flv","url_info":[{"host":"https://live-media.example","extra":""}]}]}]}
                    ]}}}}""".toByteArray()
                }
                else -> """{"code":0,"data":{"list":[],"count":0,"subtitle":{"subtitles":[]}}}""".toByteArray()
            }
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
                .body(body.toResponseBody((if (isMedia) "video/x-flv" else "application/json").toMediaType())).build()
        }
        fun events(name: String) = DiagnosticLogger.readRecent(2_000).filter { " | player | $name" in it && "videoId=$id" in it }
        fun awaitFrame() = compose.waitUntil(30_000) { events("first_frame").isNotEmpty() }
        fun assertReleaseBeforeNextPrepare() {
            val lifecycle = DiagnosticLogger.readRecent(2_000).filter {
                "videoId=$id" in it && (" | player | engine_prepare" in it || " | player | engine_release_complete" in it)
            }
            assertTrue(lifecycle.size >= 3)
            assertTrue("engine_prepare" in lifecycle[0])
            assertTrue("engine_release_complete" in lifecycle[1])
            assertTrue("engine_prepare" in lifecycle[2])
        }
    }

    private fun withPlayer(avoidFailed: Boolean, malformedHls: Boolean = false,
        liveWindowBackup: Boolean = false, initialRecoveries: Int = 0, check: (Fixture) -> Unit) {
        val fixture = Fixture(malformedHls).apply { recoveries = initialRecoveries }
        val original = BiliHttpClient.client
        val clientField = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val recording = DiagnosticLogger.isRecording
        var mounted by mutableStateOf(true)
        var failed by mutableStateOf<Set<String>>(emptySet())
        var revision by mutableIntStateOf(0)
        val liveBudget = LiveWindowRecoveryBudget()
        val decoderBudget = DecoderRecoveryBudget()
        try {
            clientField.set(null, original.newBuilder().addInterceptor(fixture::response).build())
            if (!recording) DiagnosticLogger.startRecording()
            val settings = BiliSettings()
            val context = instrumentation.targetContext
            val selected = if (avoidFailed) fixture.source.avoidingFailedPlaybackUrls(setOf(fixture.source.url)) else fixture.source
            val source = if (liveWindowBackup) {
                val alternate = BiliApiClient.PlaybackVideoRoute(
                    "https://live-backup.example/${fixture.id}/window-backup.flv", "video/x-flv", selected.quality,
                )
                selected.copy(videoRoutes = selected.videoRoutes + alternate, videoBackupUrls = selected.videoBackupUrls + alternate.url)
            } else selected
            if (liveWindowBackup) failed = setOf(fixture.source.url)
            compose.setContent { BiliTheme {
                val input = LocalInputModeManager.current
                LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
                if (mounted) key(revision) { ResolvedPlayerScreen(
                    video = fixture.video, profile = PlaybackProfile.Guest, initialSource = source,
                    requestCookie = "", playlist = listOf(fixture.video),
                    nextSuggestion = null, relatedVideos = emptyList(), relatedLoading = false,
                    playbackEndBehavior = PlaybackEndBehavior.STOP, preferredCodec = settings.videoCodec,
                    preferredAudioTrackMode = settings.audioTrackMode,
                    deviceCapabilities = PlaybackDeviceCapabilities.detect(context), skipOpeningEndingEnabled = false,
                    defaultPlaybackSpeed = 1f, subtitleDefaultEnabled = false, subtitleFontSize = settings.subtitleFontSize,
                    onSubtitleFontSizeChanged = {}, subtitleBackgroundEnabled = false, onSubtitleBackgroundEnabledChanged = {},
                    automaticStallRecoveryCount = fixture.recoveries, onAutomaticStallRecovery = { fixture.recoveries++ },
                    onRecoveryBudgetReset = { fixture.recoveries = 0 },
                    onCompatibilityPlaybackSource = { _, _ -> }, compatibilityFallbackAttempted = false,
                    onRefreshPlaybackSource = { _, _ -> fixture.refreshes.incrementAndGet(); revision++ }, onRetryPlaybackSource = { _, _ -> },
                    failedPlaybackUrls = failed, onPlaybackUrlsFailed = { failed = failed + it }, onSkipOpeningEndingChanged = {},
                    danmakuEnabled = false, danmakuArea = 100, danmakuSize = settings.danmakuFontSize,
                    danmakuOpacity = 75, danmakuSpeed = settings.danmakuSpeed,
                    danmakuFilters = DanmakuFilters(false, false, false, false),
                    onDanmakuEnabledChanged = {}, onDanmakuAreaChanged = {}, onDanmakuSizeChanged = {},
                    onDanmakuOpacityChanged = {}, onDanmakuSpeedChanged = {}, onDanmakuFilterScrollChanged = {},
                    onDanmakuFilterTopChanged = {}, onDanmakuFilterBottomChanged = {}, onDanmakuFilterColorChanged = {},
                    onTemporaryQualityChanged = { fixture.preferenceChanges.incrementAndGet() },
                    onPlayVideo = { _, _, _, _ -> }, onPlayVideoFromDetail = { _, _, _, _ -> },
                    onOpenVideo = {}, onOpenCreator = { _, _, _ -> }, onBack = {}, onPlaybackCheckpoint = { _, _, _, _, _ -> },
                    playbackSyncRepository = (context.applicationContext as BiliApplication).playbackSyncRepository,
                    onPlaybackReady = {}, liveDanmakuStream = { _, _ -> emptyFlow() },
                    liveRecoveryBudget = liveBudget,
                    decoderRecoveryBudget = decoderBudget,
                ) }
            } }
            check(fixture)
        } finally {
            compose.runOnIdle { mounted = false }
            compose.waitForIdle()
            clientField.set(null, original)
            if (!recording) DiagnosticLogger.stopRecording()
        }
    }
}
