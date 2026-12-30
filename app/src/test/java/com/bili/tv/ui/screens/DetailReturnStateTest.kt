package com.bili.tv.ui.screens

import androidx.compose.foundation.lazy.LazyListState
import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Test

class DetailReturnStateTest {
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

    @Test fun playbackReturnUsesFreshLocalProgressInsteadOfTheCachedPosition() {
        val state = DetailScreenState()
        val episode = VideoItem(
            id = "ss261280-ep-8325111",
            title = "电影",
            subtitle = "",
            description = "",
            duration = "",
            category = "",
            views = "",
            accentStart = 0L,
            accentEnd = 0L,
            videoUrl = "",
            bvid = "BV1seU2zjE98",
            cid = 44687953630L,
            epId = 8325111L,
        )
        state.updateResume(DetailResumeSelection(episode, 45_000L))
        assertEquals(45_000L, state.authoritativePlayPositionMs())

        state.resumeMayBeStale = true
        assertNull("刷新完成前不能把旧位置再次当成权威进度", state.authoritativePlayPositionMs())

        val hydrated = state.refreshResumeFromLocal(8_690_272L)
        assertEquals(8_690_272L, hydrated?.positionMs)
        assertEquals(8_690_272L, state.authoritativePlayPositionMs())
    }

    @Test fun clearedLocalProgressDropsTheCachedResumeOnPlaybackReturn() {
        val state = DetailScreenState()
        val episode = VideoItem(
            id = "ss261280-ep-8325111",
            title = "电影",
            subtitle = "",
            description = "",
            duration = "",
            category = "",
            views = "",
            accentStart = 0L,
            accentEnd = 0L,
            videoUrl = "",
        )
        state.updateResume(DetailResumeSelection(episode, 45_000L))
        state.invalidateResumeForPlayback()
        state.resumeMayBeStale = true

        assertNull(state.refreshResumeFromLocal(0L))
        assertNull(state.resume)
        assertNull(state.authoritativePlayPositionMs())
    }

    @Test fun nestedDetailReturnKeepsTheCachedResumeUntilRefreshCompletes() {
        val state = DetailScreenState()
        val episode = VideoItem(
            id = "ss261280-ep-8325111",
            title = "电影",
            subtitle = "",
            description = "",
            duration = "",
            category = "",
            views = "",
            accentStart = 0L,
            accentEnd = 0L,
            videoUrl = "",
        )
        state.updateResume(DetailResumeSelection(episode, 240_000L))

        assertEquals(240_000L, state.authoritativePlayPositionMs())
    }
}
