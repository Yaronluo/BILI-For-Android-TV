package com.bili.tv.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.bili.tv.BiliApplication
import com.bili.tv.data.*
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Real WebSocket protocol, ExoPlayer, render pixels and remote keys with isolated fixtures. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LiveDanmakuPlaybackDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun liveMessagesSurviveSeekPauseToggleAndReleaseOnExit() = exercise(false)

    @Test fun denseLiveStreamKeepsActiveLanesStableAcrossHistoryRecycling() = exercise(true)

    private fun exercise(dense: Boolean) {
        fun remote(key: Int) {
            instrumentation.sendKeyDownUpSync(key)
            compose.mainClock.advanceTimeBy(200)
            compose.waitForIdle()
            SystemClock.sleep(160)
        }
        val server = MockWebServer()
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        server.useHttps(serverTls.sslSocketFactory(), false)
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager).build()
        val sockets = CopyOnWriteArrayList<WebSocket>()
        val connections = AtomicInteger()
        val closed = AtomicInteger()
        repeat(4) {
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (ByteBuffer.wrap(bytes.toByteArray()).getInt(8) == 7) {
                        connections.incrementAndGet()
                        sockets.add(webSocket)
                        webSocket.send(LiveDanmakuProtocol.packet(8, """{"code":0}""".toByteArray()).toByteString())
                    }
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { sockets.remove(webSocket); closed.incrementAndGet() }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { sockets.remove(webSocket); closed.incrementAndGet(); webSocket.close(code, null) }
            }))
        }
        val socketUrl = server.url("/sub").toString()
        val context = instrumentation.targetContext
        val media = File(context.cacheDir, "live-danmaku-fixture.mp4")
        val mounted = mutableStateOf(true)
        val enabled = mutableStateOf(true)
        var player: Player? = null
        var renderer: DanmakuRenderView? = null
        val producer = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            var count = 0
            while (true) {
                sockets.forEach { socket ->
                    repeat(if (dense) 24 else 1) {
                    val json = """{"cmd":"DANMU_MSG","info":[[0,1,25,16711680],"LIVE-PIXEL-${count++}"]}"""
                    socket.send(LiveDanmakuProtocol.packet(5, json.toByteArray()).toByteString())
                    }
                }
                delay(if (dense) 100 else 300)
            }
        }
        try {
            instrumentation.context.assets.open("danmaku-window.mp4").use { input -> media.outputStream().use(input::copyTo) }
            val settings = BiliSettings()
            val video = VideoItem("live-fixture", "直播弹幕设备测试", "", "", "", "直播", "", 0, 0, "", liveRoomId = 123)
            val quality = BiliApiClient.PlaybackQuality(0, "原画")
            val source = BiliApiClient.PlaybackSource(media.toURI().toString(), quality = quality, availableQualities = listOf(quality))
            compose.setContent { BiliTheme {
                val input = LocalInputModeManager.current
                if (mounted.value) {
                    LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
                    ResolvedPlayerScreen(
                        video = video, profile = PlaybackProfile.Guest, initialSource = source,
                        requestCookie = "", playlist = listOf(video), nextSuggestion = null,
                        relatedVideos = emptyList(), relatedLoading = false,
                        playbackEndBehavior = PlaybackEndBehavior.STOP, preferredCodec = settings.videoCodec,
                        preferredAudioTrackMode = settings.audioTrackMode,
                        deviceCapabilities = PlaybackDeviceCapabilities.detect(context), skipOpeningEndingEnabled = false,
                        defaultPlaybackSpeed = 1f, subtitleDefaultEnabled = false, subtitleFontSize = settings.subtitleFontSize,
                        onSubtitleFontSizeChanged = {}, subtitleBackgroundEnabled = false, onSubtitleBackgroundEnabledChanged = {},
                        automaticStallRecoveryCount = 0, onAutomaticStallRecovery = {}, onRecoveryBudgetReset = {}, onCompatibilityPlaybackSource = { _, _ -> }, compatibilityFallbackAttempted = false, onRefreshPlaybackSource = { _, _ -> }, onRetryPlaybackSource = { _, _ -> },
                        failedPlaybackUrls = emptySet(), onPlaybackUrlsFailed = {}, onSkipOpeningEndingChanged = {},
                        danmakuEnabled = enabled.value, danmakuArea = 100, danmakuSize = settings.danmakuFontSize,
                        danmakuOpacity = 75, danmakuSpeed = settings.danmakuSpeed, danmakuFilters = DanmakuFilters(),
                        onDanmakuEnabledChanged = { enabled.value = it }, onDanmakuAreaChanged = {}, onDanmakuSizeChanged = {},
                        onDanmakuOpacityChanged = {}, onDanmakuSpeedChanged = {}, onDanmakuFilterScrollChanged = {},
                        onDanmakuFilterTopChanged = {}, onDanmakuFilterBottomChanged = {}, onDanmakuFilterColorChanged = {},
                        onTemporaryQualityChanged = {}, onPlayVideo = { _, _, _, _ -> }, onPlayVideoFromDetail = { _, _, _, _ -> },
                        onOpenVideo = {}, onOpenCreator = { _, _, _ -> }, onBack = { mounted.value = false }, onPlaybackCheckpoint = { _, _, _, _, _ -> },
                        playbackSyncRepository = (context.applicationContext as BiliApplication).playbackSyncRepository,
                        onPlaybackReady = {},
                        liveDanmakuStream = { room, cookie -> LiveDanmakuClient.stream(room, cookie, client,
                            connectionProvider = { LiveDanmakuConnection(room, "fixture", listOf(socketUrl), 0, "", "") }, retryDelayMs = 10) },
                    )
                }
            } }
            compose.waitUntil(15_000) {
                compose.runOnUiThread {
                    val root = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first().window.decorView
                    player = find(root) { (it as? PlayerView)?.player }
                    renderer = find(root) { it as? DanmakuRenderView }
                }
                renderer != null && connections.get() == 1
            }
            fun awaitPixels() = compose.waitUntil(10_000) {
                var pixels = false
                compose.runOnUiThread {
                    val root = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first().window.decorView
                    renderer = find(root) { it as? DanmakuRenderView }
                    renderer?.let { view ->
                        if (view.width > 0 && view.height > 0) {
                            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                            view.draw(Canvas(bitmap))
                            val colors = IntArray(bitmap.width * bitmap.height)
                            bitmap.getPixels(colors, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                            pixels = colors.count { android.graphics.Color.alpha(it) > 50 && android.graphics.Color.red(it) > 120 } > 40
                            bitmap.recycle()
                        }
                    }
                }
                pixels
            }
            awaitPixels()
            if (dense) {
                var revision = -1L
                var previous = emptyList<PreparedDanmaku>()
                var comparisons = 0
                val until = SystemClock.elapsedRealtime() + 26_000
                while (SystemClock.elapsedRealtime() < until) {
                    compose.runOnUiThread {
                        val (currentRevision, current) = renderer!!.livePlacementSnapshot()
                        if (revision < 0) revision = currentRevision
                        assertEquals("History recycling must not rebuild the renderer", revision, currentRevision)
                        val now = SystemClock.elapsedRealtime()
                        val byId = current.associateBy { it.item.id }
                        previous.filter { now - it.item.timeMs < 8500 }.forEach { before ->
                            assertSame("An active comment must keep its lane and start time", before, byId[before.item.id])
                            comparisons++
                        }
                        val lanes = current.groupBy { it.lane }
                        lanes.values.forEach { comments ->
                            val positions = comments.map { item ->
                                val x = renderer!!.width - (renderer!!.width + item.textWidthPx) *
                                    ((now - item.item.timeMs) / 9000f)
                                x to item.textWidthPx
                            }.sortedBy { it.first }
                            positions.zipWithNext().forEach { (left, right) ->
                                assertTrue("Live comments in one lane must not overlap", left.first + left.second <= right.first + 1f)
                            }
                        }
                        previous = current
                    }
                    // Pump Compose's test clock so the real 200ms publish coroutine
                    // continues while native View/Socket time still advances in wall time.
                    compose.mainClock.advanceTimeBy(200)
                    compose.waitForIdle()
                    SystemClock.sleep(200)
                }
                assertTrue("The test must observe continuous active comments", comparisons > 100)
                android.util.Log.i("LiveDanmakuTest", "STABLE_RECYCLE durationMs=26000 comparisons=$comparisons")
            }
            compose.runOnUiThread { player!!.seekTo(45_000) }
            compose.waitUntil(10_000) { var playing = false; compose.runOnUiThread { playing = player!!.isPlaying }; playing }
            awaitPixels()
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { var paused = false; compose.runOnUiThread { paused = !player!!.playWhenReady }; paused }
            SystemClock.sleep(1200)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNodeWithText("正在同步直播，追赶实时画面").assertExists()
            compose.waitUntil(5000) { var playing = false; compose.runOnUiThread { playing = player!!.isPlaying }; playing }
            compose.runOnUiThread {
                assertTrue("Live resume must discard the paused 45-second buffer", player!!.currentPosition < 10_000)
            }
            assertEquals("Live synchronization must keep the danmaku connection", 1, connections.get())
            awaitPixels()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            SystemClock.sleep(200)
            compose.runOnUiThread { player!!.seekTo(30_000) }
            compose.waitUntil(5000) { var playing = false; compose.runOnUiThread { playing = player!!.isPlaying }; playing }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { var paused = false; compose.runOnUiThread { paused = !player!!.playWhenReady }; paused }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { var playing = false; compose.runOnUiThread { playing = player!!.isPlaying }; playing }
            compose.runOnUiThread {
                assertTrue("Toolbar resume must synchronize live playback too", player!!.currentPosition < 10_000)
            }
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            SystemClock.sleep(200)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitForIdle()
            compose.onNodeWithText("弹幕设置").assertExists()
            SystemClock.sleep(200)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { !enabled.value }
            compose.waitUntil(5000) { closed.get() >= 1 }
            assertEquals(1, connections.get())
            SystemClock.sleep(200)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { enabled.value }
            compose.waitUntil(5000) { connections.get() == 2 }
            compose.runOnUiThread {
                val root = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first().window.decorView
                renderer = find(root) { it as? DanmakuRenderView }
            }
            awaitPixels()
            remote(KeyEvent.KEYCODE_BACK)
            SystemClock.sleep(200)
            remote(KeyEvent.KEYCODE_BACK)
            SystemClock.sleep(200)
            remote(KeyEvent.KEYCODE_BACK)
            SystemClock.sleep(200)
            if (mounted.value) remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) { !mounted.value && closed.get() >= 2 }
            assertEquals(2, connections.get())
        } finally {
            compose.runOnUiThread { mounted.value = false }
            compose.waitForIdle()
            producer.cancel()
            sockets.forEach { it.cancel() }
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
            server.shutdown()
            media.delete()
        }
    }

    private fun <T> find(view: View, select: (View) -> T?): T? = select(view)
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it), select) } }
}
