package com.bili.tv.ui.screens

import androidx.compose.foundation.lazy.LazyListState
import com.bili.tv.data.BiliPlaybackProgressStore
import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Test

class DetailReturnStateTest {
    private fun episode(
        epId: Long,
        cid: Long = epId,
        title: String = "第 $epId 集",
        durationSeconds: Long = 1_440L,
    ) = VideoItem(
        id = "ss261280-ep-$epId",
        title = title,
        subtitle = title,
        description = "",
        duration = "",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = "BV1seU2zjE98",
        cid = cid,
        epId = epId,
        seasonId = 261280L,
        isPgc = true,
        durationSeconds = durationSeconds,
    )

    @Test fun openingAnotherDetailKeepsOnlyTheParentsReturnTargetAndIndependentViewports() {
        val parent = DetailScreenState()
        parent.prepareReturn("series:ss22", LazyListState(2, 36), LazyListState(4, 12), LazyListState(3, 8), LazyListState(7, 24))
        val child = DetailScreenState()
        assertEquals("series:ss22", parent.returnTarget)
        assertNull(child.returnTarget)
        assertEquals(2, parent.verticalIndex)
        assertEquals(36, parent.verticalOffset)
        assertEquals(4, parent.seriesIndex)
        assertEquals(12, parent.seriesOffset)
        assertEquals(3, parent.relatedIndex)
        assertEquals(8, parent.relatedOffset)
        assertEquals(7, parent.episodeIndex)
        assertEquals(24, parent.episodeOffset)
        assertEquals(0, child.episodeIndex)
        assertEquals(0, child.episodeOffset)
        assertEquals(0, child.verticalIndex)
        assertEquals(0, child.relatedIndex)
        child.prepareReturn("related:ss33", LazyListState(), LazyListState(), LazyListState(1, 10))
        assertEquals("series:ss22", parent.returnTarget)
        assertEquals("related:ss33", child.returnTarget)
    }

    @Test fun playbackReturnHydratesFreshEpisodeAndPositionEvenAcrossEpisodes() {
        val state = DetailScreenState()
        val ep1 = episode(epId = 101L)
        val ep2 = episode(epId = 102L)
        state.updateResume(DetailResumeSelection(ep1, 600_000L))
        assertEquals(600_000L, state.authoritativePlayPositionMs())

        state.markReturningFromPlayback()
        assertNull("刷新完成前不能把旧位置再次当成权威进度", state.authoritativePlayPositionMs())

        val hydrated = state.hydrateResumeFromLocal(
            BiliPlaybackProgressStore.ResumeEntry(
                video = ep2,
                positionMs = 900_000L,
                updatedAt = 2_000L,
            ),
        )
        assertEquals(102L, hydrated?.video?.epId)
        assertEquals(900_000L, hydrated?.positionMs)
        assertEquals(900_000L, state.authoritativePlayPositionMs())
    }

    @Test fun playbackReturnHydratesLocalProgressEvenWhenInitialDetailResumeWasNull() {
        val state = DetailScreenState()
        val movie = episode(epId = 8325111L, durationSeconds = 10_359L)
        state.markReturningFromPlayback()

        val hydrated = state.hydrateResumeFromLocal(
            BiliPlaybackProgressStore.ResumeEntry(
                video = movie,
                positionMs = 8_690_272L,
                updatedAt = 5_000L,
            ),
        )
        assertEquals(8325111L, hydrated?.video?.epId)
        assertEquals(8_690_272L, hydrated?.positionMs)
        assertEquals(8_690_272L, state.authoritativePlayPositionMs())
    }

    @Test fun clearedLocalProgressDropsTheCachedResumeOnPlaybackReturn() {
        val state = DetailScreenState()
        val movie = episode(epId = 8325111L)
        state.updateResume(DetailResumeSelection(movie, 45_000L))
        state.invalidateResumeForPlayback()

        assertNull(state.hydrateResumeFromLocal(null))
        assertNull(state.resume)
        assertNull(state.authoritativePlayPositionMs())
    }

    @Test fun localCheckpointProtectsAgainstStaleRemoteHeartbeatUntilAcknowledgedAndPropagated() {
        val state = DetailScreenState()
        val ep1 = episode(epId = 101L, durationSeconds = 10_359L)
        val ep2 = episode(epId = 102L, durationSeconds = 10_359L)
        state.updateResume(DetailResumeSelection(ep1, 45_000L))

        // Player finishes/exits ep2 at 2:45:00 while report is still pending in the outbox.
        state.recordPlaybackCheckpoint(
            playedVideo = ep2,
            positionMs = 9_900_000L,
            durationMs = 10_359_000L,
            finished = false,
            checkpointId = 42L,
            authenticated = true,
            recordedAtMs = 10_000L,
        )
        assertEquals(102L, state.resume?.video?.epId)
        assertEquals(9_900_000L, state.authoritativePlayPositionMs())

        // Stale remote snapshot returns ep1 @ 45s while report is still pending -> keep local checkpoint!
        val whilePending = state.reconcileRemoteResume(
            episodes = listOf(ep1, ep2),
            remoteSelection = DetailResumeSelection(ep1, 45_000L),
            fetchedAtMs = 10_500L,
        )
        assertEquals(102L, whilePending.video.epId)
        assertEquals(9_900_000L, whilePending.positionMs)

        // Server acknowledges report at t=11_000 -> keep local checkpoint inside 1.5s grace window.
        state.acknowledgePlaybackReport(checkpointId = 42L, acknowledgedAtMs = 11_000L)
        val duringGrace = state.reconcileRemoteResume(
            episodes = listOf(ep1, ep2),
            remoteSelection = DetailResumeSelection(ep1, 45_000L),
            fetchedAtMs = 12_000L,
        )
        assertEquals(102L, duringGrace.video.epId)
        assertEquals(9_900_000L, duringGrace.positionMs)

        // After grace period expires, remote snapshot (e.g. another device sought backwards) wins.
        val afterGrace = state.reconcileRemoteResume(
            episodes = listOf(ep1, ep2),
            remoteSelection = DetailResumeSelection(ep2, 120_000L),
            fetchedAtMs = 13_000L,
        )
        assertEquals(102L, afterGrace.video.epId)
        assertEquals(120_000L, afterGrace.positionMs)
        assertNull(state.localCheckpoint)
    }

    @Test fun nestedDetailReturnKeepsTheCachedResumeUntilRefreshCompletes() {
        val state = DetailScreenState()
        val movie = episode(epId = 8325111L)
        state.updateResume(DetailResumeSelection(movie, 240_000L))

        assertEquals(240_000L, state.authoritativePlayPositionMs())
        // Reading the authoritative position must not silently clear readiness.
        assertEquals(240_000L, state.authoritativePlayPositionMs())
    }
}
