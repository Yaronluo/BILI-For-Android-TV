package com.bili.tv.player

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.bili.tv.BiliApplication
import com.bili.tv.data.*
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Real ExoPlayer, renderer, protobuf and segment loader with deterministic local responses. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class DanmakuPlaybackDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun resumeLoadsTargetFirstAndRemotePauseSeekAndSpeedKeepRendererAlive() {
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val requests = CopyOnWriteArrayList<Int>()
        val metadataRequests = AtomicInteger()
        BiliApiClient.danmakuWindows.remove(21, "")
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            val body = when {
                path.endsWith("/dm/web/view") -> {
                    metadataRequests.incrementAndGet()
                    message { bytes(4, message { number(1, 360_000); number(2, 4) }) }
                }
                path.endsWith("/dm/web/seg.so") -> {
                    val index = request.url.queryParameter("segment_index")!!.toInt()
                    requests.add(index)
                    segment(index)
                }
                else -> """{"code":0,"data":{"list":[],"count":0}}""".toByteArray()
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/octet-stream".toMediaType())).build()
        }.build())
        val context = instrumentation.targetContext
        val media = File(context.cacheDir, "danmaku-window.mp4")
        val mounted = mutableStateOf(true)
        val marker = SystemClock.elapsedRealtime().toString()
        val priorEvents = DiagnosticLogger.readRecent(1000).toSet()
        try {
            instrumentation.context.assets.open("danmaku-window.mp4").use { input -> media.outputStream().use(input::copyTo) }
            val settings = BiliSettings()
            val video = VideoItem("danmaku-$marker", "弹幕加载滚动测试", "", "", "20:00", "视频", "", 0, 0, "",
                aid = 21, bvid = "BV21", cid = 21, durationSeconds = 1200, progressSeconds = 720)
            val quality = BiliApiClient.PlaybackQuality(0, "原画")
            val source = BiliApiClient.PlaybackSource(media.toURI().toString(), quality = quality,
                availableQualities = listOf(quality), declaredDurationMs = 1_200_000)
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
                    danmakuEnabled = true, danmakuArea = 100, danmakuSize = settings.danmakuFontSize,
                    danmakuOpacity = 75, danmakuSpeed = settings.danmakuSpeed,
                    danmakuFilters = DanmakuFilters(),
                    onDanmakuEnabledChanged = {}, onDanmakuAreaChanged = {}, onDanmakuSizeChanged = {},
                    onDanmakuOpacityChanged = {}, onDanmakuSpeedChanged = {}, onDanmakuFilterScrollChanged = {},
                    onDanmakuFilterTopChanged = {}, onDanmakuFilterBottomChanged = {}, onDanmakuFilterColorChanged = {},
                    onTemporaryQualityChanged = {}, onPlayVideo = { _, _, _, _ -> }, onPlayVideoFromDetail = { _, _, _, _ -> },
                    onOpenVideo = {}, onOpenCreator = { _, _, _ -> }, onBack = {}, onPlaybackCheckpoint = { _, _, _, _, _ -> },
                    playbackSyncRepository = (context.applicationContext as BiliApplication).playbackSyncRepository,
                    onPlaybackReady = {},
                )
                }
            } }
            compose.waitUntil(15_000) { requests.size >= 3 }
            assertEquals("Resume must not wait for segment 1", 3, requests.first())
            assertFalse(requests.contains(1))
            var player: Player? = null
            compose.runOnUiThread {
                val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
                player = findPlayer(activity.window.decorView)
            }
            val active = requireNotNull(player)
            compose.waitUntil(5000) { var playing = false; compose.runOnUiThread { playing = active.isPlaying }; playing }
            SystemClock.sleep(1800)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { var paused = false; compose.runOnUiThread { paused = !active.playWhenReady }; paused }
            var before = 0L
            compose.runOnUiThread { before = active.currentPosition }
            SystemClock.sleep(400)
            compose.runOnUiThread { assertTrue(kotlin.math.abs(active.currentPosition - before) < 80) }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { var playing = false; compose.runOnUiThread { playing = active.isPlaying }; playing }
            compose.runOnUiThread { active.setPlaybackSpeed(2f); active.seekTo(10_000) }
            compose.waitUntil(10_000) { requests.contains(1) }
            compose.waitUntil(10_000) {
                DiagnosticLogger.readRecent(1000).any { it !in priorEvents && it.contains(" | danmaku | first_visible") &&
                    metric(it, "positionMs") in 10_000.0..30_000.0 }
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(10_000) {
                DiagnosticLogger.readRecent(1000).any { it !in priorEvents && it.contains(" | danmaku | render_summary") &&
                    metric(it, "positionMs") in 10_000.0..30_000.0 &&
                    it.contains("bitmapCacheHits=") && metric(it, "bitmapCacheHits") > 0 && metric(it, "onScreenMax") > 0 }
            }
            compose.runOnUiThread { assertEquals(2f, active.playbackParameters.speed, 0f); assertFalse(active.playWhenReady) }
            assertTrue(DiagnosticLogger.readRecent(1000).any { it.contains("window_segment_ready") && it.contains("targetSegment=3") })
            // Exercise cache reuse separately from the initial remote focus/pause sequence.
            compose.runOnUiThread { mounted.value = false }
            compose.waitForIdle()
            compose.runOnUiThread { mounted.value = true }
            compose.waitUntil(10_000) {
                DiagnosticLogger.readRecent(1000).any { it !in priorEvents && it.contains(" | danmaku | window_cache_hit") }
            }
            compose.waitUntil(10_000) {
                var playing = false
                compose.runOnUiThread {
                    val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
                    playing = findPlayer(activity.window.decorView)?.isPlaying == true
                }
                playing
            }
            assertEquals("Reopening must reuse metadata", 1, metadataRequests.get())
            assertEquals("Reopening must reuse the current segment", 1, requests.count { it == 3 })
        } finally {
            compose.runOnUiThread { mounted.value = false }
            compose.waitForIdle()
            field.set(null, original)
            BiliApiClient.danmakuWindows.remove(21, "")
            media.delete()
        }
    }

    private fun metric(line: String, key: String) = Regex("(?:^| )$key=([0-9.]+)").find(line)?.groupValues?.get(1)?.toDouble() ?: 0.0
    private fun findPlayer(view: View): Player? = when (view) {
        is PlayerView -> view.player
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findPlayer(view.getChildAt(it)) }
        else -> null
    }

    private fun segment(index: Int) = message {
        repeat(1800) { i -> bytes(1, message {
            number(1, index * 10_000L + i)
            number(2, (index - 1L) * 360_000 + i * 200L)
            number(3, listOf(1L, 4L, 5L, 6L)[i % 4])
            number(4, 25); number(5, 0xFFFFFF)
            bytes(7, "滚动弹幕 ${i % 20}".toByteArray())
        }) }
    }

    private fun message(block: Proto.() -> Unit): ByteArray = Proto().apply(block).out.toByteArray()
    private class Proto {
        val out = ByteArrayOutputStream()
        private fun varint(value: Long) {
            var v = value
            while (v > 127) { out.write(((v and 127) or 128).toInt()); v = v ushr 7 }
            out.write(v.toInt())
        }
        fun number(field: Int, value: Long) { varint(field * 8L); varint(value) }
        fun bytes(field: Int, value: ByteArray) { varint(field * 8L + 2); varint(value.size.toLong()); out.write(value) }
    }
}
