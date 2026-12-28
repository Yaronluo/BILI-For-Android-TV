package com.bili.tv.player

import android.graphics.Bitmap
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.bili.tv.BiliApplication
import com.bili.tv.data.*
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The real player and remote keys, with a video ending at 4s and audio ending at 4.4s. */
class PlaybackTailDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ends = CopyOnWriteArrayList<Triple<Long, Long, Long>>()
    private val next = CopyOnWriteArrayList<VideoItem>()
    private var id = ""
    private val mounted = mutableStateOf(true)
    private lateinit var fixture: File

    @After fun cleanup() {
        compose.runOnUiThread { mounted.value = false }
        compose.waitForIdle()
        if (::fixture.isInitialized) fixture.delete()
        if (DiagnosticLogger.isRecording) DiagnosticLogger.stopRecording()
    }

    private fun show(behavior: PlaybackEndBehavior = PlaybackEndBehavior.STOP) {
        id = "tail-device-${SystemClock.uptimeMillis()}"
        val context = instrumentation.targetContext
        fixture = File(context.cacheDir, "$id.mp4")
        instrumentation.context.assets.open("duration-tail.mp4").use { input -> fixture.outputStream().use(input::copyTo) }
        if (DiagnosticLogger.isRecording) DiagnosticLogger.stopRecording()
        DiagnosticLogger.startRecording()
        val app = context.applicationContext as BiliApplication
        val settings = BiliSettings()
        val video = VideoItem(id, "末尾补齐测试", "", "", "00:06", "", "", 0, 0, "", durationSeconds = 6L)
        val quality = BiliApiClient.PlaybackQuality(0, "原画")
        val source = BiliApiClient.PlaybackSource(fixture.toURI().toString(), quality = quality, availableQualities = listOf(quality), declaredDurationMs = 4400L)
        compose.setContent {
            BiliTheme {
                if (mounted.value) ResolvedPlayerScreen(
                    video = video, profile = PlaybackProfile.Guest, initialSource = source,
                    requestCookie = "", playlist = listOf(video, video.copy(id = "$id-next", title = "下一集")),
                    nextSuggestion = null, relatedVideos = emptyList(), relatedLoading = false,
                    playbackEndBehavior = behavior, preferredCodec = settings.videoCodec,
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
                    onTemporaryQualityChanged = {}, onPlayVideo = { item, _, _, _ -> next.add(item) },
                    onPlayVideoFromDetail = { _, _, _, _ -> }, onOpenVideo = {}, onOpenCreator = { _, _, _ -> }, onBack = {},
                    onPlaybackCheckpoint = { _, position, duration, finished, _ ->
                        if (finished) ends.add(Triple(position, duration, SystemClock.uptimeMillis()))
                    }, playbackSyncRepository = app.playbackSyncRepository, onPlaybackReady = {},
                )
            }
        }
    }

    private fun events(name: String) = DiagnosticLogger.readRecent(1000).filter { it.contains(" | player | $name") && it.contains("videoId=$id") }
    private fun remote(key: Int) = instrumentation.sendKeyDownUpSync(key)
    private fun awaitTail() = compose.waitUntil(15000) { events("tail_started").isNotEmpty() }

    private fun videoFrame(): Bitmap {
        var surface: SurfaceView? = null
        fun find(view: View): SurfaceView? = when (view) {
            is SurfaceView -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        instrumentation.runOnMainSync {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            surface = find(activity.window.decorView)
        }
        val view = requireNotNull(surface)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val latch = CountDownLatch(1)
        var status = -1
        instrumentation.runOnMainSync {
            PixelCopy.request(view, bitmap, { status = it; latch.countDown() }, Handler(Looper.getMainLooper()))
        }
        assertTrue(latch.await(3, TimeUnit.SECONDS))
        assertEquals(PixelCopy.SUCCESS, status)
        return bitmap
    }

    @Test fun naturalEndKeepsLastFramePauseResumesAndStopsAtOfficialTime() {
        show()
        awaitTail()
        val started = SystemClock.uptimeMillis()
        val event = events("tail_started").last()
        val mediaEnd = Regex("mediaEndMs=([0-9]+)").find(event)!!.groupValues[1].toLong()
        assertTrue("Must wait for the longer audio, got $mediaEnd", mediaEnd in 4350L..4550L)
        assertTrue(ends.isEmpty())
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        val before = videoFrame()
        Thread.sleep(1800)
        assertTrue("Pause must suspend the short tail", ends.isEmpty())
        val after = videoFrame()
        val colors = (1..20).map { i -> before.getPixel(before.width * i / 21, before.height / 2) }
        assertTrue("Real video frame must remain visible", colors.distinct().size > 5)
        assertEquals(colors, (1..20).map { i -> after.getPixel(after.width * i / 21, after.height / 2) })
        before.recycle(); after.recycle()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(8000) { ends.isNotEmpty() }
        assertEquals(6000L, ends.single().first)
        assertEquals(6000L, ends.single().second)
        assertTrue(ends.single().third - started >= 2500L)
        compose.onNodeWithText("00:06 / 00:06", substring = true).assertExists()
        assertTrue(next.isEmpty())
        videoFrame().useBitmap {
            File(instrumentation.targetContext.getExternalFilesDir(null), "duration-tail-stop.png").outputStream().use { out -> it.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
    }

    @Test fun remoteSeekToOfficialEndpointFinishesImmediatelyAndPlaysNextOnce() {
        show(PlaybackEndBehavior.PLAY_NEXT)
        compose.waitUntil(15000) { events("state_changed").any { it.contains("state=ready", ignoreCase = true) } }
        remote(KeyEvent.KEYCODE_BACK)
        Thread.sleep(250)
        val start = SystemClock.uptimeMillis()
        // Hidden-controls Right is a real +10s preview, clamped to the official 6s endpoint.
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.waitUntil(2500) { ends.isNotEmpty() && next.isNotEmpty() }
        assertTrue(SystemClock.uptimeMillis() - start < 2000L)
        assertEquals(6000L, ends.single().first)
        assertEquals("$id-next", next.single().id)
        assertTrue(events("tail_started").isEmpty())
    }

    @Test fun naturalEndStartsNextOnlyAfterPadding() {
        show(PlaybackEndBehavior.PLAY_NEXT)
        awaitTail()
        val start = SystemClock.uptimeMillis()
        assertTrue(next.isEmpty())
        compose.waitUntil(5000) { next.isNotEmpty() }
        assertTrue("Do not switch at the shorter video timeline", SystemClock.uptimeMillis() - start >= 1100L)
        assertEquals(6000L, ends.single().first)
        assertEquals("$id-next", next.single().id)
    }

    @Test fun rewindFromPausedTailRestartsMediaAndClearsOldCompletion() {
        show()
        compose.waitUntil(15000) { events("state_changed").any { it.contains("state=ready") } }
        remote(KeyEvent.KEYCODE_BACK)
        awaitTail()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(ends.isEmpty())
        remote(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.waitUntil(3000) { events("state_changed").count { it.contains("state=ready") } >= 2 }
        Thread.sleep(1800)
        assertTrue("Old tail must not finish after a backward seek", ends.isEmpty())
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(12000) { ends.isNotEmpty() }
        assertEquals(2, events("tail_started").size)
        assertEquals(6000L, ends.single().first)
    }

    @Test fun replayWaitsForPaddingAndStartsANewTailEachCycle() {
        show(PlaybackEndBehavior.REPLAY)
        awaitTail()
        assertTrue(ends.isEmpty())
        compose.waitUntil(12000) { events("tail_started").size >= 2 }
        assertEquals(1, ends.size)
        assertEquals(6000L, ends.single().first)
        assertTrue(next.isEmpty())
    }

    private inline fun Bitmap.useBitmap(block: (Bitmap) -> Unit) { try { block(this) } finally { recycle() } }
}
