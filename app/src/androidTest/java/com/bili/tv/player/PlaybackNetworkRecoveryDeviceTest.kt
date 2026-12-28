package com.bili.tv.player

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.BiliApplication
import com.bili.tv.data.*
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Real PlayerScreen, Media3 HTTP failures, API source refresh, first frames and remote retry. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class PlaybackNetworkRecoveryDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun homeAndReturnRecreatesPlayerAtTheSamePosition() = backgroundAndReturn(paused = false)
    @Test fun homeAndReturnPreservesManualPauseAndRemoteFocus() = backgroundAndReturn(paused = true)
    @Test fun expiredForegroundSourceRefreshesBeforeLoadingAndKeepsProgress() = backgroundAndReturn(paused = false, expired = true)
    @Test fun expiredForegroundAudioRefreshPreservesPauseAndRemoteFocus() = backgroundAndReturn(paused = true, expired = true)

    private fun backgroundAndReturn(paused: Boolean, expired: Boolean = false) = withPlayer(compatible = true, longMedia = true,
        fault = if (expired) "expired-audio" else null) { fixture ->
        fixture.awaitFrame()
        val initialFrames = fixture.events("first_frame").size
        compose.runOnIdle { playbackTestPlayer().pause(); playbackTestPlayer().seekTo(2_000) }
        compose.waitUntil(10_000) { fixture.events("first_frame").size > initialFrames }
        lateinit var activity: android.app.Activity
        lateinit var previous: androidx.media3.exoplayer.ExoPlayer
        var position = 0L
        val frames = fixture.events("first_frame").size
        compose.runOnIdle {
            activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first()
            previous = playbackTestPlayer()
            if (!paused) previous.play()
            assertTrue(activity.moveTaskToBack(true))
        }
        // Wait off the Compose idling API: the stopped Activity intentionally has no frames.
        val until = android.os.SystemClock.uptimeMillis() + 15_000
        while (fixture.events("background_release").isEmpty() && android.os.SystemClock.uptimeMillis() < until)
            android.os.SystemClock.sleep(50)
        assertEquals(1, fixture.events("background_release").size)
        // ON_STOP can follow the Home transition much later than the remote press. Compare
        // the actual saved checkpoint and initial seek, not a later advancing playback clock.
        position = Regex(" positionMs=(\\d+)").find(fixture.events("background_release").single())!!.groupValues[1].toLong()
        assertTrue(position >= 2_000)
        instrumentation.runOnMainSync { assertTrue(previous.isReleased) }
        val expiredLoads = fixture.expiredAudioLoads.get()
        instrumentation.targetContext.startActivity(android.content.Intent(instrumentation.targetContext, activity.javaClass)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        compose.waitUntil(20_000) { fixture.events("first_frame").size > frames }
        compose.runOnIdle {
            assertNotSame(previous, playbackTestPlayer())
            assertEquals(!paused, playbackTestPlayer().playWhenReady)
            assertEquals(position, Regex(" resumeMs=(\\d+)").find(fixture.events("engine_create").last())!!.groupValues[1].toLong())
            if (paused) assertTrue(kotlin.math.abs(playbackTestPlayer().currentPosition - position) < 250)
            else assertTrue(playbackTestPlayer().currentPosition + 50 >= position)
        }
        assertTrue(fixture.events("playback_error").none { "errorCode=1003" in it })
        assertEquals(if (expired) 2 else 1, fixture.sourceRequests.get())
        assertTrue(fixture.events("playback_error").isEmpty())
        assertEquals(if (expired) 1 else 0, fixture.events("foreground_source_refresh").size)
        assertEquals("Returning must refresh before issuing another expired media request", expiredLoads, fixture.expiredAudioLoads.get())
        fixture.assertReleaseBeforeNextPrepare()
        if (paused) {
            compose.onNodeWithContentDescription("播放").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.runOnIdle { assertTrue(playbackTestPlayer().playWhenReady) }
        }
    }

    @Test fun confirmedSurfaceDetachTimeoutRebuildsOnceThenShowsRemoteRetry() = withPlayer(compatible = true) { fixture ->
        fixture.awaitFrame()
        val frames = fixture.events("first_frame").size
        fun timeout(operation: Int) = androidx.media3.common.PlaybackException("fixture",
            androidx.media3.exoplayer.ExoTimeoutException(operation), 1003)
        compose.runOnIdle {
            playbackTestPlayer().pause()
            injectPlaybackTestError(timeout(androidx.media3.exoplayer.ExoTimeoutException.TIMEOUT_OPERATION_DETACH_SURFACE))
        }
        compose.waitUntil(20_000) { fixture.events("first_frame").size > frames }
        compose.runOnIdle {
            assertFalse(playbackTestPlayer().playWhenReady)
            injectPlaybackTestError(timeout(androidx.media3.exoplayer.ExoTimeoutException.TIMEOUT_OPERATION_DETACH_SURFACE))
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsFocused()
        assertEquals(1, fixture.sourceRequests.get())
        fixture.assertReleaseBeforeNextPrepare()
    }

    @Test fun releaseTimeoutDoesNotEnterSurfaceRecoveryLoop() = withPlayer(compatible = true) { fixture ->
        fixture.awaitFrame()
        val prepares = fixture.events("engine_prepare").size
        compose.runOnIdle { injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture",
            androidx.media3.exoplayer.ExoTimeoutException(androidx.media3.exoplayer.ExoTimeoutException.TIMEOUT_OPERATION_RELEASE), 1003)) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsFocused()
        assertEquals(prepares, fixture.events("engine_prepare").size)
    }

    @Test fun http403RefreshesSourceAndRendersFrame() = withPlayer(fault = "http403") { fixture ->
        fixture.awaitFrame()
        assertEquals(2, fixture.sourceRequests.get())
        assertTrue(fixture.events("network_error_recovery").any { "action=refresh_source" in it })
        fixture.assertReleaseBeforeNextPrepare()
    }

    @Test fun expiredHttp403RefreshesWithoutRetryingTheExpiredUrl() = withPlayer(fault = "expired-http403") { fixture ->
        fixture.awaitFrame()
        assertEquals(2, fixture.sourceRequests.get())
        assertEquals(1, fixture.requests.count { it.endsWith("primary.mp4") })
        assertEquals(1, fixture.events("expired_source_refresh").size)
        fixture.assertReleaseBeforeNextPrepare()
        compose.onNodeWithText("重新播放").assertDoesNotExist()
    }

    @Test fun malformedDashContainerFallsBackToProgressiveMp4() = withPlayer(
        separateAudio = true,
        persistent = true,
        fault = "malformed-dash",
    ) { fixture ->
        fixture.awaitFrame()
        assertEquals(1, fixture.events("compatibility_fallback").size)
        assertEquals(1, fixture.events("resolve_success").count { "compatibilityFallback=true" in it })
        assertTrue(fixture.events("network_error_recovery").any { "action=switch_backup" in it })
        assertTrue(fixture.events("network_error_recovery").any { "action=give_up" in it })
        compose.onNodeWithText("重新播放").assertDoesNotExist()
    }

    @Test fun dashHttp567FallsBackToProgressiveMp4BeforeGivingUp() = withPlayer(
        separateAudio = true,
        persistent = true,
        fault = "http567",
    ) { fixture ->
        fixture.awaitFrame()
        assertEquals(1, fixture.events("compatibility_fallback").size)
        assertEquals(1, fixture.events("resolve_success").count { "compatibilityFallback=true" in it })
        assertTrue(fixture.events("network_error_recovery").any { "action=give_up" in it })
        compose.onNodeWithText("重新播放").assertDoesNotExist()
        assertTrue(fixture.requests.any { it.endsWith("/x/player/playurl") })
        assertTrue(fixture.sourceRequests.get() >= 4)
    }

    @Test fun dashHttp567WithStalledMp4OnTheSameHostDoesNotRestartRecovery() = withPlayer(
        separateAudio = true,
        persistent = true,
        fault = "http567-stalled-mp4",
    ) { fixture ->
        compose.waitUntil(60_000) {
            compose.onAllNodesWithText("兼容播放连接未响应，请按重试重新连接。")
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("重新播放").assertIsFocused()
        assertEquals(1, fixture.events("compatibility_fallback").size)
        assertEquals(1, fixture.events("resolve_success").count { "compatibilityFallback=true" in it })
        assertEquals(2, fixture.compatibilityRequests.get())
        assertTrue(fixture.events("compatibility_stall_reroute").single().contains("result=no_alternate"))
        val stalls = fixture.events("buffering_stall_detected")
        assertEquals(1, stalls.size)
        assertTrue(stalls.single().contains("action=give_up"))
    }

    @Test fun stalledCompatibleMp4RecoversOnAnotherHost() = withPlayer(
        separateAudio = true, persistent = true, fault = "http567-alternate-mp4",
    ) { fixture ->
        fixture.awaitFrame()
        assertEquals(2, fixture.compatibilityRequests.get())
        assertEquals(1, fixture.events("compatibility_fallback").size)
        assertTrue(fixture.events("compatibility_stall_reroute").single().contains("result=switch_backup"))
        assertTrue(fixture.requests.any { it.endsWith("compatible-alternate.mp4") })
        compose.onNodeWithText("重新播放").assertDoesNotExist()
    }

    @Test fun aStallAfterDashHttp567StillTriesCompatibility() = withPlayer(
        separateAudio = true, persistent = true, fault = "http567-then-stall",
    ) { fixture ->
        fixture.awaitFrame()
        assertEquals(1, fixture.compatibilityRequests.get())
        assertTrue(fixture.events("playback_error").any { "httpStatus=567" in it })
        assertTrue(fixture.events("buffering_stall_detected").any { "action=give_up" in it })
        assertTrue(fixture.events("compatibility_fallback").single().contains("httpStatus=567"))
        compose.onNodeWithText("重新播放").assertDoesNotExist()
    }

    @Test fun persistent567StopsWithSafeHintThenRemoteRetryWorks() = withPlayer(persistent = true, fault = "http567") { fixture ->
        compose.waitUntil(60_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { runCatching {
            compose.onNodeWithText("播放线路返回异常响应（HTTP 567），请稍后重试或更换网络。").assertIsDisplayed()
        }.isSuccess }
        compose.onNodeWithText("重新播放").assertIsFocused()
        assertEquals(4, fixture.events("network_error_recovery").size)
        instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
            java.io.File(instrumentation.targetContext.cacheDir, "http567-error.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
        fixture.healthy.set(true)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        fixture.awaitFrame()
        compose.onNodeWithText("重新播放").assertDoesNotExist()
    }

    @Test fun persistentSocketDisconnectStopsThenRemoteRetryWorks() = persistentTransportFailure("socket",
        "播放线路连接中断，请检查网络后重试或更换网络。")

    @Test fun persistentErrnoFailureStopsThenRemoteRetryWorks() = persistentTransportFailure("errno",
        "播放线路连接失败或超时，请检查设备网络后重试。")

    private fun persistentTransportFailure(fault: String, hint: String) = withPlayer(persistent = true, fault = fault) { fixture ->
        compose.waitUntil(60_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(hint).assertIsDisplayed()
        compose.onNodeWithText("重新播放").assertIsFocused()
        val actions = fixture.events("network_error_recovery")
        assertEquals(4, actions.size)
        assertTrue(actions.last().contains("action=give_up"))
        val stoppedAt = fixture.sourceRequests.get()
        repeat(5) { compose.waitForIdle(); compose.onNodeWithText("重新播放").assertIsFocused() }
        assertEquals(stoppedAt, fixture.sourceRequests.get())
        lateinit var stoppedPlayer: androidx.media3.exoplayer.ExoPlayer
        compose.runOnIdle { stoppedPlayer = playbackTestPlayer() }
        fixture.healthy.set(true)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        fixture.awaitFrame()
        assertTrue(fixture.sourceRequests.get() > stoppedAt)
        compose.onNodeWithText("重新播放").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(stoppedPlayer.isReleased)
            assertNotSame(stoppedPlayer, playbackTestPlayer())
        }
    }

    @Test fun persistent504StopsWithTimeoutHintThenRemoteRetryWorks() = withPlayer(persistent = true, fault = "http504") { fixture ->
        compose.waitUntil(60_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("播放线路响应超时（HTTP 504），请稍后重试或更换网络。").assertIsDisplayed()
        compose.onNodeWithText("重新播放").assertIsFocused()
        val actions = fixture.events("network_error_recovery")
        assertEquals(4, actions.size)
        assertTrue(actions.last().contains("action=give_up"))
        val stoppedAt = fixture.sourceRequests.get()
        repeat(5) { compose.waitForIdle(); compose.onNodeWithText("重新播放").assertIsFocused() }
        assertEquals(stoppedAt, fixture.sourceRequests.get())
        fixture.healthy.set(true)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        fixture.awaitFrame()
        assertTrue(fixture.sourceRequests.get() > stoppedAt)
        compose.onNodeWithText("重新播放").assertDoesNotExist()
        compose.onNode(isFocused()).assertIsDisplayed()
    }

    @Test fun returningFromHomeKeepsExhaustedErrorUntilExplicitRemoteRetry() = withPlayer(persistent = true) { fixture ->
        compose.waitUntil(60_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        val requests = fixture.sourceRequests.get()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val until = android.os.SystemClock.uptimeMillis() + 5_000
        while (fixture.events("background_release").isEmpty() && android.os.SystemClock.uptimeMillis() < until)
            android.os.SystemClock.sleep(50)
        // Some API levels report both a player release and a surface/lifecycle release
        // for one background transition; the behavior under test is that the exhausted
        // error survives the stop/start cycle, not the number of release callbacks.
        assertTrue(fixture.events("background_release").isNotEmpty())
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(10_000) { fixture.events("foreground_recreate").isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsFocused()
        assertEquals(requests, fixture.sourceRequests.get())
        fixture.healthy.set(true)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        fixture.awaitFrame()
    }

    @Test fun tlsProtocolFailureUsesBackupAndRendersFrame() = withPlayer(fault = "tls") { fixture ->
        fixture.awaitFrame()
        assertTrue(fixture.events("network_error_recovery").any { "action=switch_backup" in it })
        fixture.assertReleaseBeforeNextPrepare()
    }

    @Test fun refusedConnectionUsesBackupAndRendersFrame() = withPlayer(fault = "connect") { fixture ->
        fixture.awaitFrame()
        assertTrue(fixture.events("network_error_recovery").any { "action=switch_backup" in it })
        fixture.assertReleaseBeforeNextPrepare()
    }

    @Test fun connectTimeoutUsesBackupAndRendersFrame() = withPlayer(fault = "timeout") { fixture ->
        fixture.awaitFrame()
        assertTrue(fixture.events("network_error_recovery").any { "action=switch_backup" in it })
        fixture.assertReleaseBeforeNextPrepare()
    }

    @Test fun expiredCertificateUsesVerifiedBackupWithoutDisablingTrustChecks() = withPlayer(fault = "certificate") { fixture ->
        fixture.awaitFrame()
        assertTrue(fixture.events("network_error_recovery").any { "action=switch_backup" in it })
        fixture.assertReleaseBeforeNextPrepare()
    }

    @Test fun audioTrackCreationFailureRetriesAsDecodedPcmOnlyOnce() = withPlayer(compatible = true) { fixture ->
        fixture.awaitFrame()
        val frames = fixture.events("first_frame").size
        val outputs = fixture.events("audio_output_config").size
        compose.runOnIdle {
            injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture",
                UnsupportedOperationException("fixture").apply {
                    stackTrace = arrayOf(StackTraceElement("android.media.AudioTrack\$Builder", "build", null, 1308))
                }, 5001))
        }
        compose.waitUntil(20_000) { fixture.events("first_frame").size > frames }
        compose.waitUntil(5_000) { fixture.events("audio_output_config").drop(outputs).any { "encoding=2" in it && "offload=false" in it } }
        compose.runOnIdle { injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", UnsupportedOperationException(), 5001)) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsFocused()
        assertEquals(2, fixture.sourceRequests.get())
    }

    @Test fun dnsFailureUsesBoundedMediaRecoveryAndRendersFrame() = networkIoRecovery("dns")
    @Test fun earlyEofUsesBoundedMediaRecoveryAndRendersFrame() = networkIoRecovery("eof")
    @Test fun socketDisconnectAfterFirstFrameKeepsPositionAndPause() = withPlayer(compatible = true) { fixture ->
        fixture.awaitFrame()
        val frames = fixture.events("first_frame").size
        var position = 0L
        compose.runOnIdle {
            playbackTestPlayer().pause()
            position = playbackTestPlayer().currentPosition
            injectPlaybackTestError(androidx.media3.common.PlaybackException("PRIVATE",
                java.net.SocketException("PRIVATE"), 2001))
        }
        compose.waitUntil(20_000) { fixture.events("first_frame").size > frames }
        compose.runOnIdle {
            assertFalse(playbackTestPlayer().playWhenReady)
            assertTrue(kotlin.math.abs(playbackTestPlayer().currentPosition - position) < 500)
        }
        assertEquals(2, fixture.sourceRequests.get())
        fixture.assertReleaseBeforeNextPrepare()
        compose.onNodeWithText("重新播放").assertDoesNotExist()
    }

    @Test fun socketDisconnectUsesBoundedMediaRecoveryAndRendersFrame() = networkIoRecovery("socket")
    @Test fun errnoFailureUsesBoundedMediaRecoveryAndRendersFrame() = networkIoRecovery("errno")
    @Test fun protocolFailureUsesBoundedMediaRecoveryAndRendersFrame() = networkIoRecovery("protocol")

    private fun networkIoRecovery(fault: String) = withPlayer(fault = fault) { fixture ->
        fixture.awaitFrame()
        assertEquals(2, fixture.sourceRequests.get())
        assertTrue(fixture.events("playback_error").any { "errorCode=2001" in it })
        fixture.assertReleaseBeforeNextPrepare()
        compose.onNodeWithText("重新播放").assertDoesNotExist()
    }

    @Test fun audioDecoderFailureReloadsCompatibleTrackOnceEvenForTheSameUrl() = withPlayer(compatible = true) { fixture ->
        fixture.awaitFrame()
        val firstFrames = fixture.events("first_frame").size
        compose.runOnIdle {
            injectPlaybackTestError(androidx.media3.exoplayer.ExoPlaybackException.createForRenderer(
                IllegalStateException("fixture"), "MediaCodecAudioRenderer", 0,
                androidx.media3.common.Format.Builder().setSampleMimeType("audio/mp4a-latm").build(), 4, false, 4003))
        }
        compose.waitUntil(20_000) { fixture.events("first_frame").size > firstFrames }
        assertEquals(2, fixture.sourceRequests.get())
        fixture.assertReleaseBeforeNextPrepare()
        compose.runOnIdle { injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", null, 5001)) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("电视音频解码器异常").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsDisplayed().assertIsFocused()
        assertEquals(2, fixture.sourceRequests.get())
    }

    @Test fun videoDecoderFailureAvoidsFailedDecoderThenLowersAvcAndStops() = videoDecoderRecovery(4003)
    @Test fun reclaimedCodecResourcesUseBoundedDecoderRecovery() = videoDecoderRecovery(4006)

    private fun videoDecoderRecovery(code: Int) = withPlayer(compatible = true) { fixture ->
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
        compose.waitUntil(5_000) { compose.onAllNodesWithText("电视无法解码当前视频").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(fixture.events("quality_switch_success").any { "actualQuality=64" in it && "codec=AVC" in it })
        compose.onNodeWithText("重新播放").assertIsDisplayed().assertIsFocused()
        assertTrue(fixture.sourceRequests.get() in 2..4)
        val requests = fixture.sourceRequests.get()
        repeat(5) { compose.waitForIdle(); compose.onNodeWithText("重新播放").assertIsFocused() }
        assertEquals(requests, fixture.sourceRequests.get())
    }

    @Test fun jsonDanmakuDenialKeepsVideoPlayingAndManualRetryClearsTheError() = withPlayer(compatible = true, fault = "danmaku-json") { fixture ->
        fixture.awaitFrame()
        compose.waitUntil(5_000) { fixture.requests.any { it.endsWith("seg.so") } }
        if (compose.onAllNodesWithContentDescription("弹幕").fetchSemanticsNodes().isEmpty())
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithContentDescription("弹幕").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("暂时没有权限读取弹幕，请稍后重试（-403）").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("暂时没有权限读取弹幕，请稍后重试（-403）")[0].assertIsDisplayed()
        assertEquals(1, fixture.requests.count { it.endsWith("seg.so") })
        compose.runOnIdle { assertTrue(playbackTestPlayer().isPlaying) }
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        android.os.SystemClock.sleep(350) // Let the drawer animation reach the compositor before capturing evidence.
        instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
            java.io.File(instrumentation.targetContext.cacheDir, "danmaku-business-error.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
        fixture.danmakuDenied.set(false)
        // Error retry is the first focused item in the remote-control panel.
        compose.onNodeWithText("重试").assertIsFocused()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { fixture.requests.count { it.endsWith("seg.so") } == 2 }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("暂时没有权限读取弹幕，请稍后重试（-403）").fetchSemanticsNodes().isEmpty() }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("弹幕设置").assertDoesNotExist()
        compose.onNode(isFocused()).assertIsDisplayed()
    }

    @Test fun unexpectedRuntimeFailureRebuildsOnceAndKeepsPauseAndRemoteRetry() = withPlayer(compatible = true) { fixture ->
        fixture.awaitFrame()
        val frames = fixture.events("first_frame").size
        var position = 0L
        compose.runOnIdle {
            playbackTestPlayer().pause()
            position = playbackTestPlayer().currentPosition
            injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", IllegalArgumentException("fixture"), 1004))
        }
        compose.waitUntil(20_000) { fixture.events("first_frame").size > frames }
        compose.runOnIdle {
            assertFalse(playbackTestPlayer().playWhenReady)
            assertTrue(kotlin.math.abs(playbackTestPlayer().currentPosition - position) < 500)
            injectPlaybackTestError(androidx.media3.common.PlaybackException("fixture", IllegalArgumentException("fixture"), 1004))
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsDisplayed().assertIsFocused()
        assertEquals(1, fixture.sourceRequests.get())
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(20_000) { fixture.sourceRequests.get() == 2 && fixture.events("first_frame").size > frames + 1 }
        compose.onNodeWithText("重新播放").assertDoesNotExist()
        compose.onNode(isFocused()).assertIsDisplayed()
        fixture.assertReleaseBeforeNextPrepare()
    }

    @Test fun http567OnAudioUsesSameHostBackupAndKeepsHealthyVideo() = withPlayer(separateAudio = true) { fixture ->
        fixture.awaitFrame()
        assertTrue(fixture.requests.any { it.endsWith("audio-backup.mp4") })
        assertFalse(fixture.requests.any { it.endsWith("video-backup.mp4") })
        assertEquals(1, fixture.sourceRequests.get())
        val recoveries = fixture.events("network_error_recovery")
        assertTrue(recoveries.any { "action=switch_backup" in it && "failedTracks=1" in it })
        fixture.assertReleaseBeforeNextPrepare()
        compose.onNodeWithText("重新播放").assertDoesNotExist()
    }

    @Test fun http503Then567RefreshesApiSourceAndRendersFrame() = withPlayer { fixture ->
        fixture.awaitFrame()
        assertEquals(2, fixture.sourceRequests.get())
        assertTrue(fixture.requests.any { it.endsWith("fresh.mp4") })
        assertTrue(fixture.events("network_error_recovery").any { "action=refresh_source" in it })
        fixture.assertReleaseBeforeNextPrepare()
        compose.onNodeWithText("重新播放").assertDoesNotExist()
    }

    @Test fun persistent503StopsThenRemoteRetryGetsFreshSourceAndFrame() = withPlayer(persistent = true) { fixture ->
        compose.waitUntil(60_000) { compose.onAllNodesWithText("重新播放").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新播放").assertIsFocused().assertIsDisplayed()
        val actions = fixture.events("network_error_recovery")
        assertEquals(4, actions.size)
        assertTrue(actions.last().contains("action=give_up"))
        assertTrue(actions.any { "action=downgrade_quality" in it })
        val stoppedAt = fixture.sourceRequests.get()
        // The paused error modal must remain stable across frames, with no new automatic fetch.
        repeat(5) { compose.waitForIdle(); compose.onNodeWithText("重新播放").assertIsFocused() }
        assertEquals(stoppedAt, fixture.sourceRequests.get())
        fixture.healthy.set(true)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        fixture.awaitFrame()
        assertTrue(fixture.sourceRequests.get() > stoppedAt)
        compose.onNodeWithText("重新播放").assertDoesNotExist()
        compose.onNode(isFocused()).assertIsDisplayed()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun httpFailureIdentifiesOnlyItsTrackAndKeepsPrivateDataOutOfSummary() {
        val source = BiliApiClient.PlaybackSource(
            "https://cdn.example/video?token=PRIVATE", audioUrl = "https://cdn.example/audio?token=PRIVATE",
            quality = BiliApiClient.PlaybackQuality(80, "1080P"), availableQualities = emptyList(),
        )
        val cause = androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
            567, "PRIVATE", null, emptyMap(),
            androidx.media3.datasource.DataSpec(android.net.Uri.parse(source.audioUrl)), "PRIVATE".toByteArray(),
        )
        val error = androidx.media3.common.PlaybackException("PRIVATE", cause, 2004)
        assertTrue(playbackNetworkFailureHint(error).contains("HTTP 567"))
        assertFalse(playbackNetworkFailureHint(error).contains("PRIVATE"))
        assertEquals(setOf(source.audioUrl), playbackFailureUrls(error, source))
        val evidence = com.bili.tv.telemetry.PlaybackErrorInfo.from(2004, error, 567)
        assertEquals("androidx.media3.datasource.HttpDataSource\$InvalidResponseCodeException", evidence.exception)
        assertEquals(567, evidence.httpStatus)
        assertFalse(evidence.toString().contains("PRIVATE"))
        val malformed = androidx.media3.common.PlaybackException(
            "PRIVATE",
            androidx.media3.common.ParserException.createForMalformedContainer("Invalid NAL length", null),
            androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        )
        assertEquals(setOf(source.url), playbackFailureUrls(malformed, source))
        assertTrue(shouldTryCompatibilityPlayback(malformed, source))
        assertTrue(compatibilityPlaybackFailureHint(malformed).contains("视频数据不完整"))
        assertFalse(compatibilityPlaybackFailureHint(malformed).contains("PRIVATE"))
        assertFalse(compatibilityPlaybackFailureHint(malformed).contains("Invalid NAL"))
    }

    private inner class Fixture(val separateAudio: Boolean, val persistent: Boolean, val compatible: Boolean, val fault: String?, val longMedia: Boolean) {
        val id = "BVnetwork${UUID.randomUUID().toString().replace("-", "")}"
        val sourceRequests = AtomicInteger()
        val compatibilityRequests = AtomicInteger()
        val expiredAudioLoads = AtomicInteger()
        val healthy = AtomicBoolean(compatible)
        val danmakuDenied = AtomicBoolean(fault == "danmaku-json")
        val requests = CopyOnWriteArrayList<String>()
        val video = VideoItem(id, "网络恢复测试", "", "", "00:05", "视频", "", 0, 0, "",
            aid = 920001, bvid = id, cid = 920001, durationSeconds = if (longMedia) 1200 else 5)
        private val media = instrumentation.context.assets.open(if (longMedia) "danmaku-window.mp4" else "duration-tail.mp4").use { it.readBytes() }

        fun response(chain: okhttp3.Interceptor.Chain): Response {
            val request = chain.request()
            val path = request.url.encodedPath
            requests.add(path)
            val isMedia = request.url.host in setOf("media.example", "alternate-media.example")
            if (isMedia && request.url.queryParameter("deadline") == "1") expiredAudioLoads.incrementAndGet()
            if (isMedia && fault == "malformed-dash" && path.contains("/video-") && !path.endsWith("compat.mp4")) {
                return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                    .message("OK")
                    .body(media.copyOf(32).toResponseBody("video/mp4".toMediaType()))
                    .build()
            }
            if (isMedia && fault in listOf("socket", "errno") && !healthy.get() && (persistent || path.endsWith("primary.mp4")))
                throw java.net.SocketException("fixture PRIVATE").apply {
                    if (fault == "errno") initCause(android.system.ErrnoException("connect", android.system.OsConstants.ENETUNREACH))
                }
            if (isMedia && path.endsWith("primary.mp4")) when (fault) {
                "dns" -> throw java.net.UnknownHostException("fixture")
                "eof" -> throw java.io.EOFException("fixture")
                "protocol" -> throw java.net.ProtocolException("fixture")
                "tls" -> throw javax.net.ssl.SSLProtocolException("fixture")
                "connect" -> throw java.net.ConnectException("fixture")
                "timeout" -> throw java.net.SocketTimeoutException("fixture")
                "certificate" -> throw javax.net.ssl.SSLHandshakeException("fixture").apply {
                    initCause(java.security.cert.CertificateExpiredException("fixture"))
                }
            }
            val stalledCompatible = path.endsWith("compat.mp4") &&
                fault in setOf("http567-stalled-mp4", "http567-alternate-mp4")
            val stalledDash = fault == "http567-then-stall" && !path.endsWith("compat.mp4") &&
                (sourceRequests.get() >= 2 || path.endsWith("backup.mp4"))
            if (isMedia && (stalledCompatible || stalledDash)) {
                val pipe = okio.Pipe(1)
                return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                    .message("OK")
                    .body(object : okhttp3.ResponseBody() {
                        private val stalledSource = pipe.source.buffer()
                        override fun contentType() = "video/mp4".toMediaType()
                        override fun contentLength() = media.size.toLong()
                        override fun source() = stalledSource
                    }).build()
            }
            var status = 200
            val body: ByteArray = if (isMedia) {
                status = when {
                    path.endsWith("compat.mp4") || path.endsWith("compatible-alternate.mp4") -> 200
                    healthy.get() -> 200
                    fault == "http504" -> 504
                    fault?.startsWith("http567") == true -> 567
                    fault == "http403" && !path.endsWith("fresh.mp4") -> 403
                    fault == "expired-http403" && request.url.queryParameter("deadline") == "1" -> 403
                    persistent -> 503
                    separateAudio && path.endsWith("audio-primary.mp4") -> 567
                    !separateAudio && path.endsWith("primary.mp4") -> 503
                    !separateAudio && path.endsWith("backup.mp4") -> 567
                    else -> 200
                }
                if (status == 200) media else "temporary fixture failure".toByteArray()
            } else if (path.startsWith("/x/v2/dm/")) {
                // Empty protobuf is a valid empty danmaku response, not a JSON parse failure.
                if (path.endsWith("seg.so") && danmakuDenied.get())
                    """{"code":-403,"message":"PRIVATE response must never appear in UI"}""".toByteArray()
                else byteArrayOf()
            } else {
                val json = when {
                    path.endsWith("/playurl") -> playbackPayload(
                        sourceRequests.incrementAndGet(),
                        request.url.queryParameter("qn"),
                        compatibility = request.url.queryParameter("fnval") == "1",
                    )
                    path.endsWith("/wbi/view") || path.endsWith("/view") -> """{"code":0,"data":{"aid":920001,"bvid":"${video.bvid}","cid":920001,"title":"网络恢复测试","duration":${video.durationSeconds},"owner":{"mid":99,"name":"fixture"},"pages":[{"cid":920001,"page":1,"part":"测试","duration":${video.durationSeconds}}]}}"""
                    path.endsWith("/nav") -> """{"code":0,"data":{"isLogin":false,"wbi_img":{"img_url":"https://i0.hdslb.com/0123456789abcdef0123456789abcdef.png","sub_url":"https://i0.hdslb.com/fedcba9876543210fedcba9876543210.png"}}}"""
                    else -> """{"code":0,"data":{"list":[],"count":0,"total":0,"subtitle":{"subtitles":[]}}}"""
                }
                json.toByteArray()
            }
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status)
                .message(if (status == 200) "OK" else "Fixture error")
                .body(body.toResponseBody((if (isMedia) "video/mp4" else "application/json").toMediaType())).build()
        }

        private fun playbackPayload(attempt: Int, requested: String?, compatibility: Boolean = false): String {
            val quality = if (compatibility || requested == "64") 64 else 80
            val fresh = attempt > 1
            val root = "https://media.example/$id/"
            val audioExpiry = if (fault == "expired-audio" && !fresh) "?deadline=1" else ""
            val videoExpiry = if (fault == "expired-http403" && !fresh) "?deadline=1" else ""
            val payload = if (compatibility) {
                val compatibleAttempt = compatibilityRequests.incrementAndGet()
                val url = if (fault == "http567-alternate-mp4" && compatibleAttempt > 1) {
                    "https://alternate-media.example/$id/compatible-alternate.mp4"
                } else "${root}compat.mp4"
                """"durl":[{"url":"$url"}]"""
            } else if (compatible) {
                """"dash":{"video":[{"id":80,"baseUrl":"${root}stable.mp4","codecs":"avc1.42c01e","mimeType":"video/mp4","width":640,"height":360},{"id":64,"baseUrl":"${root}stable.mp4","codecs":"avc1.42c01e","mimeType":"video/mp4","width":640,"height":360}],"audio":[{"id":30216,"baseUrl":"${root}stable-audio.mp4$audioExpiry","codecs":"mp4a.40.2","mimeType":"audio/mp4","bandwidth":64000}]}"""
            } else if (separateAudio) {
                """"dash":{"video":[{"id":80,"baseUrl":"${root}video-primary.mp4","backupUrl":["${root}video-backup.mp4"],"codecs":"avc1.42c01e","mimeType":"video/mp4","width":640,"height":360}],"audio":[{"id":30216,"baseUrl":"${root}audio-primary.mp4","backupUrl":["${root}audio-backup.mp4"],"mimeType":"audio/mp4","codecs":"mp4a.40.2","bandwidth":64000}]}"""
            } else {
                """"durl":[{"url":"${root}${if (fresh) "fresh" else "primary"}.mp4$videoExpiry","backup_url":["${root}backup.mp4"]}]"""
            }
            return """{"code":0,"data":{"quality":$quality,"timelength":${if (longMedia) 1_200_000 else 4400},"accept_quality":[80,64],"accept_description":["1080P","720P"],$payload}}"""
        }

        fun events(name: String) = DiagnosticLogger.readRecent(2000).filter {
            " | player | $name" in it && "videoId=$id" in it
        }
        fun awaitFrame() = compose.waitUntil(45_000) { events("first_frame").isNotEmpty() }
        fun assertReleaseBeforeNextPrepare() {
            val lifecycle = DiagnosticLogger.readRecent(2000).filter {
                "videoId=$id" in it && (" | player | engine_prepare" in it || " | player | engine_release_complete" in it)
            }
            assertTrue(lifecycle.size >= 3)
            assertTrue(lifecycle[0].contains("engine_prepare"))
            assertTrue(lifecycle[1].contains("engine_release_complete"))
            assertTrue(lifecycle[2].contains("engine_prepare"))
        }
    }

    private fun withPlayer(separateAudio: Boolean = false, persistent: Boolean = false, compatible: Boolean = false,
        fault: String? = null, longMedia: Boolean = false, check: (Fixture) -> Unit) {
        val fixture = Fixture(separateAudio, persistent, compatible, fault, longMedia)
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val previousGuestProvider = BiliApiClient.guestCookieProviderOverride
        val recording = DiagnosticLogger.isRecording
        var mounted by mutableStateOf(true)
        try {
            // Each fixture resolves the same synthetic cid; never reuse a previous test's
            // successfully cached empty segment when this test expects a transport failure.
            BiliApiClient.danmakuWindows.remove(fixture.video.cid, "")
            field.set(null, original.newBuilder().addInterceptor(fixture::response).build())
            BiliApiClient.guestCookieProviderOverride = { "buvid3=fixture" }
            if (!recording) DiagnosticLogger.startRecording()
            compose.setContent { BiliTheme {
                val input = LocalInputModeManager.current
                LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
                if (mounted) PlayerScreen(
                    video = fixture.video, onBack = { mounted = false },
                    onPlayVideo = { _, _, _, _ -> }, onPlayVideoFromDetail = { _, _, _, _ -> },
                    onOpenVideo = {}, onOpenCreator = { _, _, _ -> }, onPlaybackCheckpoint = { _, _, _, _, _ -> },
                    playbackSyncRepository = (instrumentation.targetContext.applicationContext as BiliApplication).playbackSyncRepository,
                    profile = PlaybackProfile.Account(9_209_999),
                    explicitPart = true, startFromBeginning = true,
                )
            } }
            check(fixture)
        } finally {
            compose.runOnIdle { mounted = false }
            compose.waitForIdle()
            BiliApiClient.guestCookieProviderOverride = previousGuestProvider
            BiliApiClient.danmakuWindows.remove(fixture.video.cid, "")
            field.set(null, original)
            if (!recording) DiagnosticLogger.stopRecording()
        }
    }
}
