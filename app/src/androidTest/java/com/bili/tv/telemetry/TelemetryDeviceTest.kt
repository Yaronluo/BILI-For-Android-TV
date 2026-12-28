package com.bili.tv.telemetry

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.FirstRunNoticeStore
import com.bili.tv.instrumentationTelemetryDirectory
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TelemetryDeviceTest {
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun actualPlayerErrorQueuesTechnicalEvidenceAndCanUploadWhenExplicitlyEnabled() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        FirstRunNoticeStore(context).acknowledge()
        Telemetry.noticeRead()
        val file = File(instrumentationTelemetryDirectory(context), "state.json")
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (!file.exists() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50)
        Telemetry.background()
        SystemClock.sleep(1000)
        val failed = java.util.concurrent.CountDownLatch(1)
        val recovery = PlaybackRecoveryEvidence()
        lateinit var player: androidx.media3.exoplayer.ExoPlayer
        lateinit var diagnostic: com.bili.tv.diagnostics.DiagnosticPlayerListener
        instrumentation.runOnMainSync {
            player = androidx.media3.exoplayer.ExoPlayer.Builder(context).build()
            diagnostic = com.bili.tv.diagnostics.DiagnosticPlayerListener(player, "PRIVATE_VIDEO_ID", 0, recovery)
            player.addAnalyticsListener(diagnostic)
            player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
                override fun onPlayerError(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                    error: androidx.media3.common.PlaybackException) { failed.countDown() }
            })
            player.setMediaItem(androidx.media3.common.MediaItem.fromUri(android.net.Uri.fromFile(
                File(context.cacheDir, "PRIVATE_missing_${java.util.UUID.randomUUID()}.mp4"))))
            player.prepare()
            player.playWhenReady = true
        }
        try {
            assertTrue("Actual Media3 failure callback", failed.await(10, java.util.concurrent.TimeUnit.SECONDS))
            // The owner ends its recovery observation when leaving this standalone player.
            // Do not expect an immediate report while the normal 30-second window is open.
            instrumentation.runOnMainSync { recovery.finish() }
            var report: JSONObject? = null
            val queuedDeadline = SystemClock.elapsedRealtime() + 5000
            while (report == null && SystemClock.elapsedRealtime() < queuedDeadline) {
                val events = JSONObject(file.readText()).getJSONArray("events")
                report = (0 until events.length()).map { events.getJSONObject(it) }
                    .lastOrNull { it.optString("playbackId") == diagnostic.playbackId }
                if (report == null) SystemClock.sleep(50)
            }
            assertNotNull(report)
            assertEquals("playback_error", report!!.getString("kind"))
            assertEquals(2005, report.getInt("code"))
            assertEquals("emulator", report.getString("environment"))
            assertEquals("unconfirmed", report.getJSONObject("evidence").getString("recovery"))
            assertFalse(report.toString().contains("PRIVATE"))
            assertFalse(report.has("message"))
            assertTrue(report.getJSONArray("frames").length() <= 6)
            if (InstrumentationRegistry.getArguments().getString("telemetryLivePlaybackError") == "true") {
                Telemetry.foreground()
                val uploadDeadline = SystemClock.elapsedRealtime() + 15_000
                var pending = true
                while (pending && SystemClock.elapsedRealtime() < uploadDeadline) {
                    val events = JSONObject(file.readText()).getJSONArray("events")
                    pending = (0 until events.length()).any { events.getJSONObject(it).optString("id") == report.getString("id") }
                    if (pending) SystemClock.sleep(100)
                }
                assertFalse("Server acknowledged actual playback error", pending)
            }
        } finally {
            instrumentation.runOnMainSync { recovery.finish(); diagnostic.snapshot("release"); player.release() }
            Telemetry.background()
        }
    }

    @Test fun automaticReportsContainOnlySummaryAndNoDiagnosticContents() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        FirstRunNoticeStore(context).acknowledge()
        Telemetry.noticeRead()
        val file = File(instrumentationTelemetryDirectory(context), "state.json")
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (!file.exists() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50)
        assertTrue(file.exists())
        Telemetry.background()
        SystemClock.sleep(1000)
        Telemetry.crash(IllegalStateException("PRIVATE_MESSAGE_cookie=secret_video_title"))
        Telemetry.playback(mapOf("attempts" to 1L, "failures" to 0L, "firstFrames" to 1L,
            "firstFrameMs" to 500L, "playingMs" to 2000L, "bufferMs" to 200L))
        val queuedDeadline = SystemClock.elapsedRealtime() + 5000
        var state = JSONObject()
        while (SystemClock.elapsedRealtime() < queuedDeadline) {
            state = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
            val events = state.optJSONArray("events")
            if (events != null && (0 until events.length()).any { events.getJSONObject(it).optString("kind") == "playback" }) break
            SystemClock.sleep(50)
        }
        val events = state.getJSONArray("events")
        val crash = (0 until events.length()).map { events.getJSONObject(it) }.last { it.getString("kind") == "crash" }
        assertEquals("java.lang.IllegalStateException", crash.getString("exception"))
        assertEquals(64, crash.getString("fingerprint").length)
        assertEquals("debug", crash.getString("channel"))
        assertEquals("emulator", crash.getString("environment"))
        assertFalse(state.toString().contains("PRIVATE_MESSAGE"))
        assertFalse(crash.has("stack"))
        assertFalse(crash.has("message"))
    }
}
