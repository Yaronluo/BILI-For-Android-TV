package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PgcPlaybackStateTest {
    @Test
    fun playbackOverlay_updatesBothCardsWithoutChangingOrder() {
        val state = PgcPlaybackState()
        state.startSession(sessionRevision = 1)
        state.recordPlayback(
            video = episode(seasonId = 11L, episodeId = 105L, subtitle = "第5话"),
            positionMs = 123_000L,
            durationMs = 1_440_000L,
            sessionRevision = 1,
            checkpointId = 20L,
        )

        val result = state.applyTo(
            videos = listOf(
                season(id = "ss11", seasonId = 11L, subtitle = "看到第3话 · 更新至第8话"),
                season(id = "ss22", seasonId = 22L, subtitle = "看到第1话"),
            ),
            sessionRevision = 1,
        )

        assertEquals(listOf("ss11", "ss22"), result.map(VideoItem::id))
        assertEquals("第5话", result[0].subtitle)
        assertEquals(123L, result[0].progressSeconds)
        assertEquals(1_440L, result[0].durationSeconds)
        assertEquals("看到第1话", result[1].subtitle)
    }

    @Test
    fun olderCheckpoint_cannotReplaceNewerEpisode() {
        val state = PgcPlaybackState()
        state.recordPlayback(
            video = episode(seasonId = 11L, episodeId = 106L, subtitle = "第6话"),
            positionMs = 300_000L,
            durationMs = 1_440_000L,
            sessionRevision = 1,
            checkpointId = 30L,
        )
        state.recordPlayback(
            video = episode(seasonId = 11L, episodeId = 105L, subtitle = "第5话"),
            positionMs = 900_000L,
            durationMs = 1_440_000L,
            sessionRevision = 1,
            checkpointId = 29L,
        )

        val result = state.applyTo(
            videos = listOf(season(id = "ss11", seasonId = 11L, subtitle = "看到第3话")),
            sessionRevision = 1,
        )

        assertEquals("第6话", result.single().subtitle)
        assertEquals(300L, result.single().progressSeconds)
    }

    @Test
    fun acknowledgedRemoteSnapshot_canMoveBackToALowerEpisode() {
        val state = PgcPlaybackState()
        state.recordPlayback(
            video = episode(seasonId = 11L, episodeId = 107L, subtitle = "第7话"),
            positionMs = 123_000L,
            durationMs = 1_440_000L,
            sessionRevision = 1,
            checkpointId = 20L,
        )
        val remoteAfterPhoneRewatch = season(
            id = "ss11",
            seasonId = 11L,
            subtitle = "看到第5话 · 更新至第8话",
        )

        state.reconcileRemote(listOf(remoteAfterPhoneRewatch), 1, fetchedAtMs = 900L)
        assertEquals("第7话", state.applyTo(listOf(remoteAfterPhoneRewatch), 1).single().subtitle)

        state.acknowledgeReport(checkpointId = 20L, sessionRevision = 1, acknowledgedAtMs = 1_000L)
        state.reconcileRemote(listOf(remoteAfterPhoneRewatch), 1, fetchedAtMs = 2_501L)
        assertEquals(
            "看到第5话 · 更新至第8话",
            state.applyTo(listOf(remoteAfterPhoneRewatch), 1).single().subtitle,
        )
    }

    @Test
    fun remoteAbsence_doesNotClearPendingOverlay() {
        val state = PgcPlaybackState()
        state.recordPlayback(
            video = episode(seasonId = 11L, episodeId = 105L, subtitle = "第5话"),
            positionMs = 123_000L,
            durationMs = 1_440_000L,
            sessionRevision = 1,
            checkpointId = 20L,
        )
        state.acknowledgeReport(checkpointId = 20L, sessionRevision = 1, acknowledgedAtMs = 0L)
        state.reconcileRemote(
            videos = listOf(season(id = "ss22", seasonId = 22L, subtitle = "看到第1话")),
            sessionRevision = 1,
            fetchedAtMs = 2_000L,
        )

        assertEquals(
            "第5话",
            state.applyTo(
                listOf(season(id = "ss11", seasonId = 11L, subtitle = "旧云端")),
                1,
            ).single().subtitle,
        )
    }

    @Test
    fun sessionChange_doesNotLeakPreviousAccountOverlay() {
        val state = PgcPlaybackState()
        state.recordPlayback(
            video = episode(seasonId = 11L, episodeId = 105L, subtitle = "第5话"),
            positionMs = 123_000L,
            durationMs = 1_440_000L,
            sessionRevision = 1,
            checkpointId = 20L,
        )
        state.startSession(sessionRevision = 2)

        val result = state.applyTo(
            videos = listOf(season(id = "ss11", seasonId = 11L, subtitle = "看到第2话")),
            sessionRevision = 2,
        )

        assertEquals("看到第2话", result.single().subtitle)
        assertTrue(result.single().progressSeconds == 0L)
    }

    private fun season(id: String, seasonId: Long, subtitle: String) = VideoItem(
        id = id,
        title = "番剧 $seasonId",
        subtitle = subtitle,
        description = "",
        duration = "剧集",
        category = "番剧",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        seasonId = seasonId,
        isPgc = true,
    )

    private fun episode(seasonId: Long, episodeId: Long, subtitle: String) = season(
        id = "ss$seasonId-ep-$episodeId",
        seasonId = seasonId,
        subtitle = subtitle,
    ).copy(epId = episodeId)
}
