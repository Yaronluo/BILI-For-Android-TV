package com.bili.tv.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.screens.MineScreenState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the actual playback-checkpoint and cloud merge code on the installed build. */
@RunWith(AndroidJUnit4::class)
class MultipartHistoryRegressionTest {
    @Test
    fun multiplePartCheckpointsAndCloudSyncKeepOneLatestPartCard() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val state = MineScreenState()
            val first = part(11, "第一集", 1_440)
            val second = part(22, "第二集", 600)
            state.recordPlayback(first, 60_000, 1_440_000, false, 1, 1)
            val cardId = state.historyState.value.single().id
            state.freezeHistoryOrder()
            state.recordPlayback(second, 30_000, 600_000, false, 1, 2)
            state.recordPlayback(second, 45_000, 600_000, false, 1, 3)
            val latest = state.historyState.value.single()
            assertEquals(cardId, latest.id)
            assertEquals(22L, latest.cid)
            assertEquals("合集 · 第二集", latest.title)
            assertEquals(45L, latest.progressSeconds)
            assertEquals(600L, latest.durationSeconds)

            val staleCloud = cloudPart(11, latest.watchedAt - 1)
            state.historyState.value = mergeFreshHistoryPageFrozen(state.historyState.value, listOf(staleCloud))
            assertEquals(22L, state.historyState.value.single().cid)
            assertEquals(cardId, state.historyState.value.single().id)

            val freshCloud = cloudPart(22, latest.watchedAt + 1)
            state.historyState.value = mergeFreshHistoryPageFrozen(state.historyState.value, listOf(freshCloud))
            assertEquals(22L, state.historyState.value.single().cid)
            assertEquals(cardId, state.historyState.value.single().id)
            state.unfreezeHistoryOrder()
            state.recordPlayback(first, 10_000, 1_440_000, false, 1, 4)
            assertEquals(11L, state.historyState.value.single().cid)
            assertEquals(10L, state.historyState.value.single().progressSeconds)
        }
    }

    private fun part(cid: Long, label: String, duration: Long) = VideoItem(
        id = "BV-test-p$cid", title = "合集 · $label", subtitle = "测试UP主",
        description = "", duration = "", category = "", views = "",
        accentStart = 0, accentEnd = 0, videoUrl = "", bvid = "BV-test",
        aid = 123, cid = cid, durationSeconds = duration,
    )

    private fun cloudPart(cid: Long, watchedAt: Long): VideoItem = requireNotNull(
        BiliApiClient.historyVideo(JSONObject().apply {
            put("title", "合集")
            put("duration", 600)
            put("progress", 45)
            put("view_at", watchedAt)
            put("history", JSONObject().apply {
                put("business", "archive")
                put("bvid", "BV-test")
                put("oid", 123)
                put("cid", cid)
            })
        }),
    )
}
