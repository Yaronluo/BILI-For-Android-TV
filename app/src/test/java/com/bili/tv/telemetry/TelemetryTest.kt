package com.bili.tv.telemetry

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TelemetryTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun event(id: String, day: String = "2026-10-17") = JSONObject()
        .put("id", id).put("day", day).put("kind", "active")

    @Test fun dailyActivityPersistsAndRetriesUseSameEventIds() {
        val directory = temporary.newFolder()
        val queue = TelemetryQueue(directory)
        queue.active("2026-10-17", event("one"))
        queue.active("2026-10-17", event("two"))
        val restored = TelemetryQueue(directory)
        assertEquals(queue.install, restored.install)
        val batch = restored.batch("2026-10-17")
        assertEquals(1, batch.getJSONArray("events").length())
        assertEquals("one", batch.getJSONArray("events").getJSONObject(0).getString("id"))
        assertEquals(batch.toString(), restored.batch("2026-10-17").toString())
        restored.add(event("three"))
        restored.acknowledge(batch)
        assertEquals("three", restored.batch("2026-10-17").getJSONArray("events").getJSONObject(0).getString("id"))
        assertEquals(1, TelemetryQueue(directory).batch("2026-10-17").getJSONArray("events").length())
    }

    @Test fun queueIsBoundedAndExpiresOldReports() {
        val queue = TelemetryQueue(temporary.newFolder())
        queue.add(event("expired", "2026-10-01"))
        queue.add(event("valid"))
        assertEquals(1, queue.batch("2026-10-17").getJSONArray("events").length())
        repeat(220) { queue.add(event("$it")) }
        val batch = queue.batch("2026-10-17")
        assertEquals(32, batch.getJSONArray("events").length())
        assertEquals("20", batch.getJSONArray("events").getJSONObject(0).getString("id"))
    }

    @Test fun changedDimensionsReportOnceWithoutReplacingInstallOrPendingEvents() {
        val directory = temporary.newFolder()
        val queue = TelemetryQueue(directory)
        queue.active("2026-10-17", event("old").put("channel", "test"))
        val install = queue.install
        queue.active("2026-10-17", event("new").put("channel", "beta").put("environment", "emulator"))
        queue.active("2026-10-17", event("duplicate").put("channel", "beta").put("environment", "emulator"))
        val restored = TelemetryQueue(directory)
        assertEquals(install, restored.install)
        assertEquals(2, restored.batch("2026-10-17").getJSONArray("events").length())
    }

    @Test fun interruptedReplacementRestoresPreviousState() {
        val directory = temporary.newFolder()
        val queue = TelemetryQueue(directory)
        queue.add(event("saved"))
        val identity = queue.install
        assertTrue(java.io.File(directory, "state.json").renameTo(java.io.File(directory, "state.backup")))
        val restored = TelemetryQueue(directory)
        assertEquals(identity, restored.install)
        assertEquals(1, restored.batch("2026-10-17").getJSONArray("events").length())
    }

    @Test fun urgentErrorBatchSkipsOlderStatisticsAndKeepsTheirIds() {
        val queue = TelemetryQueue(temporary.newFolder())
        repeat(40) { queue.add(event("ordinary-$it")) }
        queue.add(event("error").put("kind", "playback_error"))
        val batch = queue.batch("2026-10-17", errorsOnly = true)
        assertEquals(1, batch.getJSONArray("events").length())
        assertEquals("error", batch.getJSONArray("events").getJSONObject(0).getString("id"))
        queue.acknowledge(batch)
        assertEquals("ordinary-0", queue.batch("2026-10-17").getJSONArray("events").getJSONObject(0).getString("id"))
    }

    @Test fun batchByteLimitDoesNotLosePendingRecords() {
        val queue = TelemetryQueue(temporary.newFolder())
        repeat(32) { queue.add(event("$it").put("payload", "长".repeat(1000))) }
        val batch = queue.batch("2026-10-17")
        assertTrue(batch.toString().toByteArray().size < 60_000)
        assertTrue(batch.getJSONArray("events").length() < 32)
        val sent = batch.getJSONArray("events").length()
        queue.acknowledge(batch)
        assertEquals(32 - sent, queue.batch("2026-10-17").getJSONArray("events").length())
    }

    @Test fun firstFrameWaitExcludesTwentyHoursPausedBeforeRendering() {
        val quality = PlaybackQuality(0)
        quality.state(0, false, true)
        quality.state(500, false, false)
        val resumed = 20 * 60 * 60 * 1000L + 500
        quality.state(resumed, false, true)
        quality.firstFrame(resumed + 500)
        // Surface callbacks after the first frame must not replace the first measurement.
        quality.firstFrame(resumed + 10_000)
        val result = quality.finish(resumed + 20_000)!!
        assertEquals(1000L, result["firstFrameMs"])
        assertEquals(1L, result["firstFrames"])
        assertEquals(0L, result["playingMs"])
    }

    @Test fun readyAwaitingFrameCountsButIdleErrorPanelDoesNot() {
        val quality = PlaybackQuality(0)
        quality.state(0, false, false, isWaitingForFirstFrame = true)
        quality.state(250, false, false, isWaitingForFirstFrame = false)
        quality.failure()
        quality.state(60_250, false, false, isWaitingForFirstFrame = true)
        quality.firstFrame(60_500)
        assertEquals(500L, quality.finish(61_000)!!["firstFrameMs"])
    }

    @Test fun abandonedStartupDoesNotContributeFirstFrameDuration() {
        val quality = PlaybackQuality(0)
        quality.state(0, false, true)
        val result = quality.finish(60_000)!!
        assertEquals(0L, result["firstFrameMs"])
        assertEquals(0L, result["firstFrames"])
        assertEquals(0L, result["bufferMs"])
    }

    @Test fun qualityExcludesPauseAndStartupBufferAndReportsOnce() {
        val quality = PlaybackQuality(0)
        quality.state(0, false, true)
        quality.firstFrame(1000)
        quality.state(1000, true, false)
        quality.state(3000, false, false) // 2s playing, then pause
        quality.state(8000, false, true) // pause excluded
        quality.state(9000, true, false) // 1s rebuffer
        quality.failure()
        quality.failure()
        val result = quality.finish(10000)!!
        assertEquals(3000L, result["playingMs"])
        assertEquals(1000L, result["bufferMs"])
        assertEquals(1000L, result["firstFrameMs"])
        assertEquals(1L, result["failures"])
        assertNull(quality.finish(20000))
    }

    @Test fun sharedSessionQualityCombinesEngineReplacementsIntoOneAttemptAndResumesAfterBackground() {
        val quality = PlaybackQuality(0).apply { markIdleUnstarted() }
        // Unstarted target (e.g. failed initial resolve) emits no playback attempt.
        assertNull(quality.finishIfActive(500))

        // First engine starts, fails over before first frame, second engine renders and plays 4s.
        quality.resumeEngine(1_000)
        quality.state(1_000, false, true, isWaitingForFirstFrame = true)
        quality.pauseForEngineReplacement(2_000)
        quality.resumeEngine(3_000)
        quality.state(3_000, false, true, isWaitingForFirstFrame = true)
        quality.firstFrame(3_500)
        quality.state(3_500, true, false, isWaitingForFirstFrame = true)
        val firstSession = quality.finishIfActive(7_500)!!
        assertEquals(1L, firstSession["attempts"])
        assertEquals(0L, firstSession["failures"])
        assertEquals(1L, firstSession["firstFrames"])
        assertEquals(1_500L, firstSession["firstFrameMs"])
        assertEquals(4_000L, firstSession["playingMs"])
        assertNull(quality.finishIfActive(8_000))

        // Returning from background starts a fresh session cleanly.
        quality.resumeEngine(10_000)
        quality.state(10_000, true, false, isWaitingForFirstFrame = true)
        quality.firstFrame(10_200)
        quality.failure()
        val resumedSession = quality.finishIfActive(12_000)!!
        assertEquals(1L, resumedSession["attempts"])
        assertEquals(1L, resumedSession["failures"])
        assertEquals(2_000L, resumedSession["playingMs"])
    }
}
