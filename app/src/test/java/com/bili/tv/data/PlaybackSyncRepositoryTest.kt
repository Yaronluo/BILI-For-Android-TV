package com.bili.tv.data

import com.bili.tv.model.VideoItem
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSyncRepositoryTest {
    @Test
    fun pendingProgress_isCoalescedPerSessionAndTarget() = runBlocking {
        val store = MemoryOutboxStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val dispatcher = PlaybackReportDispatcher(
            scope = scope,
            store = store,
            send = { _, _ -> },
        )

        dispatcher.enqueue(
            profileId = "account:1",
            video = video("BV1", cid = 11L),
            positionMs = 10_000L,
            durationMs = 100_000L,
            startedAtSeconds = 1L,
            realtimeSeconds = 10L,
            eventType = PlaybackReportEventType.PROGRESS,
            checkpointId = 1L,
            sessionId = "session-a",
        )
        dispatcher.enqueue(
            profileId = "account:1",
            video = video("BV1", cid = 11L),
            positionMs = 20_000L,
            durationMs = 100_000L,
            startedAtSeconds = 1L,
            realtimeSeconds = 20L,
            eventType = PlaybackReportEventType.PROGRESS,
            checkpointId = 2L,
            sessionId = "session-a",
        )
        delay(20L)

        val pending = dispatcher.pendingEvents()
        assertEquals(1, pending.size)
        assertEquals(20_000L, pending.single().positionMs)
        assertEquals(2L, pending.single().checkpointId)
        scope.cancel()
    }

    @Test
    fun terminalEventAndNextSessionRemainInGlobalOrder() = runBlocking {
        val store = MemoryOutboxStore()
        val sent = CopyOnWriteArrayList<Long>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val dispatcher = PlaybackReportDispatcher(
            scope = scope,
            store = store,
            send = { event, _ -> sent += event.checkpointId },
        )

        dispatcher.enqueue(
            profileId = "account:1",
            video = video("BV1", cid = 11L),
            positionMs = 99_000L,
            durationMs = 100_000L,
            startedAtSeconds = 1L,
            realtimeSeconds = 99L,
            eventType = PlaybackReportEventType.END,
            checkpointId = 7L,
            sessionId = "old-session",
        )
        dispatcher.enqueue(
            profileId = "account:1",
            video = video("BV1", cid = 12L),
            positionMs = 0L,
            durationMs = 100_000L,
            startedAtSeconds = 2L,
            realtimeSeconds = 0L,
            eventType = PlaybackReportEventType.START,
            checkpointId = 8L,
            sessionId = "new-session",
        )
        delay(20L)
        assertTrue(sent.isEmpty())

        dispatcher.updateSession("account:1", "cookie")
        dispatcher.flush()
        delay(20L)

        assertEquals(listOf(7L, 8L), sent.toList())
        assertTrue(dispatcher.pendingEvents().isEmpty())
        scope.cancel()
    }

    @Test
    fun reportEvents_roundTripWithoutCookie() {
        val event = PlaybackReportEvent(
            profileId = "account:1",
            target = PlaybackReportTarget.from(video("BV1", cid = 11L)),
            positionMs = 12_000L,
            durationMs = 100_000L,
            startedAtSeconds = 123L,
            realtimeSeconds = 12L,
            eventType = PlaybackReportEventType.PAUSE,
            checkpointId = 9L,
            sequence = 10L,
            sessionId = "session",
            createdAtMs = 456L,
        )

        val decoded = decodePlaybackReportEvents(encodePlaybackReportEvents(listOf(event)))
        assertEquals(listOf(event), decoded)
        assertFalse(encodePlaybackReportEvents(listOf(event)).contains("cookie"))
    }

    private class MemoryOutboxStore : PlaybackOutboxStore {
        private var events: List<PlaybackReportEvent> = emptyList()

        override fun read(): List<PlaybackReportEvent> = events

        override fun write(events: List<PlaybackReportEvent>) {
            this.events = events.toList()
        }
    }

    private fun video(bvid: String, cid: Long) = VideoItem(
        id = bvid,
        title = "视频",
        subtitle = "",
        description = "",
        duration = "01:40",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = bvid,
        aid = 1L,
        cid = cid,
    )
}
